package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.PriorityQueue;

/**
 * Makes the snowpack react to the world changing under it. When snow is dug out, blown up or
 * loses its support, the taller snow around the gap slumps into it over a few ticks. Impacts
 * (snowballs, landing from a height, explosions) shake the snowpack, and a deep slab on a slope
 * that gets shaken can break loose as an avalanche.
 */
public final class SnowReactor {
    private SnowReactor() {}

    private record Disturbance(ServerLevel level, int x, int y, int z, float force, int round, long due) {}

    private static final PriorityQueue<Disturbance> QUEUE = new PriorityQueue<>((a, b) -> Long.compare(a.due, b.due));
    private static final LongOpenHashSet QUEUED = new LongOpenHashSet();
    private static final int MAX_QUEUE = 4096;
    private static final int PER_TICK = 48;
    private static final int MAX_ROUNDS = 18;
    private static final int SETTLE_DELAY = 3;

    /** True while our own systems move snow, so they don't trigger themselves. */
    private static boolean internal;

    public static void runInternal(Runnable r) {
        boolean was = internal;
        internal = true;
        try { r.run(); } finally { internal = was; }
    }

    public static void clear() {
        QUEUE.clear();
        QUEUED.clear();
    }

    /** Called for every block change on the server. Must stay cheap. */
    public static void onBlockChanged(ServerLevel level, BlockPos pos, BlockState old, BlockState now) {
        if (internal) return;
        int before = SnowColumn.layersOf(old);
        boolean snowLost = before > 0 && SnowColumn.layersOf(now) < before;
        boolean opened = before == 0 && !old.isAir() && (now.isAir() || now.canBeReplaced()) && old.getFluidState().isEmpty();
        if (!snowLost && !opened) return;
        if (level.dimension() != Level.OVERWORLD) return;
        if (opened && !snowNearby(level, pos)) return;
        enqueue(level, pos.getX(), pos.getY(), pos.getZ(), snowLost ? 0.15f : 0.1f, 0, level.getGameTime());
    }

