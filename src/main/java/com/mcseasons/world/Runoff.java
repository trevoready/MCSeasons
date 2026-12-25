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
import com.mcseasons.block.LeafColor;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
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
 * <p>Running water scours what lies in its path: snow washes away (and melts into the flow)
 * and leaf piles are carried along and stranded where the water slows or reaches a shore.
 * Water raised over a river or lake drains away downstream toward the sea, faster the
 * higher it stands.</p>
 *
 * <p>Volume is counted in units: 8 units fill one block of water.</p>
 */
public final class Runoff {
    private Runoff() {}

    private static final class Parcel {
        final int x, z;
        float volume;
        /** Leaf layers it is carrying, and their colour. */
        int leaves;
        LeafColor color = LeafColor.BROWN;

        Parcel(int x, int z, float volume) {
            this.x = x;
            this.z = z;
            this.volume = volume;
        }
    }

    private static final int UNITS_PER_BLOCK = 8;
    private static final int MAX_STEPS = 160;
    private static final int MAX_FLAT_STEPS = 48;
    private static final int QUEUE_LIMIT = 8192;
    /**
     * Flow (units, decaying) through a spot before a stream appears there. Tuned for the real
     * 10:1 snow-to-water ratio: a few hundred melting columns draining through one gully.
     */
    private static final float STREAM_FLOW = 1.2f;
    /** Smallest parcel of meltwater sent downhill (units). */
    private static final float MIN_PARCEL = 0.5f;
    /** Meltwater collecting per 2x2 patch until there's a parcel's worth. */
    private static final Long2FloatOpenHashMap MELT = new Long2FloatOpenHashMap();
    private static final int POND_FILL_LIMIT = 4096;

    private static final ArrayDeque<Parcel> QUEUE = new ArrayDeque<>();
    /** Recent flow through each column (decays), used to decide where streams run. */
    private static final Long2FloatOpenHashMap FLOW = new Long2FloatOpenHashMap();
    /** Water waiting to pool, per 8x8 area. */
    private static final Long2FloatOpenHashMap POOL = new Long2FloatOpenHashMap();
    private static final Long2IntOpenHashMap SURFACE = new Long2IntOpenHashMap();
    /** Where each raised river or lake drains to, per 8x8 area and height (cached for a while). */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Outlet> OUTLETS = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final int OUTLET_SEARCH = 4096;
    private static final int OUTLET_CACHE_TICKS = 2400;
    private static long drainedToSea, drainedDownstream;

    /** x/z of the land it spills onto (sea = the water just leaves the map), or none. */
    private record Outlet(int x, int z, boolean sea, boolean none, long time) {}
    private static int lastQueued;

    public static void clear() {
        QUEUE.clear();
        MELT.clear();
        FLOW.clear();
        POOL.clear();
        SURFACE.clear();
        OUTLETS.clear();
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
        // A melted layer is only a tenth of a unit of water: collect it per 2x2 patch and send
        // it downhill once there's a parcel's worth, rather than tracing thousands of sips.
        pool(level, x, z, layers * cfg.meltwaterPerLayer);
    }

    /** Rain that ran off the land here (finite water mode): it heads downhill like meltwater. */
    public static void addRain(ServerLevel level, int x, int z, float units) {
        pool(level, x, z, units);
    }

    /** Most water one patch holds back while the queue is full; past it, the rest soaks in. */
    private static final float POOL_MAX = 8f;

    /**
     * Collects water per 2x2 patch and sends it downhill once there's a parcel's worth. When the
     * queue is full it keeps collecting and goes later as one bigger parcel, so a big thaw costs
     * fewer traces instead of losing water.
     */
    private static void pool(ServerLevel level, int x, int z, float units) {
        long key = BlockPos.asLong(x >> 1, 0, z >> 1);
        float vol = MELT.addTo(key, units) + units;
        if (vol < MIN_PARCEL) return;
        if (QUEUE.size() >= QUEUE_LIMIT) {
            if (vol <= POOL_MAX) return; // wait for room
            MELT.put(key, POOL_MAX);
            float over = vol - POOL_MAX;
            if (WaterSim.enabled()) Groundwater.recharge(level, x, z, over);
            else WeatherController.addMeltwater(level.getServer(), (int) (over / Math.max(0.01f, SeasonsConfig.get().meltwaterPerLayer)));
            return;
        }
        MELT.remove(key);
        QUEUE.add(new Parcel(x, z, vol));
    }

