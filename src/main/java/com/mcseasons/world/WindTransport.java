package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Carries a parcel of snow downwind (leaves have their own physics in {@link LeafSystem}). Parcels drop in wind shadows: the calm
 * space behind walls, buildings and hills. Drifts build up until they reach the top of
 * whatever is sheltering them.
 */
public final class WindTransport {
    private WindTransport() {}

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
    public static boolean carry(ServerLevel level, int sx, int sz, RandomSource r) {
        float s = SeasonClock.windStrength();
        if (s < 0.05f) return false;
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + (r.nextFloat() - 0.5f) * 0.7f;
        double dx = Math.cos(ang), dz = Math.sin(ang);
        float gust = WindField.gust(sx, sz, level.getGameTime(), SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
        int maxDist = 4 + (int) (s * gust * 12);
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
                if (top - prevTop > 4 || r.nextFloat() < 0.3f) return deposit(level, px, pz, top);
            }
            int shelter = shelterTop(level, x, z, dx, dz);
            if (shelter >= top + 2 && r.nextFloat() < 0.75f) {
                if (deposit(level, x, z, shelter)) return true;
            }
            px = x;
            pz = z;
            prevTop = top;
        }
        if (r.nextBoolean()) return deposit(level, px, pz, Integer.MAX_VALUE);
        return false;
    }

    /** Drop the parcel at x/z, but never pile higher than limitY (the top of the shelter). */
    public static boolean deposit(ServerLevel level, int x, int z, int limitY) {
        SnowColumn c = SnowColumn.of(level, x, z);
        if (c.surfaceBlockY() >= limitY) return false;
        if (c.depth() >= SeasonsConfig.get().maxSnowDepthLayers * 2) return false;
        return c.addLayer(level);
    }
}
