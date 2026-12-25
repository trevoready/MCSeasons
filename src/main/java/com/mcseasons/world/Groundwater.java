package com.mcseasons.world;

import com.mcseasons.season.SeasonState;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The water table under each 128x128 region (FULL_SIM only). Rain that soaks in fills it;
 * it feeds springs and gives rivers and lakes above sea level a baseflow between storms; it
 * slowly drains away deep. A long drought lowers it, so springs weaken and streams shrink.
 */
public final class Groundwater {
    private Groundwater() {}

    /** Units of water a region's aquifer holds when full (4000 blocks of water). */
    private static final float CAP = 32000f;
    /** Spring discharge at a full water table, units per tick (a block of water every 8 seconds). */
    private static final float SPRING_RATE = 0.05f;
    /** Baseflow seeping into a river or lake column at a full water table, units per day. */
    private static final float BASEFLOW = 1.0f;
    /** Share of the store lost to deep drainage per day. */
    private static final float DEEP_LOSS = 0.02f;
    private static final int MAX_SPRINGS = 4096;
    private static final int SPRINGS_PER_TICK = 4;

    private static long region(int x, int z) { return BlockPos.asLong(x >> 7, 0, z >> 7); }

    /** How full the water table under (x, z) is, 0..1. */
    public static float fill(ServerLevel level, int x, int z) {
        return SeasonState.get(level.getServer()).groundwater.get(region(x, z));
    }

    /** Water soaking into the ground. */
    public static void recharge(ServerLevel level, int x, int z, float units) {
        if (units <= 0) return;
        SeasonState st = SeasonState.get(level.getServer());
        long k = region(x, z);
        st.groundwater.put(k, Math.min(1f, st.groundwater.get(k) + units / CAP));
        st.setDirty();
    }

    /** Draws up to {@code units} out of the ground; returns what came. */
    private static float take(SeasonState st, int x, int z, float units) {
        long k = region(x, z);
        float have = st.groundwater.get(k) * CAP;
        float got = Math.min(have, units);
        st.groundwater.put(k, (have - got) / CAP);
        st.setDirty();
        return got;
    }

    /** Seepage into a river or lake column visited by the sweep, {@code days} since its last visit. */
    static float baseflow(ServerLevel level, int x, int z, float days) {
        SeasonState st = SeasonState.get(level.getServer());
        float f = st.groundwater.get(region(x, z));
        return take(st, x, z, BASEFLOW * f * f * days); // a low table barely seeps
    }

    /**
     * Water coming out of a hillside (natural ground under it and on most sides, open on one):
     * remembered as a spring, which keeps flowing for as long as the water table lasts.
     */
    static void noteSpring(ServerLevel level, BlockPos p) {
        SeasonState st = SeasonState.get(level.getServer());
        if (st.springs.size() >= MAX_SPRINGS || st.springs.contains(p.asLong())) return;
        if (p.getY() < level.getSeaLevel()) return;
        if (!Runoff.natural(level.getBlockState(p.below()))) return;
        int rock = 0, open = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = level.getBlockState(p.relative(d));
            if (Runoff.natural(n)) rock++;
            else if (WaterSim.free(n)) open++;
        }
        if (rock >= 2 && open >= 1) {
            st.springs.add(p.asLong());
            st.setDirty();
        }
    }

    private static int cursor;

    public static void tick(ServerLevel level) {
        SeasonState st = SeasonState.get(level.getServer());
        if (level.getGameTime() % 1200 == 0 && !st.groundwater.isEmpty()) {
            float keep = 1f - DEEP_LOSS / 20f; // 1200 ticks = a twentieth of a day
            for (var e : st.groundwater.long2FloatEntrySet()) e.setValue(e.getFloatValue() * keep);
            st.setDirty();
        }
        int n = st.springs.size();
        if (n == 0) return;
        // Each spring comes round every n / SPRINGS_PER_TICK ticks and delivers that long's flow.
        float interval = Math.max(1f, n / (float) SPRINGS_PER_TICK);
        var it = st.springs.iterator();
        cursor %= n;
        it.skip(cursor);
        LongArrayList gone = new LongArrayList();
        for (int i = 0; i < SPRINGS_PER_TICK && it.hasNext(); i++, cursor++) {
            long key = it.nextLong();
            BlockPos p = BlockPos.of(key);
            if (!level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (!WaterSim.free(s) && !WaterSim.isSource(s)) { // built over or filled in
                gone.add(key);
                continue;
            }
            float f = st.groundwater.get(region(p.getX(), p.getZ()));
            float flow = take(st, p.getX(), p.getZ(), SPRING_RATE * f * interval);
            if (flow > 0.01f) WaterSim.addWater(level, p.getX(), p.getY(), p.getZ(), flow);
        }
        if (!it.hasNext()) cursor = 0;
        for (long k : gone) st.springs.remove(k);
        if (!gone.isEmpty()) st.setDirty();
    }

    public static String stats(ServerLevel level, int x, int z) {
        SeasonState st = SeasonState.get(level.getServer());
        return String.format("Groundwater: %.0f%% full here; %d springs remembered", fill(level, x, z) * 100, st.springs.size());
    }
}
