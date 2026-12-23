package com.mcseasons.block;

import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Layered pile of fallen leaves (1-8 layers). Deep piles cushion falls. */
public class LeafPileBlock extends Block {
    public static final MapCodec<LeafPileBlock> CODEC = simpleCodec(LeafPileBlock::new);
    public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
    private static final VoxelShape[] SHAPES = new VoxelShape[9];

    static {
        for (int i = 0; i <= 8; i++) SHAPES[i] = Block.box(0, 0, 0, 16, i * 2, 16);
    }

    public LeafPileBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(LAYERS, 1));
    }

    @Override
    protected MapCodec<LeafPileBlock> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LAYERS);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(LAYERS)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // Soft: you sink halfway into a pile.
        return SHAPES[state.getValue(LAYERS) / 2];
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) { return true; }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState b = level.getBlockState(below);
        if (b.is(this)) return b.getValue(LAYERS) == 8;
        return Block.isFaceFull(b.getCollisionShape(level, below), Direction.UP);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return canSurvive(state, level, pos) ? state : Blocks.AIR.defaultBlockState();
    }

    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        int layers = state.getValue(LAYERS);
        if (ctx.getItemInHand().is(asItem()) && layers < 8) {
            return !ctx.replacingClickedOnBlock() || ctx.getClickedFace() == Direction.UP;
        }
        return layers == 1;
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState existing = ctx.getLevel().getBlockState(ctx.getClickedPos());
        if (existing.is(this)) {
            return existing.setValue(LAYERS, Math.min(8, existing.getValue(LAYERS) + 1));
        }
        return super.getStateForPlacement(ctx);
    }

    /** A deep pile breaks your fall: 8 layers = no damage. */
    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, float fallDistance) {
        float cushion = state.getValue(LAYERS) / 8f;
        if (fallDistance > 2 && !level.isClientSide) {
            level.playSound(null, pos, SoundEvents.AZALEA_LEAVES_FALL, SoundSource.BLOCKS, 1f, 0.8f);
        }
        entity.causeFallDamage(fallDistance, 1f - cushion, level.damageSources().fall());
    }

    /** Leaves slowly rot away outside autumn, faster when it's wet. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Season s = SeasonClock.season();
        if (s == Season.AUTUMN || s == Season.WINTER) return;
        float chance = 0.04f + Math.max(0, SeasonClock.waterBalance) * 0.06f;
        if (random.nextFloat() < chance) {
            int layers = state.getValue(LAYERS);
            if (layers <= 1) level.removeBlock(pos, false);
            else level.setBlock(pos, state.setValue(LAYERS, layers - 1), Block.UPDATE_ALL);
        }
    }
}
