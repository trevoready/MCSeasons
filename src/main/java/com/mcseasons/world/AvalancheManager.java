package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * An avalanche is a moving front of snow. It runs downhill, picks up snow as it goes,
 * knocks over anything in its path, and stops where the ground flattens out or where
 * it hits trees (log blocks). Where it stops, it dumps everything it carried.
 */
public final class AvalancheManager {
    private AvalancheManager() {}

    private static final class Avalanche {
        final ServerLevel level;
        int x, z, mass, steps;
        Direction dir;

        Avalanche(ServerLevel level, int x, int z, int mass, Direction dir) {
            this.level = level;
            this.x = x;
            this.z = z;
            this.mass = mass;
            this.dir = dir;
        }
    }

    private static final List<Avalanche> ACTIVE = new ArrayList<>();
    private static final int MAX_STEPS = 80;

    public static void clear() { ACTIVE.clear(); }

    public static int activeCount() { return ACTIVE.size(); }

    public static void start(ServerLevel level, int x, int z, int mass, Direction dir) {
        if (!SeasonsConfig.get().avalanches || ACTIVE.size() >= SeasonsConfig.get().maxActiveAvalanches) return;
        ACTIVE.add(new Avalanche(level, x, z, mass, dir));
        level.playSound(null, new BlockPos(x, SnowColumn.of(level, x, z).baseY(), z),
                SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 6f, 0.3f);
    }

    public static void tick(long gameTime) {
        if (gameTime % 2 != 0) return;
        Iterator<Avalanche> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Avalanche a = it.next();
            if (!step(a)) {
                deposit(a);
                it.remove();
            }
        }
    }

    /** Returns false when the avalanche comes to rest. */
    private static boolean step(Avalanche a) {
        ServerLevel level = a.level;
        if (++a.steps > MAX_STEPS || !level.hasChunk(a.x >> 4, a.z >> 4)) return false;
        SnowColumn cur = SnowColumn.of(level, a.x, a.z);

        Direction[] options = {a.dir, a.dir.getClockWise(), a.dir.getCounterClockWise()};
        Direction bestDir = null;
        SnowColumn best = null;
        for (Direction d : options) {
            int nx = a.x + d.getStepX(), nz = a.z + d.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            SnowColumn n = SnowColumn.of(level, nx, nz);
            if (n.surface() < cur.surface() - 1 && (best == null || n.surface() < best.surface())) {
                best = n;
                bestDir = d;
            }
        }
        if (best == null) return false; // flat ground: comes to rest

        // Trees stop avalanches.
        if (hasLogs(level, best) || hasLogs(level, cur)) return false;

        a.x = best.x();
        a.z = best.z();
        a.dir = bestDir;
        a.mass += best.removeLayers(level, 2); // entrains snow as it goes
        if (a.steps % 3 == 0 && a.mass > 2) { // leaves a trail behind
            a.mass -= SnowColumn.addLayers(level, cur.x(), cur.z(), 1);
        }
        impact(level, a, SnowColumn.of(level, a.x, a.z));
        return true;
    }

    private static boolean hasLogs(ServerLevel level, SnowColumn c) {
        for (int y = 0; y < 3; y++) {
            if (level.getBlockState(new BlockPos(c.x(), c.baseY() + y, c.z())).is(BlockTags.LOGS)) return true;
        }
        return false;
    }

    private static void impact(ServerLevel level, Avalanche a, SnowColumn c) {
        int base = c.baseY();
        double cx = c.x() + 0.5, cz = c.z() + 0.5;
        DestructionMode mode = SeasonsConfig.get().snowDestruction;

        for (int y = 0; y < 3; y++) {
            BlockPos p = new BlockPos(c.x(), base + y, c.z());
            BlockState s = level.getBlockState(p);
            if (s.isAir() || SnowColumn.isSnow(s) || !s.getFluidState().isEmpty()) continue;
            if (level.getBlockEntity(p) != null || s.getDestroySpeed(level, p) < 0) continue;
            boolean smash = s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES)
                    || (mode != DestructionMode.OFF && s.is(SeasonTags.SNOW_FRAGILE))
                    || (mode == DestructionMode.FULL_COLLAPSE && s.is(SeasonTags.SNOW_WEAK));
            if (smash) level.destroyBlock(p, true);
        }

        float dmg = Math.min(12f, 2f + a.mass / 6f);
        double push = Math.min(1.6, 0.3 + a.mass * 0.04);
        AABB box = new AABB(c.x() - 1, base - 1, c.z() - 1, c.x() + 2, base + 3, c.z() + 2);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            e.hurt(level.damageSources().fallingBlock(null), dmg);
            e.push(a.dir.getStepX() * push, 0.35, a.dir.getStepZ() * push);
            e.hurtMarked = true;
        }

        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState()),
                cx, base + 0.8, cz, 25 + Math.min(60, a.mass), 1.2, 0.8, 1.2, 0.2);
        level.sendParticles(ParticleTypes.SNOWFLAKE, cx, base + 1.5, cz, 15, 1.5, 1.0, 1.5, 0.05);
        if (a.steps % 4 == 0) {
            level.playSound(null, new BlockPos(c.x(), base, c.z()), SoundEvents.POWDER_SNOW_BREAK, SoundSource.BLOCKS, 3f, 0.4f);
        }
    }

    /** Dump the carried snow in a mound around where it stopped. */
    private static void deposit(Avalanche a) {
        ServerLevel level = a.level;
        int mass = a.mass;
        int r = mass > 24 ? 2 : 1;
        for (int pass = 0; pass < 6 && mass > 0; pass++) {
            for (int dx = -r; dx <= r && mass > 0; dx++) {
                for (int dz = -r; dz <= r && mass > 0; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > r) continue;
                    int amt = (dx == 0 && dz == 0) ? 4 : 2;
                    int x = a.x + dx, z = a.z + dz;
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;
                    mass -= SnowColumn.addLayers(level, x, z, Math.min(mass, amt));
                }
            }
        }
        level.playSound(null, new BlockPos(a.x, SnowColumn.of(level, a.x, a.z).baseY(), a.z),
                SoundEvents.SNOW_PLACE, SoundSource.BLOCKS, 4f, 0.5f);
    }
}
