package com.mcseasons.world;

import com.mcseasons.block.ModBlocks;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The real shape of the land as the wind sees it: terrain, walls and buildings, without the
 * snow and leaves lying on them. Heights are cached for one tick, since a single blizzard
 * tick asks for the same columns many times over.
 */
public final class Terrain {
    private Terrain() {}

    private static final Long2IntOpenHashMap GROUND = new Long2IntOpenHashMap();

    static { GROUND.defaultReturnValue(Integer.MIN_VALUE); }

    /** Called once per tick (and during /seasons simulate bursts). */
    public static void clearCache() { GROUND.clear(); }

    /**
     * Top of the real ground in a column (first air above it), without the snow and leaf piles
     * lying on it. Leaves count when they stand on the ground (a hedge or bush is a wall to the
     * wind), but a tree crown with open air under it doesn't: the wind blows under it.
     */
    public static int groundY(ServerLevel level, int x, int z) {
        long key = (long) x << 32 | (z & 0xFFFFFFFFL);
        int cached = GROUND.get(key);
        if (cached != Integer.MIN_VALUE) return cached;
        int minY = level.getMinBuildHeight();
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        y = skipLoose(level, m, y, minY);
        if (LeafSpecies.isLeaves(level.getBlockState(m))) {
            int top = y;
            while (y > minY && LeafSpecies.isLeaves(level.getBlockState(m))) m.setY(--y);
            BlockState under = level.getBlockState(m);
            boolean hedge = !under.isAir() && !under.is(BlockTags.LOGS) && !SnowColumn.passable(under);
            if (hedge) {
                y = top;
            } else {
                y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                m.setY(y);
                y = skipLoose(level, m, y, minY);
            }
        }
        if (GROUND.size() > 200_000) GROUND.clear();
        GROUND.put(key, y + 1);
        return y + 1;
    }

    /** Steps down past snow and leaf piles; leaves {@code m} on the first other block. */
    private static int skipLoose(ServerLevel level, BlockPos.MutableBlockPos m, int y, int minY) {
        while (y > minY) {
            BlockState s = level.getBlockState(m);
            if (!SnowColumn.isSnow(s) && !s.is(ModBlocks.LEAF_PILE)) break;
            m.setY(--y);
        }
        return y;
    }

    /**
     * Scans upwind for wall-like obstacles that shelter column x/z (ground at g). An obstacle
     * counts if it stands at least {@code minHeight} above g, is within {@code reach} times its
     * height, and is also that tall to the side (across the wind), so a lone post or trunk
     * doesn't shelter a long strip.
     *
     * @param visit called with (obstacle top, distance upwind) for each sheltering obstacle;
     *              returns the value to keep, the best of which is returned
     */
    static int scanUpwind(ServerLevel level, int x, int z, double dx, double dz, int g,
                          int minHeight, int reach, int maxDist, Visitor visit) {
        int best = Integer.MIN_VALUE;
        int sideX = (int) Math.round(-dz), sideZ = (int) Math.round(dx);
        if (sideX == 0 && sideZ == 0) sideX = 1;
        int tallest = Integer.MIN_VALUE;
        for (int k = 1; k <= maxDist; k++) {
            int ux = Mth.floor(x + 0.5 - dx * k);
            int uz = Mth.floor(z + 0.5 - dz * k);
            if (!level.hasChunk(ux >> 4, uz >> 4)) continue;
            int h = groundY(level, ux, uz);
            if (h - g < minHeight || k > reach * (h - g) || h <= tallest) continue;
            int side = Math.max(groundY(level, ux + sideX, uz + sideZ), groundY(level, ux - sideX, uz - sideZ));
            int top = Math.min(h, side);
            if (top - g < minHeight || k > reach * (top - g)) continue;
            tallest = Math.max(tallest, top);
            best = Math.max(best, visit.value(top, k));
        }
        return best;
    }

    @FunctionalInterface
    interface Visitor {
        int value(int top, int distance);
    }
}