    /** Sends patches that held water back while the queue was full, now there's room. */
    private static void flushPools() {
        var it = MELT.long2FloatEntrySet().fastIterator();
        while (it.hasNext() && QUEUE.size() < QUEUE_LIMIT / 2) {
            var e = it.next();
            if (e.getFloatValue() < MIN_PARCEL) continue;
            long k = e.getLongKey();
            QUEUE.add(new Parcel(BlockPos.getX(k) * 2, BlockPos.getZ(k) * 2, e.getFloatValue()));
            it.remove();
        }
    }

    /** Once per server tick. */
    public static void tick(ServerLevel level) {
        SURFACE.clear();
        if (level.getGameTime() % 100 == 0 && !MELT.isEmpty()) flushPools();
        SeasonsConfig cfg = SeasonsConfig.get();
        int budget = cfg.runoffParcelsPerTick;
        while (budget-- > 0 && !QUEUE.isEmpty()) trace(level, QUEUE.poll());
        lastQueued = QUEUE.size();
        if (level.getGameTime() % 100 == 0) decayStreams(level);
    }

    // ------------------------------------------------------------------ flow

    private static void trace(ServerLevel level, Parcel p) {
        RandomSource r = level.random;
        int x = p.x, z = p.z;
        int px = Integer.MIN_VALUE, pz = Integer.MIN_VALUE;
        int flat = 0;
        for (int step = 0; step < MAX_STEPS; step++) {
            int h = surface(level, x, z);
            if (h == Integer.MIN_VALUE) return; // ran into unloaded chunks
            if (endsInSea(level, x, h, z)) {
                strand(level, px, pz, p); // flotsam washes up on the beach
                return;
            }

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
                flow(level, x, h, z, p.volume);
                scour(level, x, h, z, p, true);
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
                    scour(level, x, h, z, p, false);
                    px = x;
                    pz = z;
                    x = cx;
                    z = cz;
                    flat++;
                    continue;
                }
            }
            strand(level, px, pz, p); // leaves wash up at the edge of the pond
            pool(level, x, h, z, p.volume);
            return;
        }
        strand(level, x, z, p);
        pool(level, x, surface(level, x, z), z, p.volume);
    }

    /**
     * Running water strips what lies in its way: the more water has been coming through here
     * lately (and the steeper it runs), the more likely. Snow washes off and melts into the flow;
     * leaf piles are picked up and carried. Slack water drops its leaves again.
     */
    private static void scour(ServerLevel level, int x, int h, int z, Parcel p, boolean downhill) {
        if (!SeasonsConfig.get().floodScour) return;
        float power = FLOW.get(BlockPos.asLong(x, 0, z)) * (downhill ? 1f : 0.35f);
        RandomSource r = level.random;
        if (p.leaves > 0 && power < STREAM_FLOW * 0.25f && r.nextFloat() < 0.15f) {
            if (LeafSystem.scatterInto(level, new BlockPos(x, LeafSystem.groundY(level, x, z), z), p.color)) p.leaves--;
            return;
        }
        if (power < STREAM_FLOW / 3f || r.nextFloat() >= Math.min(0.6f, power / (STREAM_FLOW * 3))) return;
        // A leaf pile here (it may be what the surface rests on, or a thin one the water runs over).
        for (int y = h; y >= h - 1; y--) {
            BlockPos at = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(at);
            if (s.is(ModBlocks.LEAF_PILE)) {
                int take = Math.min(s.getValue(LeafPileBlock.LAYERS), 1 + r.nextInt(2));
                if (p.leaves + take > 24) return;
                p.leaves += take;
                p.color = s.getValue(LeafPileBlock.COLOR);
                int left = s.getValue(LeafPileBlock.LAYERS) - take;
                level.setBlock(at, left > 0 ? s.setValue(LeafPileBlock.LAYERS, left) : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                SURFACE.remove(BlockPos.asLong(x, 0, z));
                return;
            }
        }
        // Snow the water runs over or under: washes away as slush.
        SnowColumn c = SnowColumn.of(level, x, z);
        if (c.depth() > 0 && Math.abs(c.baseY() - h) <= 2 && !level.getBiome(c.support().above()).value().coldEnoughToSnow(c.support().above())) {
            int gone = c.removeLayers(level, 1 + r.nextInt(2));
            p.volume += gone * SeasonsConfig.get().meltwaterPerLayer;
            SURFACE.remove(BlockPos.asLong(x, 0, z));
        }
    }

    /** The water stops here: whatever leaves it carried are left on the nearest dry ground. */
    private static void strand(ServerLevel level, int x, int z, Parcel p) {
        if (p.leaves <= 0 || x == Integer.MIN_VALUE) return;
        RandomSource r = level.random;
        for (int tries = 0; p.leaves > 0 && tries < p.leaves * 3 + 4; tries++) {
            int sx = x + r.nextInt(3) - 1, sz = z + r.nextInt(3) - 1;
            if (!level.hasChunk(sx >> 4, sz >> 4)) continue;
            if (LeafSystem.scatterInto(level, new BlockPos(sx, LeafSystem.groundY(level, sx, sz), sz), p.color)) p.leaves--;
        }
        p.leaves = 0; // the rest sinks and rots
    }

    /** Flood water rising over a leaf pile lifts it off and strands it on a dry neighbour. */
    public static void washLeaves(ServerLevel level, BlockPos pos, RandomSource r) {
        BlockState s = level.getBlockState(pos);
        if (!s.is(ModBlocks.LEAF_PILE)) return;
        LeafColor color = s.getValue(LeafPileBlock.COLOR);
        int layers = s.getValue(LeafPileBlock.LAYERS);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        int start = r.nextInt(4);
        for (int i = 0; i < 8 && layers > 0; i++) {
            Direction d = Direction.from2DDataValue((start + i) & 3);
            BlockPos n = pos.relative(d, 1 + i / 4);
            if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) continue;
            if (LeafSystem.scatterInto(level, new BlockPos(n.getX(), LeafSystem.groundY(level, n.getX(), n.getZ()), n.getZ()), color)) {
                layers--;
                i--; // try the same side again
            }
        }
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
        washLeaves(level, pos, level.random);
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
        if (WaterSim.enabled()) { // finite water: it joins the pond, lake or river here and moves on from there
            WaterSim.addWater(level, x, h, z, vol);
            return;
        }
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
        washLeaves(level, pos, level.random);
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        st.runoff.add(pos.asLong());
        st.setDirty();
        SURFACE.remove(BlockPos.asLong(x, 0, z));
        return true;
    }

    private static boolean placeable(BlockState s) {
        if (s.isAir() || s.is(Blocks.SNOW) || s.is(ModBlocks.LEAF_PILE) && SeasonsConfig.get().floodScour) return true;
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
        if (drain(level, top, st, r)) return true;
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

        List<BlockPos> layer = topLayer(level, top, st, r);
        if (layer != null) removeLayer(level, layer, st);
        return true;
    }

    /** The whole top layer of a pond goes at once, so the water level drops evenly. Null = skip this time. */
    private static List<BlockPos> topLayer(ServerLevel level, BlockPos top, SeasonState st, RandomSource r) {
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
        if (layer.size() > 64 && r.nextFloat() > 64f / layer.size()) return null;
        return layer;
    }

    private static void removeLayer(ServerLevel level, List<BlockPos> layer, SeasonState st) {
        for (BlockPos p : layer) {
            if (level.getBlockState(p).is(Blocks.WATER)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            st.runoff.remove(p.asLong());
        }
        st.setDirty();
    }

    /**
     * Meltwater piled up on a river or lake drains away downstream: toward the sea if the water
     * connects to it, otherwise over the lowest point of the bank, where it runs on downhill as
     * a new flood wave. The higher the water stands over its normal level, the faster it goes.
     * Rain doesn't stop it. Returns true if a layer drained.
     */
    private static boolean drain(ServerLevel level, BlockPos top, SeasonState st, RandomSource r) {
        float rate = SeasonsConfig.get().riverDrainRate;
        if (rate <= 0) return false;
        int head = 0;
        BlockPos b = top;
        while (head < 16 && (st.runoff.contains(b.asLong()) || st.streams.contains(b.asLong()))) {
            head++;
            b = b.below();
        }
        if (!level.getFluidState(b).is(FluidTags.WATER)) return false; // a pond in a hollow: it only soaks away
        if (r.nextFloat() >= 0.05f * head * rate) return false;
        Outlet o = outlet(level, top, b.getY());
        if (o.none()) return false; // a closed lake: no way out but evaporation
        List<BlockPos> layer = topLayer(level, top, st, r);
        if (layer == null) return true;
        removeLayer(level, layer, st);
        if (o.sea()) {
            drainedToSea += layer.size();
            return true;
        }
        drainedDownstream += layer.size();
        float units = layer.size() * UNITS_PER_BLOCK * 0.75f; // some soaks into the banks on the way
        while (units > 0 && QUEUE.size() < QUEUE_LIMIT) {
            QUEUE.add(new Parcel(o.x(), o.z(), Math.min(UNITS_PER_BLOCK, units)));
            units -= UNITS_PER_BLOCK;
        }
        return true;
    }

    /** Searches the connected water surface for the sea or the lowest place where water can spill out over the bank. */
    private static Outlet outlet(ServerLevel level, BlockPos top, int waterY) {
        long now = level.getGameTime();
        long key = BlockPos.asLong(top.getX() >> 3, top.getY(), top.getZ() >> 3);
        Outlet cached = OUTLETS.get(key);
        if (cached != null && now - cached.time() < OUTLET_CACHE_TICKS) return cached;
        if (OUTLETS.size() > 4096) OUTLETS.clear();

        int topY = top.getY();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongOpenHashSet land = new LongOpenHashSet();
        ArrayDeque<long[]> q = new ArrayDeque<>();
        q.add(new long[]{top.getX(), top.getZ()});
        seen.add(BlockPos.asLong(top.getX(), 0, top.getZ()));
        int bestX = 0, bestZ = 0, bestH = Integer.MAX_VALUE;
        Outlet result = null;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        while (!q.isEmpty() && seen.size() < OUTLET_SEARCH) {
            long[] c = q.poll();
            int x = (int) c[0], z = (int) c[1];
            m.set(x, waterY, z);
            var biome = level.getBiome(m);
            if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN) || biome.is(BiomeTags.IS_BEACH)) {
                result = new Outlet(x, z, true, false, now);
                break;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                long nk = BlockPos.asLong(nx, 0, nz);
                if (seen.contains(nk) || land.contains(nk) || !level.hasChunk(nx >> 4, nz >> 4)) continue;
                m.set(nx, waterY, nz);
                if (level.getFluidState(m).is(FluidTags.WATER)) {
                    seen.add(nk);
                    q.add(new long[]{nx, nz});
                    continue;
                }
                land.add(nk);
                // A bank the raised water reaches, with lower ground beyond it.
                int sh = surface(level, nx, nz);
                if (sh == Integer.MIN_VALUE || sh > topY) continue;
                for (Direction e : Direction.Plane.HORIZONTAL) {
                    int fx = nx + e.getStepX(), fz = nz + e.getStepZ();
                    int fh = surface(level, fx, fz);
                    if (fh == Integer.MIN_VALUE || fh >= sh || fh >= bestH) continue;
                    m.set(fx, waterY, fz);
                    if (level.getFluidState(m).is(FluidTags.WATER)) continue; // that's just the river again
                    bestH = fh;
                    bestX = fx;
                    bestZ = fz;
                }
            }
        }
        if (result == null) {
            result = bestH == Integer.MAX_VALUE ? new Outlet(0, 0, false, true, now) : new Outlet(bestX, bestZ, false, false, now);
        }
        OUTLETS.put(key, result);
        return result;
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
        return String.format("Runoff: %d pooled blocks, %d stream springs, %d parcels queued; drained %d to the sea, %d downstream",
                st.runoff.size(), st.streams.size(), lastQueued, drainedToSea, drainedDownstream);
    }
}
