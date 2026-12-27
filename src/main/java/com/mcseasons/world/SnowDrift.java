package com.mcseasons.world;

import com.mcseasons.ModParticles;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * Blowing and drifting snow, built the same way as the leaf engine ({@link LeafSystem}):
 * <ol>
 * <li><b>Flight</b>: flakes fall about a block per second, so in wind they come down at a
 * slant. A flake that hits a wall drops at its foot; one skimming over a wall drops into the
 * calm air behind it. Trees catch some on their crowns. In blizzards, snow scoured off the
 * ground is lifted and flies too.</li>
 * <li><b>Saltation</b>: loose snow on the ground bounces downwind in gusts and stops in
 * lulls, against steps and walls, and in hollows, so trenches and dug paths fill back in.
 * Cold powder moves in a breeze; wet snow near melting needs a gale.</li>
 * <li><b>Drifts</b>: behind any obstacle the drift can build up to the obstacle's top,
 * tapering downwind at about 1 in 6: the long wedge you see behind walls, hedges and
 * ridges. Once a drift is full, snow skims over it and carries on, and lee slopes get loaded.
 * Exposed snow on open ground and windward slopes is stripped.</li>
 * </ol>
 * Wind is gusty ({@link WindField}), so snow moves in bursts.
 */
public final class SnowDrift {
    private SnowDrift() {}

    /** Snowflakes fall about a block per second. */
    private static final double FALL_SPEED = 0.05;
    /** Ground-level push that sets cold powder moving. */
    public static final float THRESHOLD = 0.15f;

    // ------------------------------------------------------------------ entry points

    /** A flake of falling snow over column x/z, in wind. */
    public static void snowfall(ServerLevel level, int x, int z, RandomSource r) {
        SnowColumn c = SnowColumn.of(level, x, z);
        fly(level, x, z, c.surface() / 8.0 + 4, r);
    }

