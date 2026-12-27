package com.mcseasons.block;

import com.mcseasons.world.Icicles;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * An icicle hanging under a ledge. Icicles are chains of blocks: the bottom block is the tip
 * (SIZE 0-2, growing longer), every block above it is a thick SIZE 3 segment. Growth and melting
 * live in {@link Icicles}. Knock the ledge out, shoot it or brush past it and it drops,
 * hurting whatever is underneath, and shatters on landing.
 */
public class IcicleBlock extends Block implements Fallable {
    public static final IntegerProperty SIZE = IntegerProperty.create("size", 0, 3);
    public static final int SEGMENT = 3;

    private static final VoxelShape[] SHAPES = {
            box(6.5, 11, 6.5, 9.5, 16, 9.5),
            box(6, 5, 6, 10, 16, 10),
            box(5.5, 0, 5.5, 10.5, 16, 10.5),
            box(5, 0, 5, 11, 16, 11),
    };

    public IcicleBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(SIZE, 0));
    }


    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SIZE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Vec3 off = state.getOffset(pos);
        return SHAPES[state.getValue(SIZE)].move(off.x, off.y, off.z);
    }

    @Override
    protected float getMaxHorizontalOffset() { return 0.125f; }

    /** Hangs from the underside of a sturdy block (not leaves) or from another icicle. */
    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return Icicles.canHangFrom(level, pos.above());
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState().setValue(SIZE, 2);
        return s.canSurvive(ctx.getLevel(), ctx.getClickedPos()) ? s : null;
    }

    @Override
    protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks,
                                     BlockPos pos, Direction dir, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
        if (dir == Direction.UP && !state.canSurvive(level, pos)) {
            ticks.scheduleTick(pos, this, 1);
        } else if (dir == Direction.DOWN && state.getValue(SIZE) == SEGMENT && !(neighbor.getBlock() instanceof IcicleBlock)) {
            return state.setValue(SIZE, 2); // the tip below broke off: this segment is the tip now
        }
        return state;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.canSurvive(level, pos)) Icicles.drop(level, pos);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return state.getValue(SIZE) != SEGMENT; // only tips act; they look after the whole icicle
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Icicles.tick(level, pos, state, random);
    }

    @Override
    protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile) {
        if (level instanceof ServerLevel sl && projectile.getDeltaMovement().length() > 0.5) {
            sl.playSound(null, hit.getBlockPos(), com.mcseasons.ModSounds.GLASS_BREAK, SoundSource.BLOCKS, 0.7f, 1.6f);
            Icicles.drop(sl, hit.getBlockPos());
        }
    }

    /** Brushing past an icicle snaps it off. */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                net.minecraft.world.entity.InsideBlockEffectApplier effects, boolean precise) {
        if (level.isClientSide() || !(entity instanceof LivingEntity)) return;
        if (entity.getDeltaMovement().horizontalDistanceSqr() < 0.004) return;
        if (!getShape(state, level, pos, CollisionContext.empty()).bounds().move(pos).intersects(entity.getBoundingBox())) return;
        level.playSound(null, pos, com.mcseasons.ModSounds.GLASS_BREAK, SoundSource.BLOCKS, 0.6f, 1.7f);
        level.destroyBlock(pos, false, entity);
    }

    @Override
    public void onBrokenAfterFall(Level level, BlockPos pos, FallingBlockEntity entity) {
        if (level.isClientSide()) return;
        level.levelEvent(2001, pos, Block.getId(entity.getBlockState()));
        level.playSound(null, pos, com.mcseasons.ModSounds.GLASS_BREAK, SoundSource.BLOCKS, 0.8f, 1.3f + level.getRandom().nextFloat() * 0.4f);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int size = state.getValue(SIZE);
        if (size == SEGMENT || random.nextInt(12) != 0) return;
        if (!level.isBrightOutside() || level.isRaining()) return; // meltwater runs in daytime
        double tipY = switch (size) { case 0 -> 0.66; case 1 -> 0.3; default -> 0.02; };
        Vec3 off = state.getOffset(pos);
        level.addParticle(ParticleTypes.DRIPPING_WATER, pos.getX() + 0.5 + off.x, pos.getY() + tipY, pos.getZ() + 0.5 + off.z, 0, 0, 0);
    }
}
