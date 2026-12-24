package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Snowmelt runoff. Every melted layer of snow becomes a little parcel of water that runs
 * downhill along the ground (under the snowpack, off roofs and down mountainsides). Where
 * enough water keeps passing the same spot, a stream appears: a temporary spring of water that
 * cascades down the slope. Water that reaches a hollow pools there, filling valleys from the
 * bottom up until they spill over and the water runs on; water that reaches a river or lake
 * raises it and floods its banks. When the melt stops the streams dry up, and the ponds and
 * floods slowly soak away and evaporate, fastest in summer sun.
 *
 * <p>Volume is counted in units: 8 units fill one block of water.</p>
 */
public final class Runoff {
    private Runoff() {}

    private record Parcel(int x, int z, float volume) {}

    private static final int UNITS_PER_BLOCK = 8;
    private static final int MAX_STEPS = 160;
    private static final int MAX_FLAT_STEPS = 48;
    private static final int QUEUE_LIMIT = 8192;
    /** Flow (units, decaying) through a spot before a stream appears there. */
    private static final float STREAM_FLOW = 6f;
    private static final int POND_FILL_LIMIT = 4096;

    private static final ArrayDeque<Parcel> QUEUE = new ArrayDeque<>();
    /** Recent flow through each column (decays), used to decide where streams run. */
    private static final Long2FloatOpenHashMap FLOW = new Long2FloatOpenHashMap();
    /** Water waiting to pool, per 8x8 area. */
    private static final Long2FloatOpenHashMap POOL = new Long2FloatOpenHashMap();
    private static final Long2IntOpenHashMap SURFACE = new Long2IntOpenHashMap();
    private static int lastQueued;

    public static void clear() {
        QUEUE.clear();
        FLOW.clear();
        POOL.clear();
        SURFACE.clear();
    }

    public static int queued() { return QUEUE.size(); }

