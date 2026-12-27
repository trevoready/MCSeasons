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
import com.mcseasons.ModParticles;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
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
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Layered pile of fallen leaves (1-8 layers). Deep piles cushion falls. */
public class LeafPileBlock extends Block {
    public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
    /** Colour of the top layer: which tree it came from, browning with age. */
    public static final EnumProperty<LeafColor> COLOR = EnumProperty.create("color", LeafColor.class);
    private static final VoxelShape[] SHAPES = new VoxelShape[9];

    static {
        for (int i = 0; i <= 8; i++) SHAPES[i] = Block.box(0, 0, 0, 16, i * 2, 16);
    }

    public LeafPileBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(LAYERS, 1).setValue(COLOR, LeafColor.ORANGE));
    }


    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LAYERS, COLOR);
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
    protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks,
                                     BlockPos pos, Direction dir, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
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
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double fallDistance) {
        float cushion = state.getValue(LAYERS) / 8f;
        if (fallDistance > 2 && !level.isClientSide()) {
            level.playSound(null, pos, com.mcseasons.ModSounds.AZALEA_LEAVES_FALL, SoundSource.BLOCKS, 1f, 0.8f);
        }
        entity.causeFallDamage(fallDistance, 1f - cushion, level.damageSources().fall());
    }

    /**
     * Walking through a pile rustles it and kicks leaves up; sprinting scatters the top layer
     * ahead of you.
     */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                net.minecraft.world.entity.InsideBlockEffectApplier effects, boolean precise) {
        Vec3 v = entity.getDeltaMovement();
        double speed = v.horizontalDistance();
        if (speed < 0.06 || !entity.isAlive()) return;
        int layers = state.getValue(LAYERS);
        RandomSource r = level.getRandom();
        if (level.isClientSide()) {
            if (r.nextFloat() < speed * (0.6f + layers * 0.15f)) {
                level.addParticle(ModParticles.FALLING_LEAF, entity.getX() + (r.nextFloat() - 0.5) * entity.getBbWidth(),
                        pos.getY() + layers / 8.0, entity.getZ() + (r.nextFloat() - 0.5) * entity.getBbWidth(),
                        v.x * 0.6, 0.06 + speed * 0.4, v.z * 0.6);
            }
            return;
        }
        if (r.nextFloat() < speed * 0.25f) {
            level.playSound(null, pos, com.mcseasons.ModSounds.AZALEA_LEAVES_STEP, SoundSource.BLOCKS, 0.4f + layers * 0.05f, 0.8f + r.nextFloat() * 0.3f);
        }
        boolean kicking = entity.isSprinting() || (!(entity instanceof Player) && speed > 0.25);
        if (kicking && r.nextFloat() < 0.08f) {
            BlockPos to = pos.offset((int) Math.signum(Math.round(v.x * 3)), 0, (int) Math.signum(Math.round(v.z * 3)));
            if (!to.equals(pos) && level instanceof ServerLevel sl && com.mcseasons.world.LeafSystem.scatterInto(sl, to, state.getValue(COLOR))) {
                removeLayer(level, pos, state);
            }
        }
    }

    public static void removeLayer(Level level, BlockPos pos, BlockState state) {
        int layers = state.getValue(LAYERS);
        if (layers <= 1) level.removeBlock(pos, false);
        else level.setBlock(pos, state.setValue(LAYERS, layers - 1), Block.UPDATE_ALL);
    }

    /**
     * Fallen leaves brown over a few days. Outside autumn and winter they rot away, faster
     * when it's wet, and now and then the rotted leaves turn the grass under them to podzol.
     */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Season s = SeasonClock.season();
        LeafColor c = state.getValue(COLOR);
        if (c != LeafColor.BROWN && random.nextFloat() < (c == LeafColor.GREEN || c == LeafColor.PINK ? 0.06f : 0.025f)) {
            level.setBlock(pos, state.setValue(COLOR, LeafColor.BROWN), Block.UPDATE_CLIENTS);
            return;
        }
        if (s == Season.AUTUMN || s == Season.WINTER) return;
        float chance = 0.04f + Math.max(0, SeasonClock.waterBalance) * 0.06f;
        if (level.isRainingAt(pos.above())) chance += 0.04f;
        if (random.nextFloat() < chance) {
            int layers = state.getValue(LAYERS);
            if (layers <= 1) {
                level.removeBlock(pos, false);
                BlockPos below = pos.below();
                if (level.getBlockState(below).is(Blocks.GRASS_BLOCK) && random.nextFloat() < 0.04f) {
                    level.setBlock(below, Blocks.PODZOL.defaultBlockState(), Block.UPDATE_ALL);
                }
            } else {
                level.setBlock(pos, state.setValue(LAYERS, layers - 1), Block.UPDATE_ALL);
            }
        }
    }
}
