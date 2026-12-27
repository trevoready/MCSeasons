package com.mcseasons.world;

import com.mcseasons.block.IcicleBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Icicles grow where snow melts on a ledge while the air is below freezing: low winter sun on
 * the snow, or a heated house, makes meltwater that runs to the edge and freezes as it drips.
 * Every bit of icicle uses up snow from the ledge above. In a thaw they drip away, and big
 * ones snap off and fall.
 */
public final class Icicles {
    private Icicles() {}

    /** Most icicle growth steps use one snow layer: tip sizes 0-2 plus one per extra block. */
    private static final int STEPS_PER_LAYER = 3;

    public static boolean canHangFrom(LevelReader level, BlockPos above) {
        BlockState s = level.getBlockState(above);
        if (s.getBlock() instanceof IcicleBlock) return true;
        if (s.is(BlockTags.LEAVES) || SnowColumn.isSnow(s)) return false;
        return s.isFaceSturdy(level, above, Direction.DOWN);
    }

    /**
     * Called by the column simulation, so icicles act in every loaded chunk and not only near
     * players. Looks under the ledge this column's snow sits on, and under the eave next to it
     * that its meltwater runs onto: an icicle there grows or melts; in freezing weather a dry
     * eave with meltwater running off it starts one.
     */
    static void columnTick(ServerLevel level, SnowColumn c, RandomSource r, boolean cold) {
        BlockPos s = c.support();
        Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(r);
        BlockPos[] eaves = { s, s.relative(d), s.relative(d).below() };
        for (BlockPos eave : eaves) {
            BlockPos hang = eave.below();
            if (!level.isLoaded(hang)) continue;
            BlockState h = level.getBlockState(hang);
            if (h.getBlock() instanceof IcicleBlock) {
                BlockPos tip = hang;
                while (level.getBlockState(tip.below()).getBlock() instanceof IcicleBlock) tip = tip.below();
                tick(level, tip, level.getBlockState(tip), r);
                return;
            }
            if (!cold || c.depth() <= 0 || !SeasonsConfig.get().icicles || !h.isAir()) continue;
            if (!canHangFrom(level, eave) || level.getBlockState(eave).getBlock() instanceof IcicleBlock) continue;
            if (!outdoors(level, hang)) continue;
            BlockPos snow = meltSource(level, eave);
            if (snow == null || !dripping(level, snow, hang)) continue;
            level.setBlockAndUpdate(hang, ModBlocks.ICICLE.defaultBlockState());
            return;
        }
    }

    /** One step for an icicle tip: from the column simulation, or a random tick near players. */
    public static void tick(ServerLevel level, BlockPos tip, BlockState state, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        BlockPos root = tip;
        int length = 1;
        while (level.getBlockState(root.above()).getBlock() instanceof IcicleBlock) {
            root = root.above();
            length++;
        }
        boolean cold = level.getBiome(tip).value().coldEnoughToSnow(tip, level.getSeaLevel());
        boolean torch = Heat.atPoint(level, tip) >= 0.5f; // a fire or torch close by
        if (!cold || torch || !cfg.icicles) {
            boolean sun = SunUtil.isSunlit(level, tip);
            if (r.nextFloat() > (sun || torch ? 0.8f : 0.35f)) return;
            // A big icicle loosened by the thaw lets go all at once.
            if (length >= 2 && r.nextFloat() < 0.08f) {
                drop(level, root);
                return;
            }
            shrink(level, tip, state);
            return;
        }
        BlockPos eave = root.above();
        BlockPos snow = meltSource(level, eave);
        if (snow == null || !dripping(level, snow, tip) || r.nextFloat() < 0.4f) return;
        int size = state.getValue(IcicleBlock.SIZE);
        if (size < 2) {
            level.setBlockAndUpdate(tip, state.setValue(IcicleBlock.SIZE, size + 1));
        } else if (length < cfg.icicleMaxLength && level.getBlockState(tip.below()).isAir()) {
            level.setBlockAndUpdate(tip, state.setValue(IcicleBlock.SIZE, IcicleBlock.SEGMENT));
            level.setBlockAndUpdate(tip.below(), ModBlocks.ICICLE.defaultBlockState());
        } else {
            return; // full grown
        }
        if (r.nextInt(STEPS_PER_LAYER) == 0) takeLayer(level, snow);
    }

