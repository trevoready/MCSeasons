package com.mcseasons.world;

import com.mcseasons.ModParticles;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Carries a parcel of snow or leaves downwind. Parcels drop in wind shadows: the calm
 * space behind walls, buildings and hills. Drifts build up until they reach the top of
 * whatever is sheltering them.
 */
public final class WindTransport {
    private WindTransport() {}

    public enum Kind { SNOW, LEAVES }

    private static int carriesThisTick;

    public static void resetBudget() { carriesThisTick = 0; }

    public static boolean budget() {
        return carriesThisTick++ < SeasonsConfig.get().maxWindCarriesPerTick;
    }

    /** Height of the real obstacle in a column: terrain and walls. Snow and leaves don't count. */
    private static int groundY(ServerLevel level, int x, int z) {
        return SnowColumn.obstacleTop(level, x, z);
    }

    /**
     * Height of the tallest wall-like obstacle up to 4 blocks upwind. An obstacle only shelters
     * as high as it also reaches sideways (across the wind), so a lone tree trunk or post
     * doesn't grow a tower-high drift behind it.
     */
    static int shelterTop(ServerLevel level, int x, int z, double dx, double dz) {
        int best = Integer.MIN_VALUE;
        int sideX = (int) Math.round(-dz), sideZ = (int) Math.round(dx);
        if (sideX == 0 && sideZ == 0) sideX = 1;
        for (int k = 1; k <= 4; k++) {
            int ux = Mth.floor(x + 0.5 - dx * k);
            int uz = Mth.floor(z + 0.5 - dz * k);
            if (!level.hasChunk(ux >> 4, uz >> 4)) continue;
            int h = groundY(level, ux, uz);
            if (h <= best) continue;
            int side = Math.max(groundY(level, ux + sideX, uz + sideZ), groundY(level, ux - sideX, uz - sideZ));
            best = Math.max(best, Math.min(h, side));
        }
        return best;
    }

    public static boolean isExposed(ServerLevel level, int x, int z, int surfaceY) {
        float s = SeasonClock.windStrength();
        if (s < 0.05f) return false;
        return shelterTop(level, x, z, SeasonClock.windX / s, SeasonClock.windZ / s) < surfaceY + 2;
    }

    /** Returns true if the parcel landed somewhere. */
    public static boolean carry(ServerLevel level, int sx, int sz, Kind kind, RandomSource r) {
        float s = SeasonClock.windStrength();
        if (s < 0.05f) return false;
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + (r.nextFloat() - 0.5f) * 0.7f;
        double dx = Math.cos(ang), dz = Math.sin(ang);
        int maxDist = 4 + (int) (s * 14);
        int prevTop = groundY(level, sx, sz);
        double fx = sx + 0.5, fz = sz + 0.5;
        int px = sx, pz = sz;
        for (int i = 0; i < maxDist; i++) {
            fx += dx;
            fz += dz;
            int x = Mth.floor(fx), z = Mth.floor(fz);
            if (x == px && z == pz) continue;
            if (!level.hasChunk(x >> 4, z >> 4)) return false;
            int top = groundY(level, x, z);
            if (top - prevTop >= 2) {
                // Wall ahead: some piles up against the windward face, tall walls stop everything.
                if (top - prevTop > 4 || r.nextFloat() < 0.3f) return deposit(level, px, pz, kind, top);
            }
            int shelter = shelterTop(level, x, z, dx, dz);
            int need = kind == Kind.LEAVES ? 1 : 2;
            if (shelter >= top + need && r.nextFloat() < 0.75f) {
                if (deposit(level, x, z, kind, shelter)) return true;
            }
            px = x;
            pz = z;
            prevTop = top;
        }
        if (kind == Kind.LEAVES || r.nextBoolean()) return deposit(level, px, pz, kind, Integer.MAX_VALUE);
        return false;
    }

    /** Drop the parcel at x/z, but never pile higher than limitY (the top of the shelter). */
    public static boolean deposit(ServerLevel level, int x, int z, Kind kind, int limitY) {
        SnowColumn c = SnowColumn.of(level, x, z);
        if (c.surfaceBlockY() >= limitY) return false;
        if (kind == Kind.SNOW) {
            if (c.depth() >= SeasonsConfig.get().maxSnowDepthLayers * 2) return false;
            return c.addLayer(level);
        }
        if (c.depth() > 0) return false; // leaves landing on snow get buried / lost
        boolean ok = addLeafLayer(level, c);
        if (ok) {
            level.sendParticles(ModParticles.FALLING_LEAF, x + 0.5, c.baseY() + 0.6, z + 0.5, 3, 0.3, 0.2, 0.3, 0);
        }
        return ok;
    }

    static boolean addLeafLayer(ServerLevel level, SnowColumn c) {
        BlockState sup = level.getBlockState(c.support());
        if (sup.is(ModBlocks.LEAF_PILE)) {
            int layers = sup.getValue(LeafPileBlock.LAYERS);
            if (layers >= 8) return false;
            level.setBlock(c.support(), sup.setValue(LeafPileBlock.LAYERS, layers + 1), Block.UPDATE_ALL);
            return true;
        }
        if (sup.getBlock() instanceof LeavesBlock) return false; // don't pile on treetops
        BlockPos pos = new BlockPos(c.x(), c.baseY(), c.z());
        if (!SnowColumn.passable(level.getBlockState(pos))) return false;
        BlockState pile = ModBlocks.LEAF_PILE.defaultBlockState();
        if (!pile.canSurvive(level, pos)) return false;
        level.setBlock(pos, pile, Block.UPDATE_ALL);
        return true;
    }
}
