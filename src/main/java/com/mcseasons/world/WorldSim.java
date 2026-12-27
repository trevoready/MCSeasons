package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Weather acts on every ticking chunk of the overworld (the same chunks vanilla random-ticks),
 * a few random columns per chunk per tick. Cost scales with loaded area, tunable with
 * {@code columnsPerChunkPerTick}.
 */
public final class WorldSim {
    private WorldSim() {}

    /** Called from ServerLevel.tickChunk for every ticking chunk. */
    public static void tickChunk(ServerLevel level, LevelChunk chunk) {
        if (level.dimension() != Level.OVERWORLD) return;
        SeasonsConfig cfg = SeasonsConfig.get();
        RandomSource r = level.getRandom();
        float rate = cfg.columnsPerChunkPerTick;
        int n = (int) rate + (r.nextFloat() < rate - (int) rate ? 1 : 0);
        if (n == 0) return;
        ChunkPos cp = chunk.getPos();
        for (int i = 0; i < n; i++) {
            processColumn(level, cp.getMinBlockX() + r.nextInt(16), cp.getMinBlockZ() + r.nextInt(16), r, cfg);
        }
        // Storms: extra wind-only passes, so a gale strips trees and drifts snow across the whole
        // landscape at once rather than at the slow pace of the regular weather columns.
        float extra = stormPasses(cfg) * rate;
        int m = (int) extra + (r.nextFloat() < extra - (int) extra ? 1 : 0);
        for (int i = 0; i < m; i++) {
            int x = cp.getMinBlockX() + r.nextInt(16), z = cp.getMinBlockZ() + r.nextInt(16);
            SnowReactor.runInternal(() -> {
                if (cfg.windDrifts) SnowSystem.windOnly(level, x, z, r);
                if (cfg.leaves) LeafSystem.process(level, x, z, r);
            });
        }
    }

    /** Extra wind passes per regular column: none in a breeze, about 4 in a full gale. */
    private static float stormPasses(SeasonsConfig cfg) {
        float s = com.mcseasons.season.SeasonClock.windStrength();
        return Math.max(0f, s - 0.35f) * 6f * cfg.stormWind;
    }

    static void processColumn(ServerLevel level, int x, int z, RandomSource r, SeasonsConfig cfg) {
        SnowReactor.runInternal(() -> {
            WaterSystem.process(level, x, z, r);
            SnowSystem.process(level, x, z, r);
            if (cfg.leaves) LeafSystem.process(level, x, z, r);
            WoodRot.columnTick(level, x, z, r);
        });
    }

    /** Once per server tick, after all chunks have ticked. */
    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        SnowReactor.runInternal(() -> {
            StructureLoad.tickPending();
            AvalancheManager.tick(level.getGameTime());
            Collapse.tick(level);
        });
        if (level.getGameTime() % 600 == 0) WoodRot.validate(level);
        if (!JOBS.isEmpty()) SnowReactor.runInternal(() -> runJobs(level));
        SnowReactor.tick(level.getGameTime());
        PlayerClimate.tick(level);
        Thermal.tick(level);
        Heatmap.tick(level);
        WindTransport.resetBudget();
        SnowReactor.runInternal(() -> Runoff.tick(level));
        SnowReactor.runInternal(() -> WaterSim.tick(level));
        if (WaterSim.enabled()) SnowReactor.runInternal(() -> Groundwater.tick(level));
    }

    /** A fast-forward in progress: run a slice each tick so the server keeps ticking. */
    private static final class Job {
        final int cx, cz, radius, total;
        int left, done;
        final long start = System.nanoTime();
        final java.util.function.Consumer<String> report;
        Job(int cx, int cz, int radius, int columns, java.util.function.Consumer<String> report) {
            this.cx = cx; this.cz = cz; this.radius = radius; this.total = columns; this.left = columns; this.report = report;
        }
    }

    private static final java.util.ArrayDeque<Job> JOBS = new java.util.ArrayDeque<>();
    /** Milliseconds of each tick a fast-forward may use. */
    private static final long SLICE_NANOS = 20_000_000L;

    /** Queues a fast-forward of {@code columns} column updates around a point; reports when finished. */
    public static void queueSimulation(int cx, int cz, int radius, int columns, java.util.function.Consumer<String> report) {
        JOBS.add(new Job(cx, cz, radius, columns, report));
    }

    public static void clearJobs() { JOBS.clear(); }

    private static void runJobs(ServerLevel level) {
        Job j = JOBS.peek();
        if (j == null) return;
        long end = System.nanoTime() + SLICE_NANOS;
        while (j.left > 0 && System.nanoTime() < end) {
            int n = Math.min(j.left, 256);
            j.done += simulateAt(level, j.cx, j.cz, j.radius, n);
            j.left -= n;
        }
        if (j.left <= 0) {
            JOBS.poll();
            j.report.accept(String.format(java.util.Locale.ROOT, "Simulated %d columns around %d %d in %.1f s",
                    j.done, j.cx, j.cz, (System.nanoTime() - j.start) / 1e9));
        }
    }

    /** Runs a burst of column updates around a point: fast-forwards weather effects for testing. */
    public static int simulateAt(ServerLevel level, int cx, int cz, int radius, int columns) {
        RandomSource r = level.getRandom();
        SeasonsConfig cfg = SeasonsConfig.get();
        int done = 0;
        for (int i = 0; i < columns; i++) {
            if (i % 64 == 0) WindTransport.resetBudget();
            int x = cx + r.nextInt(radius * 2 + 1) - radius;
            int z = cz + r.nextInt(radius * 2 + 1) - radius;
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            processColumn(level, x, z, r, cfg);
            done++;
        }
        return done;
    }
}
