package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * Each tick, samples random columns around every player in the overworld and lets each
 * system act on them. The work per tick is fixed, so cost scales with players, not world size.
 */
public final class WorldSim {
    private WorldSim() {}

    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        SeasonsConfig cfg = SeasonsConfig.get();
        RandomSource r = level.random;
        WindTransport.resetBudget();
        int radius = Math.max(8, cfg.simulationRadius);
        for (ServerPlayer p : level.players()) {
            int px = p.getBlockX(), pz = p.getBlockZ();
            for (int i = 0; i < cfg.columnsPerPlayerPerTick; i++) {
                int x = px + r.nextInt(radius * 2 + 1) - radius;
                int z = pz + r.nextInt(radius * 2 + 1) - radius;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                WaterSystem.process(level, x, z, r);
                SnowSystem.process(level, x, z, r);
                if (cfg.leaves) LeafSystem.process(level, x, z, r);
            }
        }
        stepGlobal(level);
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
            WaterSystem.process(level, x, z, r);
            SnowSystem.process(level, x, z, r);
            if (cfg.leaves) LeafSystem.process(level, x, z, r);
            done++;
        }
        return done;
    }

    private static void stepGlobal(ServerLevel level) {
        StructureLoad.tickPending();
        AvalancheManager.tick(level.getGameTime());
        PlayerClimate.tick(level);
    }
}