    /** Snow melted at this column: send its meltwater downhill. */
    public static void add(ServerLevel level, int x, int z, int layers) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (layers <= 0) return;
        if (!cfg.meltRunoff || !cfg.waterEnabled()) {
            WeatherController.addMeltwater(level.getServer(), layers);
            return;
        }
        float vol = layers * cfg.meltwaterPerLayer;
        if (QUEUE.size() >= QUEUE_LIMIT) {
            WeatherController.addMeltwater(level.getServer(), layers); // soaks in instead
            return;
        }
        QUEUE.add(new Parcel(x, z, vol));
    }

    /** Once per server tick. */
    public static void tick(ServerLevel level) {
        SURFACE.clear();
        SeasonsConfig cfg = SeasonsConfig.get();
        int budget = cfg.runoffParcelsPerTick;
        while (budget-- > 0 && !QUEUE.isEmpty()) trace(level, QUEUE.poll());
        lastQueued = QUEUE.size();
        if (level.getGameTime() % 100 == 0) decayStreams(level);
    }

    // ------------------------------------------------------------------ flow

    private static void trace(ServerLevel level, Parcel p) {
        RandomSource r = level.random;
        int x = p.x(), z = p.z();
        int px = Integer.MIN_VALUE, pz = Integer.MIN_VALUE;
        int flat = 0;
        for (int step = 0; step < MAX_STEPS; step++) {
            int h = surface(level, x, z);
            if (h == Integer.MIN_VALUE) return; // ran into unloaded chunks
            if (endsInSea(level, x, h, z)) return;

            int bestX = 0, bestZ = 0, bestH = h;
            boolean found = false;
            int start = r.nextInt(4);
            for (int i = 0; i < 4; i++) {
                Direction d = Direction.from2DDataValue((start + i) & 3);
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                int nh = surface(level, nx, nz);
                if (nh != Integer.MIN_VALUE && nh < bestH) {
                    bestH = nh;
                    bestX = nx;
                    bestZ = nz;
                    found = true;
                }
            }
            if (found) {
                flow(level, x, h, z, p.volume());
                px = x;
                pz = z;
                x = bestX;
                z = bestZ;
                flat = 0;
                continue;
            }
            // Flat ground or a water surface: spread out and look for a way further down.
            if (flat < MAX_FLAT_STEPS) {
                int count = 0, cx = 0, cz = 0;
                for (int i = 0; i < 4; i++) {
                    Direction d = Direction.from2DDataValue((start + i) & 3);
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    if (nx == px && nz == pz) continue;
                    if (surface(level, nx, nz) == h && r.nextInt(++count) == 0) {
                        cx = nx;
                        cz = nz;
                    }
                }
                if (count > 0) {
                    px = x;
                    pz = z;
                    x = cx;
                    z = cz;
                    flat++;
                    continue;
                }
            }
            pool(level, x, h, z, p.volume());
            return;
        }
        pool(level, x, surface(level, x, z), z, p.volume());
    }

    /** First free block above the ground, water or snowpack. Snow layers, plants and flowing water don't stop it. */
    static int surface(ServerLevel level, int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) return Integer.MIN_VALUE;
        long key = BlockPos.asLong(x, 0, z);
        int cached = SURFACE.getOrDefault(key, Integer.MIN_VALUE);
        if (cached != Integer.MIN_VALUE) return cached;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (y > minY && free(level.getBlockState(m))) m.setY(--y);
        SURFACE.put(key, y + 1);
        return y + 1;
    }

    private static boolean free(BlockState s) {
        if (s.isAir() || s.is(Blocks.SNOW)) return true;
        if (!s.getFluidState().isEmpty()) return s.getFluidState().is(FluidTags.WATER) && !s.getFluidState().isSource()
                && !s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED);
        return s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES);
    }

    private static boolean endsInSea(ServerLevel level, int x, int h, int z) {
        BlockPos below = new BlockPos(x, h - 1, z);
        BlockState s = level.getBlockState(below);
        if (!s.getFluidState().is(FluidTags.WATER) && !s.is(Blocks.ICE) && !s.is(BlockTags.ICE)) return false;
        var biome = level.getBiome(below);
        return biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN) || biome.is(BiomeTags.IS_BEACH);
    }

    /** Water running past: enough of it, often enough, makes a stream on natural slopes. */
    private static void flow(ServerLevel level, int x, int h, int z, float vol) {
        long key = BlockPos.asLong(x, 0, z);
        // Capped, so a stream dries up within a minute or so of the melt stopping.
        float f = Math.min(STREAM_FLOW * 4, FLOW.get(key) + vol);
        FLOW.put(key, f);
        if (f < STREAM_FLOW) return;
        SeasonState st = SeasonState.get(level.getServer());
        if (st.runoffCount() >= SeasonsConfig.get().maxRunoffBlocks) return;
        BlockPos pos = new BlockPos(x, h, z);
        if (st.streams.contains(pos.asLong())) return;
        if (!placeable(level.getBlockState(pos)) || !natural(level.getBlockState(pos.below()))) return;
        // Space springs out (every other block at most) and keep them off existing water,
        // so a stream reads as one cascade and never merges into a lake.
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = pos.relative(d);
            for (int dy = -1; dy <= 1; dy++) {
                BlockPos q = n.above(dy);
                if (st.streams.contains(q.asLong())) return;
                if (level.getFluidState(q).isSource()) return;
            }
        }
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        st.streams.add(pos.asLong());
        st.setDirty();
        SURFACE.remove(key);
    }

    /** Streams with no water coming down any more dry up. */
    private static void decayStreams(ServerLevel level) {
        var it = FLOW.long2FloatEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            float v = e.getFloatValue() * 0.75f;
            if (v < 0.05f) it.remove();
            else e.setValue(v);
        }
        SeasonState st = SeasonState.get(level.getServer());
        boolean changed = false;
        // Forget pooled water that is gone (scooped up with a bucket, built over, drained).
        LongIterator pi = st.runoff.iterator();
        while (pi.hasNext()) {
            BlockPos pos = BlockPos.of(pi.nextLong());
            if (level.isLoaded(pos) && !level.getBlockState(pos).is(Blocks.WATER)) {
                pi.remove();
                changed = true;
            }
        }
        if (st.streams.isEmpty()) {
            if (changed) st.setDirty();
            return;
        }
        LongIterator si = st.streams.iterator();
        while (si.hasNext()) {
            long l = si.nextLong();
            BlockPos pos = BlockPos.of(l);
            if (!level.isLoaded(pos)) continue;
            BlockState s = level.getBlockState(pos);
            boolean stillOurs = s.is(Blocks.WATER) && s.getFluidState().isSource();
            if (!stillOurs) {
                si.remove();
                changed = true;
                continue;
            }
            if (FLOW.get(BlockPos.asLong(pos.getX(), 0, pos.getZ())) < STREAM_FLOW * 0.4f) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                si.remove();
                changed = true;
            }
        }
        if (changed) st.setDirty();
    }

    // ------------------------------------------------------------------ pooling

    /** The water has nowhere lower to go: it pools here, a block of water per 8 units. */
    private static void pool(ServerLevel level, int x, int h, int z, float vol) {
        if (h == Integer.MIN_VALUE) return;
        long key = BlockPos.asLong(x >> 3, 0, z >> 3);
        float acc = POOL.addTo(key, vol) + vol;
        while (acc >= UNITS_PER_BLOCK) {
            if (!placePool(level, x, h, z)) {
                // Soaks into the ground / joins the river system.
                WeatherController.addMeltwater(level.getServer(), (int) (acc / SeasonsConfig.get().meltwaterPerLayer));
                acc = 0;
                break;
            }
            acc -= UNITS_PER_BLOCK;
            h = surface(level, x, z);
        }
        if (acc <= 0) POOL.remove(key);
        else POOL.put(key, acc);
    }

    private static boolean placePool(ServerLevel level, int x, int h, int z) {
        SeasonsConfig cfg = SeasonsConfig.get();
        SeasonState st = SeasonState.get(level.getServer());
        if (st.runoffCount() >= cfg.maxRunoffBlocks) return false;
        BlockPos pos = new BlockPos(x, h, z);
        if (!placeable(level.getBlockState(pos))) return false;
        if (level.getBiome(pos).is(BiomeTags.IS_OCEAN) || level.getBiome(pos).is(BiomeTags.IS_DEEP_OCEAN)) return false;
        BlockPos b = pos.below();
        int ours = 0;
        while (st.runoff.contains(b.asLong()) || st.streams.contains(b.asLong())) {
            ours++;
            b = b.below();
        }
        BlockState bed = level.getBlockState(b);
        if (bed.getFluidState().is(FluidTags.WATER)) {
            if (ours >= cfg.maxRiverRise) return false; // a river or lake: it may rise and flood its banks, but only so far
        } else if (!natural(bed) && ours == 0) {
            return false; // roofs, paths and floors drain away (gutters); only real ground holds a pond
        }
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        st.runoff.add(pos.asLong());
        st.setDirty();
        SURFACE.remove(BlockPos.asLong(x, 0, z));
        return true;
    }

    private static boolean placeable(BlockState s) {
        if (s.isAir() || s.is(Blocks.SNOW)) return true;
        if (s.getFluidState().is(FluidTags.WATER) && !s.getFluidState().isSource() && s.is(Blocks.WATER)) return true;
        return s.getFluidState().isEmpty() && (s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES)) && !s.is(BlockTags.FIRE);
    }

    /** Natural ground: dirt, stone, sand, gravel, clay, terracotta, snowpack, farmland. */
    static boolean natural(BlockState s) {
        return s.is(SeasonTags.AVALANCHE_TERRAIN) || s.is(BlockTags.SAND) || s.is(Blocks.CLAY)
                || s.is(Blocks.FARMLAND) || s.is(Blocks.MUD);
    }

    // ------------------------------------------------------------------ drying

    /**
     * A surface block of pooled meltwater, picked by the column simulation: the pond soaks
     * away and evaporates a layer at a time. Returns true if it handled the column.
     */
    public static boolean dry(ServerLevel level, BlockPos top, RandomSource r) {
        // Look under any thin flowing water spilling over the pond from higher up.
        while (level.getBlockState(top).is(Blocks.WATER) && !level.getFluidState(top).isSource()
                && level.getBlockState(top.below()).is(Blocks.WATER)) top = top.below();
        SeasonState st = SeasonState.get(level.getServer());
        if (!st.runoff.contains(top.asLong())) return false;
        if (level.isRaining()) return true;
        float rate = switch (SeasonClock.season()) {
            case SPRING -> 0.03f;
            case SUMMER -> 0.09f;
            case AUTUMN -> 0.02f;
            case WINTER -> 0f;
        };
        if (SunUtil.isSunlit(level, top.above())) rate *= 1.5f;
        BlockState bed = level.getBlockState(top.below());
        if (bed.is(BlockTags.DIRT) || bed.is(BlockTags.SAND) || bed.is(Blocks.GRAVEL)) rate *= 1.4f; // soaks in
        if (r.nextFloat() >= rate * SeasonsConfig.get().runoffDryRate) return true;

        // The whole top layer of this pond goes at once, so the water level drops evenly.
        List<BlockPos> layer = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        q.add(top);
        seen.add(top.asLong());
        while (!q.isEmpty() && layer.size() < POND_FILL_LIMIT) {
            BlockPos p = q.poll();
            layer.add(p);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                if (seen.add(n.asLong()) && st.runoff.contains(n.asLong()) && level.isLoaded(n)
                        && !st.runoff.contains(n.above().asLong())) q.add(n);
            }
        }
        // Big ponds get picked more often by the random column sim; even that out.
        if (layer.size() > 64 && r.nextFloat() > 64f / layer.size()) return true;
        for (BlockPos p : layer) {
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.WATER)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            st.runoff.remove(p.asLong());
        }
        st.setDirty();
        return true;
    }

    /** Meltwater pond or stream cell next to this spot (keeps vanilla from turning our flows into permanent springs). */
    public static boolean nearTracked(ServerLevel level, BlockPos pos) {
        SeasonState st = SeasonState.get(level.getServer());
        if (st.runoff.isEmpty() && st.streams.isEmpty()) return false;
        for (Direction d : Direction.values()) {
            long l = pos.relative(d).asLong();
            if (st.runoff.contains(l) || st.streams.contains(l)) return true;
        }
        return false;
    }

    public static String stats(ServerLevel level) {
        SeasonState st = SeasonState.get(level.getServer());
        return String.format("Runoff: %d pooled blocks, %d stream springs, %d parcels queued",
                st.runoff.size(), st.streams.size(), lastQueued);
    }
}