    private static boolean snowNearby(ServerLevel level, BlockPos pos) {
        if (SnowColumn.isSnow(level.getBlockState(pos.above()))) return true;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = pos.relative(d);
            if (SnowColumn.isSnow(level.getBlockState(q)) || SnowColumn.isSnow(level.getBlockState(q.above()))) return true;
        }
        return false;
    }

    /** An impact at pos: a snowball, a heavy landing. */
    public static void disturb(ServerLevel level, BlockPos pos, float force) {
        if (level.dimension() != Level.OVERWORLD) return;
        enqueue(level, pos.getX(), pos.getY(), pos.getZ(), force, 0, level.getGameTime());
    }

    /** An explosion shakes snow well beyond what it destroys. */
    public static void shockwave(ServerLevel level, double cx, double cy, double cz, float radius) {
        if (level.dimension() != Level.OVERWORLD) return;
        int r = (int) Math.min(24, radius * 3);
        RandomSource rand = level.random;
        int samples = Math.min(64, r * r / 2);
        for (int i = 0; i < samples; i++) {
            int x = (int) Math.floor(cx) + rand.nextInt(r * 2 + 1) - r;
            int z = (int) Math.floor(cz) + rand.nextInt(r * 2 + 1) - r;
            double dist = Math.sqrt((x - cx) * (x - cx) + (z - cz) * (z - cz));
            if (dist > r) continue;
            float force = (float) (0.9 * (1 - dist / r)) + 0.1f;
            enqueue(level, x, (int) Math.floor(cy), z, force, 0, level.getGameTime() + (long) (dist / 3)); // the wave travels outward
        }
    }

    private static void enqueue(ServerLevel level, int x, int y, int z, float force, int round, long due) {
        if (QUEUE.size() >= MAX_QUEUE) return;
        if (!QUEUED.add(ChunkPos.asLong(x, z))) return; // x/z packed: one entry per column
        QUEUE.add(new Disturbance(level, x, y, z, force, round, due));
    }

    public static void tick(long gameTime) {
        int n = 0;
        while (n < PER_TICK && !QUEUE.isEmpty() && QUEUE.peek().due <= gameTime) {
            Disturbance d = QUEUE.poll();
            QUEUED.remove(ChunkPos.asLong(d.x, d.z));
            if (!d.level.hasChunk(d.x >> 4, d.z >> 4)) continue;
            n++;
            runInternal(() -> settle(d, gameTime));
        }
    }

    /** The columns around a disturbance slump toward it, or break loose. */
    private static void settle(Disturbance d, long gameTime) {
        ServerLevel level = d.level;
        RandomSource r = level.random;
        int moved = 0;

        // Snow with nothing under it falls first (dug-out tunnels, undercut drifts and ledges).
        if (SeasonsConfig.get().snowBlockGravity) {
            boolean fell = dropUnsupported(level, d.x, d.y, d.z);
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                fell |= dropUnsupported(level, d.x + dir.getStepX(), d.y, d.z + dir.getStepZ());
            }
            if (fell && d.round < MAX_ROUNDS) {
                // Once it has landed, let the pile slump.
                enqueue(level, d.x, d.y, d.z, d.force * 0.6f, d.round + 1, gameTime + 20);
                return;
            }
        }

        SnowColumn center = SnowColumn.of(level, d.x, d.z);
        if (center.depth() > 0) {
            if (tryRelease(level, center, d.force, r)) return;
            moved += SnowSystem.trySlide(level, center, r, 0);
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = d.x + dir.getStepX(), nz = d.z + dir.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            SnowColumn n = SnowColumn.of(level, nx, nz);
            if (n.depth() == 0) continue;
            if (tryRelease(level, n, d.force * 0.7f, r)) return;
            int m = SnowSystem.trySlide(level, n, r, 0);
            if (m > 0) {
                moved += m;
                // The neighbour lost snow, so the snow beyond it is now unsupported too.
                if (d.round < MAX_ROUNDS) enqueue(level, nx, d.y, nz, d.force * 0.6f, d.round + 1, gameTime + SETTLE_DELAY);
            }
        }
        if (moved > 0 && d.round < MAX_ROUNDS) {
            enqueue(level, d.x, d.y, d.z, d.force * 0.6f, d.round + 1, gameTime + SETTLE_DELAY);
            if (moved >= 4) {
                level.playSound(null, new BlockPos(d.x, center.surfaceBlockY(), d.z), SoundEvents.SNOW_FALL,
                        SoundSource.BLOCKS, 0.8f, 0.6f + r.nextFloat() * 0.3f);
            }
        }
    }

    /**
     * Snow blocks and layers with air (or a plant) under them fall like sand, taking the snow
     * stacked on them along. Scans the column around the disturbance height.
     */
    private static boolean dropUnsupported(ServerLevel level, int x, int y0, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) return false;
        boolean any = false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int top = Math.min(level.getMaxBuildHeight() - 1, y0 + 24);
        for (int y = Math.max(level.getMinBuildHeight() + 1, y0 - 2); y <= top; y++) {
            m.set(x, y, z);
            if (!SnowColumn.isSnow(level.getBlockState(m))) continue;
            BlockState below = level.getBlockState(m.below());
            boolean unsupported = below.isAir()
                    || (below.canBeReplaced() && below.getFluidState().isEmpty() && !SnowColumn.isSnow(below));
            if (!unsupported) continue;
            int yy = y;
            while (yy <= top && SnowColumn.isSnow(level.getBlockState(m.set(x, yy, z)))) {
                FallingBlockEntity fb = FallingBlockEntity.fall(level, m.immutable(), level.getBlockState(m));
                fb.setHurtsEntities(1f, 10);
                yy++;
            }
            any = true;
            y = yy;
        }
        if (any) {
            level.playSound(null, new BlockPos(x, y0, z), SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 1f, 0.7f);
        }
        return any;
    }

    /**
     * A deep slab on a natural slope can break loose when shaken. More snow, a steeper
     * slope and a harder hit all make it more likely.
     */
    private static boolean tryRelease(ServerLevel level, SnowColumn c, float force, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.avalanches || c.depth() < cfg.avalancheTriggerLayers) return false;
        if (!level.getBlockState(c.support()).is(SeasonTags.AVALANCHE_TERRAIN)) return false;

        Direction downhill = null;
        SnowColumn low = null;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = c.x() + dir.getStepX(), nz = c.z() + dir.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            SnowColumn n = SnowColumn.of(level, nx, nz);
            if (low == null || n.surface() < low.surface()) {
                low = n;
                downhill = dir;
            }
        }
        if (low == null) return false;
        int slope = c.baseY() - low.baseY();
        if (slope < 1) return false; // flat ground doesn't avalanche

        float depthFactor = Math.min(2f, c.depth() / (float) (cfg.avalancheTriggerLayers * 2));
        float slopeFactor = Math.min(2f, slope / 2f);
        float chance = Math.min(0.9f, force * depthFactor * slopeFactor);
        if (r.nextFloat() >= chance) return false;

        int mass = c.removeLayers(level, Math.min(48, c.depth() - 1));
        if (mass <= 0) return false;
        if (!AvalancheManager.start(level, low.x(), low.z(), mass, downhill)) {
            SnowColumn.addLayers(level, c.x(), c.z(), mass); // too many running: put it back
            return false;
        }
        return true;
    }
}