    /** Knock an icicle loose from {@code from} down to its tip: every block falls. */
    public static void drop(ServerLevel level, BlockPos from) {
        BlockPos tip = from;
        while (level.getBlockState(tip.below()).getBlock() instanceof IcicleBlock) tip = tip.below();
        // Bottom first, so the blocks above don't see their support vanish one at a time.
        for (BlockPos p = tip; p.getY() <= from.getY(); p = p.above()) {
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof IcicleBlock)) break;
            FallingBlockEntity e = FallingBlockEntity.fall(level, p, s);
            e.disableDrop();
            boolean thick = s.getValue(IcicleBlock.SIZE) >= 2;
            e.setHurtsEntities(thick ? 2f : 1f, thick ? 8 : 4);
        }
    }

    private static void shrink(ServerLevel level, BlockPos tip, BlockState state) {
        int size = state.getValue(IcicleBlock.SIZE);
        level.sendParticles(ParticleTypes.FALLING_WATER, tip.getX() + 0.5, tip.getY() + 0.1, tip.getZ() + 0.5, 2, 0.05, 0, 0.05, 0);
        if (size > 0) {
            level.setBlockAndUpdate(tip, state.setValue(IcicleBlock.SIZE, size - 1));
        } else {
            level.removeBlock(tip, false); // the segment above (if any) becomes the tip in updateShape
        }
    }

    /** The snow whose meltwater reaches this eave: on it, or on a neighbour level with it or one step up. */
    private static BlockPos meltSource(ServerLevel level, BlockPos eave) {
        if (SnowColumn.isSnow(level.getBlockState(eave.above()))) return topOf(level, eave.above());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = eave.relative(d);
            if (SnowColumn.isSnow(level.getBlockState(n.above()))
                    && !level.getBlockState(n).isAir()) return topOf(level, n.above());
            if (SnowColumn.isSnow(level.getBlockState(n.above(2)))
                    && !level.getBlockState(n.above()).isAir()) return topOf(level, n.above(2));
        }
        return null;
    }

    private static BlockPos topOf(ServerLevel level, BlockPos snow) {
        while (SnowColumn.isSnow(level.getBlockState(snow.above()))) snow = snow.above();
        return snow;
    }

    /**
     * Meltwater is running: the sun is on the snow, or warmth from a heated building (a fire,
     * furnace or torches inside) reaches the roof. Cold lights like glowstone don't count.
     */
    private static boolean dripping(ServerLevel level, BlockPos snow, BlockPos hang) {
        if (SunUtil.isSunlit(level, snow.above())) return true;
        return Math.max(Heat.atPoint(level, snow.below(2)), Heat.atPoint(level, hang)) >= 0.15f;
    }

    /** The space under the eave opens onto the sky, so it is an outside edge and not a ceiling. */
    private static boolean outdoors(ServerLevel level, BlockPos hang) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = hang.relative(d);
            if (level.getBlockState(n).isAir() && level.canSeeSky(n)) return true;
        }
        return false;
    }

    private static void takeLayer(ServerLevel level, BlockPos snow) {
        BlockState s = level.getBlockState(snow);
        if (s.is(Blocks.SNOW_BLOCK)) {
            level.setBlockAndUpdate(snow, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 7));
        } else if (s.is(Blocks.SNOW)) {
            int n = s.getValue(SnowLayerBlock.LAYERS);
            level.setBlockAndUpdate(snow, n > 1 ? s.setValue(SnowLayerBlock.LAYERS, n - 1) : Blocks.AIR.defaultBlockState());
        }
    }
}
