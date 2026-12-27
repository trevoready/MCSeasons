package com.mcseasons.world;

import com.mcseasons.season.SeasonState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Avalanche debris: snapped trees and smashed buildings carried along in the snow. It stays
 * buried in the deposit (kept as data, so it doesn't get in the way of the snow simulation)
 * and comes out when the snow over it has melted: a rubble field of fallen logs and wreckage
 * at the foot of the slide path.
 */
public final class Rubble {
    private Rubble() {}

    public static final int MAX_CARRIED = 96;

    /** What a smashed block becomes when it's dumped: broken-off pieces, not doors and beds. Null = nothing left. */
    static BlockState debrisOf(BlockState s) {
        if (s.getBlock() instanceof BedBlock || s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) return null;
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.IMPERMEABLE)) return null; // shredded, shattered
        BlockState d = s.getBlock().defaultBlockState();
        if (d.hasProperty(BlockStateProperties.WATERLOGGED)) d = d.setValue(BlockStateProperties.WATERLOGGED, false);
        return d;
    }

    /** The avalanche stopped: bury its debris in and around the deposit, mostly further down the line it ran. */
    static void bury(ServerLevel level, int x, int z, Direction dir, List<BlockState> debris) {
        if (debris.isEmpty()) return;
        RandomSource r = level.getRandom();
        SeasonState st = SeasonState.get(level.getServer());
        for (BlockState b : debris) {
            int fwd = r.nextInt(5) - 1;
            int side = (int) Math.round(r.nextGaussian() * 1.8);
            int bx = x + dir.getStepX() * fwd + dir.getClockWise().getStepX() * side;
            int bz = z + dir.getStepZ() * fwd + dir.getClockWise().getStepZ() * side;
            if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
            SnowColumn c = SnowColumn.of(level, bx, bz);
            if (c.depth() > 0) {
                st.rubble.computeIfAbsent(BlockPos.asLong(bx, 0, bz), k -> new ArrayList<>()).add(b);
            } else {
                place(level, bx, bz, b, r);
            }
        }
        st.setDirty();
        debris.clear();
    }

    /** Debris dropped into water settles on the bottom: logs and stones replace the deepest water there. */
    static void sink(ServerLevel level, int x, int z, Direction dir, List<BlockState> debris) {
        RandomSource r = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (BlockState b : debris) {
            int bx = x + dir.getStepX() * r.nextInt(3) + (int) Math.round(r.nextGaussian());
            int bz = z + dir.getStepZ() * r.nextInt(3) + (int) Math.round(r.nextGaussian());
            if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, bx, bz) - 1;
            int min = Math.max(level.getMinY(), y - 40);
            m.set(bx, y, bz);
            if (!level.getFluidState(m).is(net.minecraft.tags.FluidTags.WATER)) continue; // landed on the shore: lost in the splash
            while (m.getY() > min && level.getFluidState(m.below()).is(net.minecraft.tags.FluidTags.WATER)) m.move(0, -1, 0);
            BlockPos bed = m.below();
            if (!level.getBlockState(bed).isFaceSturdy(level, bed, Direction.UP)) continue;
            if (b.hasProperty(RotatedPillarBlock.AXIS)) b = b.setValue(RotatedPillarBlock.AXIS, r.nextBoolean() ? Direction.Axis.X : Direction.Axis.Z);
            if (b.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
                b = b.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
            }
            level.setBlock(m.immutable(), b, Block.UPDATE_ALL);
        }
        debris.clear();
    }

    /** Snow settles over a flower or sapling: it waits under the snow. */
    static void coverPlant(ServerLevel level, int x, int z, BlockState plant) {
        SeasonState st = SeasonState.get(level.getServer());
        if (st.buriedPlants.size() >= 100_000) return; // lost to the cold
        st.buriedPlants.put(BlockPos.asLong(x, 0, z), plant);
        st.setDirty();
    }

    /** The snow over a column is gone: anything buried there comes out. */
    static void emerge(ServerLevel level, int x, int z) {
        SeasonState st = SeasonState.get(level.getServer());
        if (!st.buriedPlants.isEmpty()) {
            BlockState plant = st.buriedPlants.remove(BlockPos.asLong(x, 0, z));
            if (plant != null) {
                st.setDirty();
                SnowColumn c = SnowColumn.of(level, x, z);
                BlockPos at = new BlockPos(x, c.baseY(), z);
                BlockState here = level.getBlockState(at);
                if ((here.isAir() || here.canBeReplaced()) && here.getFluidState().isEmpty() && plant.canSurvive(level, at)) {
                    level.setBlock(at, plant, Block.UPDATE_ALL);
                }
            }
        }
        if (st.rubble.isEmpty()) return;
        List<BlockState> list = st.rubble.remove(BlockPos.asLong(x, 0, z));
        if (list == null) return;
        st.setDirty();
        for (BlockState b : list) place(level, x, z, b, level.getRandom());
    }

    /** A later avalanche scoured the snow away and picks the buried debris up again. */
    static void pickUp(ServerLevel level, int x, int z, List<BlockState> into) {
        SeasonState st = SeasonState.get(level.getServer());
        if (st.rubble.isEmpty()) return;
        List<BlockState> list = st.rubble.get(BlockPos.asLong(x, 0, z));
        if (list == null) return;
        while (!list.isEmpty() && into.size() < MAX_CARRIED) into.add(list.remove(list.size() - 1));
        if (list.isEmpty()) st.rubble.remove(BlockPos.asLong(x, 0, z));
        st.setDirty();
    }

    /** Puts a piece on the ground here, on top of the pile if there's already wreckage, or beside it. */
    private static void place(ServerLevel level, int x, int z, BlockState b, RandomSource r) {
        if (b.hasProperty(RotatedPillarBlock.AXIS)) {
            // Logs come to rest lying down.
            b = b.setValue(RotatedPillarBlock.AXIS, r.nextBoolean() ? Direction.Axis.X : Direction.Axis.Z);
        }
        int[][] tries = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        int start = r.nextInt(3) == 0 ? r.nextInt(tries.length) : 0;
        for (int i = 0; i < tries.length; i++) {
            int[] t = tries[(start + i) % tries.length];
            int px = x + t[0], pz = z + t[1];
            if (!level.hasChunk(px >> 4, pz >> 4)) continue;
            SnowColumn c = SnowColumn.of(level, px, pz);
            BlockPos pos = new BlockPos(px, c.depth() > 0 ? c.topSnowY() + 1 : c.baseY(), pz);
            if (pileHeight(level, pos) >= 2) continue; // spread out rather than build towers
            if (!SnowColumn.passable(level.getBlockState(pos))) continue;
            BlockState below = level.getBlockState(pos.below());
            if (!below.isFaceSturdy(level, pos.below(), Direction.UP) && !below.is(BlockTags.LOGS)) continue;
            level.setBlock(pos, b, Block.UPDATE_ALL);
            return;
        }
    }

    private static int pileHeight(ServerLevel level, BlockPos pos) {
        int h = 0;
        BlockPos p = pos.below();
        while (h < 3 && !Runoff.natural(level.getBlockState(p)) && !level.getBlockState(p).isAir()) {
            h++;
            p = p.below();
        }
        return h;
    }
}