    /** Wind strips a layer or two off exposed snow and sends it on. Returns true if it took snow. */
    public static boolean scour(ServerLevel level, SnowColumn c, RandomSource r) {
        float s = SeasonClock.windStrength();
        if (s < 0.1f || c.depth() <= 0) return false;
        int x = c.x(), z = c.z();
        double dx = SeasonClock.windX / s, dz = SeasonClock.windZ / s;
        int g = Terrain.groundY(level, x, z);
        int limit = leeLimit(level, x, z, dx, dz, g);
        if (limit != Integer.MIN_VALUE && c.surface() <= limit + 1) return false; // sitting in a drift's shelter
        float gust = WindField.gust(x, z, level.getGameTime(), SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
        float push = s * gust * WindField.heightFactor(0);
        BlockPos top = new BlockPos(x, c.topSnowY(), z);
        float thr = THRESHOLD * stickiness(level, top);
        if (level.getBlockState(top).is(Blocks.SNOW_BLOCK)) thr *= 1.4f; // settled, wind-packed snow
        if (push < thr + 0.02f || r.nextFloat() > (push - thr) * 2.5f) return false;
        if (hollow(level, x, z, c.surface())) return false;
        if (!WindTransport.budget()) return false;
        // Blown snow goes with about the cube of wind speed: a blizzard strips open ground in sheets.
        float storm = WindField.stormFactor(push, thr + 0.1f);
        int want = Math.min(6, Math.max(push > thr + 0.3f ? 2 : 1, Math.round(storm)));
        int removed = c.removeLayers(level, want);
        if (removed <= 0) return false;
        level.sendParticles(ModParticles.BLOWING_SNOW, x + 0.5, c.surfaceBlockY() + 0.2, z + 0.5, 4 + removed * 3, 0.5, 0.1, 0.5, 0);
        // The stronger the wind, the more of it is lifted into the air instead of bouncing along.
        float suspend = push > 0.4f ? Math.clamp((push - 0.4f) * 2.5f, 0.3f, 0.85f) : 0f;
        for (int i = 0; i < removed; i++) {
            if (i > 0 && !WindTransport.budget()) {
                deposit(level, x, z, r); // out of budget: put it back rather than lose it
                continue;
            }
            if (r.nextFloat() < suspend) fly(level, x, z, c.surface() / 8.0 + 1.5 + r.nextFloat() * 3, r); // suspended in the gale
            else saltate(level, x, z, r, 3 + (int) (push * 20), true);
        }
        return true;
    }

    // ------------------------------------------------------------------ flight

    private static void fly(ServerLevel level, int x, int z, double startY, RandomSource r) {
        float s = SeasonClock.windStrength();
        double ground = SnowColumn.of(level, x, z).surface() / 8.0;
        double h = Math.max(0.5, startY - ground);
        if (s < 0.05f) {
            deposit(level, x, z, r);
            return;
        }
        float gust = WindField.gust(x, z, level.getGameTime(), SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
        double speed = s * gust * WindField.heightFactor(h) * 0.5;
        double dist = Math.min(24, speed * h / FALL_SPEED * (0.7 + r.nextFloat() * 0.6));
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + r.nextGaussian() * 0.2;
        double dx = Math.cos(ang), dz = Math.sin(ang);

        double fx = x + 0.5, fz = z + 0.5;
        int px = x, pz = z;
        for (double d = 0.7; d < dist; d += 0.7) {
            fx += dx * 0.7;
            fz += dz * 0.7;
            int cx = Mth.floor(fx), cz = Mth.floor(fz);
            if (cx == px && cz == pz) continue;
            if (!level.hasChunk(cx >> 4, cz >> 4)) return;
            double fy = startY - h * d / dist;
            int cg = Terrain.groundY(level, cx, cz);
            if (cg > fy) { // a wall or hillside: drops at its foot
                deposit(level, px, pz, r);
                return;
            }
            if (r.nextFloat() < 0.3f && LeafSpecies.isLeaves(level.getBlockState(new BlockPos(cx, Mth.floor(fy), cz)))) {
                SnowColumn.of(level, cx, cz).addLayer(level); // caught on a tree crown
                return;
            }
            if (fy - cg >= 9) { // high above anything snow could reach
                px = cx;
                pz = cz;
                continue;
            }
            SnowColumn col = SnowColumn.of(level, cx, cz);
            if (col.surface() / 8.0 > fy) { // ran into the face of a drift
                saltate(level, cx, cz, r, 2, false);
                return;
            }
            if (fy - cg < 6 && r.nextFloat() < 0.5f) {
                int limit = leeLimit(level, cx, cz, dx, dz, cg);
                if (limit > col.surface() && fy * 8 < limit + 12) { // the eddy behind a wall pulls it down
                    deposit(level, cx, cz, r);
                    return;
                }
            }
            px = cx;
            pz = cz;
        }
        float push = s * gust * WindField.heightFactor(0);
        saltate(level, px, pz, r, 2 + (int) (push * 16), false);
    }

    // ------------------------------------------------------------------ saltation

    private static void saltate(ServerLevel level, int x, int z, RandomSource r, int maxSteps, boolean leaveStart) {
        float s = SeasonClock.windStrength();
        if (s < 0.05f) maxSteps = leaveStart ? 1 : 0;
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + r.nextGaussian() * 0.25;
        double dx = Math.cos(ang), dz = Math.sin(ang);
        double fx = x + 0.5, fz = z + 0.5;
        int cx = x, cz = z;
        long time = level.getGameTime();
        int here = SnowColumn.of(level, cx, cz).surface();
        float thr = THRESHOLD * stickiness(level, new BlockPos(x, here / 8, z)); // biome lookups are slow: once per parcel
        for (int i = 0; i < maxSteps * 2; i++) {
            boolean moved = cx != x || cz != z;
            if (moved || !leaveStart) {
                int g = Terrain.groundY(level, cx, cz);
                int limit = leeLimit(level, cx, cz, dx, dz, g);
                if (limit > here && r.nextFloat() < 0.7f) break; // calm air over a drift that isn't full yet
                float gust = WindField.gust(cx, cz, time, SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
                float push = s * gust * WindField.heightFactor(0);
                if (push < thr) break; // a lull
            }
            fx += dx * 0.7;
            fz += dz * 0.7;
            int nx = Mth.floor(fx), nz = Mth.floor(fz);
            if (nx == cx && nz == cz) continue;
            if (!level.hasChunk(nx >> 4, nz >> 4)) break;
            int next = SnowColumn.of(level, nx, nz).surface();
            int rise = next - here;
            // Trenches and dug paths fill in (only worth checking when the way ahead rises).
            if (rise >= 2 && (moved || !leaveStart) && hollow(level, cx, cz, here)) break;
            if (rise >= 8) break; // piles against a step or wall, building a ramp it can climb later
            if (rise >= 4 && r.nextFloat() < 0.5f) break;
            cx = nx;
            cz = nz;
            here = next;
        }
        deposit(level, cx, cz, r);
    }

    // ------------------------------------------------------------------ helpers

    /** Lays a layer at x/z. Snow landing on open water melts into it. */
    private static boolean deposit(ServerLevel level, int x, int z, RandomSource r) {
        if (!level.hasChunk(x >> 4, z >> 4)) return false;
        SnowColumn c = SnowColumn.of(level, x, z);
        if (c.depth() >= SeasonsConfig.get().maxSnowDepthLayers * 2) return false;
        if (c.depth() == 0 && level.getFluidState(c.support()).is(FluidTags.WATER)) return false;
        if (!c.addLayer(level)) return false;
        SnowColumn after = SnowColumn.of(level, x, z);
        StructureLoad.check(level, after);
        // Drifts are shaped by the wind limits already; an occasional slide check catches the rest.
        if (r.nextInt(4) == 0) SnowSystem.trySlide(level, after, r, 0);
        return true;
    }

    /**
     * How high (in layers) a drift can build at x/z behind the obstacles upwind: up to the
     * obstacle's top right behind it, tapering at about 1 in 6 downwind, out to six times its
     * height. MIN_VALUE if nothing shelters the column.
     */
    static int leeLimit(ServerLevel level, int x, int z, double dx, double dz, int g) {
        return Terrain.scanUpwind(level, x, z, dx, dz, g, 1, 6, 12, (top, k) -> top * 8 - (k - 1) * 4 / 3);
    }

    /** A column lower than all four neighbours by a quarter block or more. */
    private static boolean hollow(ServerLevel level, int x, int z, int surface) {
        return SnowColumn.of(level, x + 1, z).surface() >= surface + 2
                && SnowColumn.of(level, x - 1, z).surface() >= surface + 2
                && SnowColumn.of(level, x, z + 1).surface() >= surface + 2
                && SnowColumn.of(level, x, z - 1).surface() >= surface + 2;
    }

    /**
     * How much harder wet snow is to move: 1 for cold powder, up to 3 for snow near melting.
     * Uses the biome's temperature with the season and altitude applied.
     */
    /** 0 for cold powder, 1 for snow at the melting point. */
    public static float wetness(Level level, BlockPos pos) {
        return (stickiness(level, pos) - 1f) / 2f;
    }

    public static float stickiness(Level level, BlockPos pos) {
        float base = level.getBiome(pos).value().getBaseTemperature();
        float t = base + SeasonClock.temperatureOffset(base)
                - Math.max(0, pos.getY() - 80) * 0.00125f;
        float wet = Math.clamp((t + 0.2f) / 0.35f, 0f, 1f);
        return 1f + wet * 2f;
    }
}
