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
        RandomSource r = level.random;
        float rate = cfg.columnsPerChunkPerTick;
        int n = (int) rate + (r.nextFloat() < rate - (int) rate ? 1 : 0);
        if (n == 0) return;
        ChunkPos cp = chunk.getPos();
        for (int i = 0; i < n; i++) {
            processColumn(level, cp.getMinBlockX() + r.nextInt(16), cp.getMinBlockZ() + r.nextInt(16), r, cfg);
        }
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
        SnowReactor.tick(level.getGameTime());
        PlayerClimate.tick(level);
        WindTransport.resetBudget();
        SnowReactor.runInternal(() -> Runoff.tick(level));
        SnowReactor.runInternal(() -> WaterSim.tick(level));
        if (WaterSim.enabled()) SnowReactor.runInternal(() -> Groundwater.tick(level));
    }

    /** Runs a burst of column updates around a point: fast-forwards weather effects for testing. */
    public static int simulateAt(ServerLevel level, int cx, int cz, int radius, int columns) {
        RandomSource r = level.random;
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
