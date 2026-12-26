package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import com.microparts.MicroBlocks;
import com.microparts.MicroPart;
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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Surface runoff as a particle system. Rain that runs off the land, melting snow and water
 * spilling out of a lake become particles: little parcels of water that run downhill a block at
 * a time along the ground (under the snowpack, off roofs, down mountainsides). Particles that
 * reach the same spot merge, so water gathers in gullies the way it does on a real hillside.
 *
 * <p>Wherever enough water is passing, it shows as real flowing water (never source blocks):
 * a trickle where a little comes through, a fuller stream where a gully collects a slope's
 * worth, falling water where it drops off a ledge. Each of those blocks lasts only while water
 * keeps coming; a couple of seconds after the flow stops it is gone, so nothing is left behind
 * on the slopes. Vanilla is kept from spreading or drying our flowing blocks while we hold them.</p>
 *
 * <p>Particles lose water as they go: soil and sand soak it up (filling the water table) and in
 * dry weather it evaporates, fastest in summer sun. Water that reaches a hollow with no way
 * further down fills it as a pond; water that reaches a lake or river joins it (in finite-water
 * mode) and water that reaches the sea is gone. The ponds slowly soak away and evaporate.</p>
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

    private static final class Particle {
        int x, z;
        /** Where it was a step ago (it doesn't wander straight back on flat ground). */
        int px = Integer.MIN_VALUE, pz = Integer.MIN_VALUE;
        float volume;
        /** Only rain (no meltwater or lake water) in it: on the river-level modes, rivers already count rain. */
        boolean rain;
        /** Overflow leaving a full pond: on flat ground it heads for a way down, never back into water. */
        boolean leaving;
        /** Route across flat ground to the nearest way down (columns), and how far along it is. */
        long[] path;
        int pathAt;
        /** Leaf layers it is carrying, and their colour. */
        int leaves;
        LeafColor color = LeafColor.BROWN;
        int steps;
        long due;
        boolean dead;

        Particle(int x, int z, float volume, boolean rain) {
            this.x = x;
            this.z = z;
            this.volume = volume;
            this.rain = rain;
        }

        void absorb(Particle o) {
            volume += o.volume;
            rain &= o.rain;
            if (o.leaving && !leaving) {
                leaving = true;
                path = null; // its route may lead back into the pond
            }
            if (o.leaves > 0) {
                leaves = Math.min(24, leaves + o.leaves);
                color = o.color;
            }
            steps = Math.min(steps, o.steps);
        }
    }

    private static final int UNITS_PER_BLOCK = 8;
    /** A particle that hasn't found a pond, lake or the sea after this many blocks has soaked away. */
    private static final int MAX_STEPS = 400;
    /** Columns of flat ground searched for the nearest way down before water settles there as a pond. */
    private static final int FLAT_SEARCH = 512;
    /** Whether the ground beyond a pond's rim has a way down, per column: expiry tick << 1 | answer. */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap EXITS = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    private static final int EXIT_CACHE_TICKS = 400;
    /** Most particles alive at once. */
    private static final int MAX_PARTICLES = 8192;
    /** Ticks per block downhill (about 7 blocks a second), and on flat ground where water spreads slowly. */
    private static final int MOVE_TICKS = 3;
    private static final int FLAT_TICKS = 6;
    /** How long a flowing block stays after the last water passed through it. */
    private static final int TRAIL_TICKS = 40;
    /** Tallest waterfall drawn (the rest of the drop still happens, just not shown). */
    private static final int MAX_FALL_SHOWN = 24;
    /**
     * Flow (units, decaying) through a spot for it to count as a stream: shown even when only
     * thin parcels pass, and strong enough to scour. Tuned for the real 10:1 snow-to-water ratio.
     */
    private static final float STREAM_FLOW = 1.2f;
    /** A particle carrying at least this much shows wherever it is (a single rain parcel just does). */
    private static final float SHOW_VOLUME = 0.5f;
    /**
     * Below this much water a stream is a thin line (a strip of water narrower than a block,
     * wider the more there is); from here on it is real flowing water.
     */
    private static final float THIN_MAX = 4f;
    /** Thin water lines shown: per block, which ways the line runs and how wide it is (see {@link #line}). */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap LINES = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final int FLOOR = 1 << 8;
    private static final int WIDTH_SHIFT = 12;
    /** Smallest parcel of water sent downhill (units). */
    private static final float MIN_PARCEL = 0.5f;
    /** A particle this small has soaked away entirely. */
    private static final float MIN_ALIVE = 0.05f;
    /** Meltwater (and lake spill) collecting per 2x2 patch until there's a parcel's worth. */
    private static final Long2FloatOpenHashMap MELT = new Long2FloatOpenHashMap();
    /** Rain runoff collecting per 2x2 patch. */
    private static final Long2FloatOpenHashMap RAIN = new Long2FloatOpenHashMap();
    private static final int POND_FILL_LIMIT = 4096;

    /** Particles in the order they're due to move. */
    private static final ArrayDeque<Particle> QUEUE = new ArrayDeque<>();
    /** The particle in each x/z column (at most one: they merge). */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Particle> AT = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    /** Flowing water blocks we placed, and the tick each one dries up at. */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap SHOWN = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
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
    private static double runToSea, runToLakes, runToPonds, runSoaked, runEvaporated;

    /** x/z of the land it spills onto (sea = the water just leaves the map), or none. */
    private record Outlet(int x, int z, boolean sea, boolean none, long time) {}

    private static long col(int x, int z) { return BlockPos.asLong(x, 0, z); }

    public static void clear() {
        QUEUE.clear();
        AT.clear();
        SHOWN.clear();
        LINES.clear();
        MELT.clear();
        RAIN.clear();
        FLOW.clear();
        POOL.clear();
        SURFACE.clear();
        OUTLETS.clear();
        EXITS.clear();
    }

    public static int queued() { return AT.size(); }

    /** True while we hold this flowing water block: vanilla mustn't spread or dry it. */
    public static boolean holds(BlockPos pos) {
        return !SHOWN.isEmpty() && SHOWN.containsKey(pos.asLong());
    }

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
        collect(level, x, z, layers * cfg.meltwaterPerLayer, false);
    }

    /** Rain that ran off the land here: it heads downhill like meltwater. */
    public static void addRain(ServerLevel level, int x, int z, float units) {
        collect(level, x, z, units, true);
    }

    /**
     * Water spilling out of a lake or pond here (over its rim, or down onto lower ground): it runs
     * on downhill. Sent straight away however little it is, so it never wanders back into the pond.
     */
    static void spill(ServerLevel level, int x, int z, float units) {
        if (AT.size() < MAX_PARTICLES) spawn(level, x, z, units, false, true);
        else collect(level, x, z, units, false);
    }

    /**
     * Whether water reaching this column (just over a pond's rim) can get away downhill: a lower
     * neighbour, or one within reach across flat ground. If not, the ground here is just a wider
     * part of the same basin and the pond spreads over it instead. Cached for a while.
     */
    static boolean hasExit(ServerLevel level, int x, int z) {
        long now = level.getGameTime();
        long key = col(x, z);
        long cached = EXITS.getOrDefault(key, -1L);
        if (cached >= 0 && (cached >>> 1) > now) return (cached & 1) != 0;
        int h = surface(level, x, z);
        boolean exit = h != Integer.MIN_VALUE && (lowerNeighbour(level, x, z, h) || flatPath(level, x, z, h, false) != null);
        if (EXITS.size() > 50_000) EXITS.clear();
        EXITS.put(key, (now + EXIT_CACHE_TICKS) << 1 | (exit ? 1 : 0));
        return exit;
    }

    private static boolean lowerNeighbour(ServerLevel level, int x, int z, int h) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nh = surface(level, x + d.getStepX(), z + d.getStepZ());
            if (nh != Integer.MIN_VALUE && nh < h) return true;
        }
        return false;
    }

    /**
     * Searches flat ground (columns at surface height h) for the nearest place water can go on
     * from: a column with lower ground beside it, or (if allowed) open water. Returns the route
     * there, first step first, or null if there's none within reach: then this is a basin.
     */
    private static long[] flatPath(ServerLevel level, int x, int z, int h, boolean intoWater) {
        it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap from = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue q = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        long start = col(x, z);
        from.put(start, start);
        q.enqueue(start);
        while (!q.isEmpty() && from.size() < FLAT_SEARCH) {
            long c = q.dequeueLong();
            int cx = BlockPos.getX(c), cz = BlockPos.getZ(c);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = cx + d.getStepX(), nz = cz + d.getStepZ();
                long n = col(nx, nz);
                if (from.containsKey(n) || surface(level, nx, nz) != h) continue;
                boolean water = onWater(level, nx, h, nz);
                if (water && !intoWater) continue; // overflow doesn't run back into the pond it left
                from.put(n, c);
                if (water || lowerNeighbour(level, nx, nz, h)) return route(from, start, n);
                q.enqueue(n);
            }
        }
        return null;
    }

    private static long[] route(it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap from, long start, long end) {
        it.unimi.dsi.fastutil.longs.LongArrayList steps = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (long c = end; c != start; c = from.get(c)) steps.add(c);
        long[] path = new long[steps.size()];
        for (int i = 0; i < path.length; i++) path[i] = steps.getLong(path.length - 1 - i);
        return path;
    }

    /** Most water one patch holds back while there are too many particles; past it, the rest soaks in. */
    private static final float POOL_MAX = 8f;

    /**
     * Collects water per 2x2 patch and sends it downhill once there's a parcel's worth. When
     * there are too many particles it keeps collecting and goes later as one bigger parcel, so a
     * big thaw costs fewer particles instead of losing water.
     */
    private static void collect(ServerLevel level, int x, int z, float units, boolean rain) {
        Long2FloatOpenHashMap patches = rain ? RAIN : MELT;
        long key = BlockPos.asLong(x >> 1, 0, z >> 1);
        float vol = patches.addTo(key, units) + units;
        if (vol < MIN_PARCEL) return;
        if (AT.size() >= MAX_PARTICLES) {
            if (vol <= POOL_MAX) return; // wait for room
            patches.put(key, POOL_MAX);
            float over = vol - POOL_MAX;
            if (WaterSim.enabled()) Groundwater.recharge(level, x, z, over);
            else if (!rain) WeatherController.addMeltwater(level.getServer(), (int) (over / Math.max(0.01f, SeasonsConfig.get().meltwaterPerLayer)));
            return;
        }
        patches.remove(key);
        spawn(level, x, z, vol, rain, false);
    }

    /** A new particle here, or more water for the one already here. */
    private static void spawn(ServerLevel level, int x, int z, float units, boolean rain, boolean leaving) {
        Particle p = new Particle(x, z, units, rain);
        p.leaving = leaving;
        Particle there = AT.get(col(x, z));
        if (there != null) {
            there.absorb(p);
            return;
        }
        p.due = level.getGameTime();
        AT.put(col(x, z), p);
        QUEUE.add(p);
    }

    /** Sends patches that held water back while there were too many particles, now there's room. */
    private static void flushPools(ServerLevel level) {
        for (int i = 0; i < 2; i++) {
            boolean rain = i == 1;
            var it = (rain ? RAIN : MELT).long2FloatEntrySet().fastIterator();
            while (it.hasNext() && AT.size() < MAX_PARTICLES / 2) {
                var e = it.next();
                if (e.getFloatValue() < MIN_PARCEL) continue;
                long k = e.getLongKey();
                spawn(level, BlockPos.getX(k) * 2, BlockPos.getZ(k) * 2, e.getFloatValue(), rain, false);
                it.remove();
            }
        }
    }

    /** Once per server tick. */
    public static void tick(ServerLevel level) {
        SURFACE.clear();
        long now = level.getGameTime();
        if (now % 100 == 0 && (!MELT.isEmpty() || !RAIN.isEmpty())) flushPools(level);
        int budget = SeasonsConfig.get().runoffParcelsPerTick;
        // Particles re-join the back of the queue when they move, so it stays (nearly) in order of
        // when each is due; the guard stops a pass going round the whole queue twice.
        int guard = QUEUE.size();
        while (budget > 0 && guard-- > 0 && !QUEUE.isEmpty()) {
            Particle p = QUEUE.peekFirst();
            if (p.dead) {
                QUEUE.pollFirst();
                continue;
            }
            if (p.due > now) break;
            QUEUE.pollFirst();
            budget--;
            if (move(level, p, now)) QUEUE.addLast(p);
        }
        if (now % 4 == 0) expireTrails(level, now);
        if (now % 100 == 0) decayStreams(level);
    }

    // ------------------------------------------------------------------ flow

    /** One step of a particle. Returns false when it is gone (pooled, joined water, soaked away, merged). */
    private static boolean move(ServerLevel level, Particle p, long now) {
        int x = p.x, z = p.z;
        int h = surface(level, x, z);
        if (h == Integer.MIN_VALUE) return kill(p); // ran into unloaded chunks
        if (!lose(level, p, x, h, z)) return kill(p);
        if (endsInSea(level, x, h, z)) {
            strand(level, p.px, p.pz, p); // flotsam washes up on the beach
            runToSea += p.volume;
            return kill(p);
        }
        if (onWater(level, x, h, z)) { // a lake, river or pond: the water joins it
            strand(level, p.px, p.pz, p);
            joinWater(level, x, h, z, p);
            return kill(p);
        }
        if (++p.steps > MAX_STEPS) { // never found a hollow: it has soaked into the ground on the way
            strand(level, x, z, p);
            soak(level, x, z, p.volume);
            return kill(p);
        }

        RandomSource r = level.random;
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
            flow(x, z, p.volume);
            scour(level, x, h, z, p, true);
            p.path = null;
            p.leaving = false; // away from the pond it overflowed: from here on it's ordinary runoff
            p.due = now + MOVE_TICKS;
            return relocate(level, p, bestX, bestZ, h, bestH, now);
        }
        // Flat ground: head across it for the nearest way further down (or open water).
        if (p.path == null || p.pathAt >= p.path.length
                || surface(level, BlockPos.getX(p.path[p.pathAt]), BlockPos.getZ(p.path[p.pathAt])) != h) {
            p.path = flatPath(level, x, z, h, !p.leaving);
            p.pathAt = 0;
        }
        if (p.path != null && p.pathAt < p.path.length) {
            long next = p.path[p.pathAt++];
            flow(x, z, p.volume * 0.5f);
            scour(level, x, h, z, p, false);
            p.due = now + FLAT_TICKS;
            return relocate(level, p, BlockPos.getX(next), BlockPos.getZ(next), h, h, now);
        }
        // No way on within reach: a basin. The water settles here as a pond.
        strand(level, p.px, p.pz, p); // leaves wash up at the edge of the pond
        settle(level, x, h, z, p.volume, p.rain);
        runToPonds += p.volume;
        return kill(p);
    }

    /** Moves a particle to the next column (from surface height h to nh), showing the water on the way. */
    private static boolean relocate(ServerLevel level, Particle p, int nx, int nz, int h, int nh, long now) {
        long from = col(p.x, p.z);
        if (AT.get(from) == p) AT.remove(from);
        Direction d = Direction.fromDelta(nx - p.x, 0, nz - p.z);
        int out = 1 << d.get2DDataValue(), back = 1 << d.getOpposite().get2DDataValue();
        // The line runs on out of the block it leaves...
        show(level, p.x, h, p.z, p.volume, FLOOR | out, now);
        p.px = p.x;
        p.pz = p.z;
        p.x = nx;
        p.z = nz;
        // ...and off a ledge it falls down the face of the drop, on the side it came from.
        for (int y = h - 1; y > nh && y >= h - MAX_FALL_SHOWN; y--) show(level, nx, y, nz, p.volume, back << 4, now);
        int arrive = FLOOR | back | (h > nh ? back << 4 : 0);
        Particle there = AT.get(col(nx, nz));
        if (there != null && there != p) { // it joins the water already here
            there.absorb(p);
            p.dead = true;
            show(level, nx, nh, nz, there.volume, arrive, now);
            return false;
        }
        AT.put(col(nx, nz), p);
        show(level, nx, nh, nz, p.volume, arrive, now);
        return true;
    }

    private static boolean kill(Particle p) {
        long k = col(p.x, p.z);
        if (AT.get(k) == p) AT.remove(k);
        p.dead = true;
        return false;
    }

    /**
     * Water lost on one block of the way: soil, sand and gravel soak some up (into the water table
     * in finite-water mode); in dry weather some evaporates. Returns false once it has all gone.
     */
    private static boolean lose(ServerLevel level, Particle p, int x, int h, int z) {
        BlockState bed = level.getBlockState(new BlockPos(x, h - 1, z));
        float soak;
        if (bed.is(BlockTags.SAND) || bed.is(Blocks.GRAVEL)) soak = 0.015f;
        else if (bed.is(BlockTags.DIRT) || bed.is(Blocks.FARMLAND) || bed.is(Blocks.MUD)) soak = 0.008f;
        else if (SnowColumn.isSnow(bed)) soak = 0.004f;
        else soak = 0.001f; // rock, roofs, paths
        float evap = 0;
        if (!level.isRaining()) {
            evap = switch (SeasonClock.season()) {
                case SPRING -> 0.002f;
                case SUMMER -> 0.005f;
                case AUTUMN -> 0.0015f;
                case WINTER -> 0.0003f;
            };
            if (!level.isDay()) evap *= 0.3f;
        }
        float soaked = p.volume * soak, evaporated = p.volume * evap;
        p.volume -= soaked + evaporated;
        runEvaporated += evaporated;
        soak(level, x, z, soaked);
        if (p.volume >= MIN_ALIVE) return true;
        soak(level, x, z, p.volume);
        return false;
    }

    private static void soak(ServerLevel level, int x, int z, float units) {
        if (units <= 0) return;
        runSoaked += units;
        if (WaterSim.enabled()) Groundwater.recharge(level, x, z, units);
    }

    /** Standing on open water above sea level (a lake, river or pond). */
    private static boolean onWater(ServerLevel level, int x, int h, int z) {
        return WaterSim.isSource(level.getBlockState(new BlockPos(x, h - 1, z)));
    }

    /**
     * The water reaches a lake or river. In finite-water mode it adds to it (rivers and lakes rise
     * after rain). Otherwise the rivers already follow the weather: rain just joins them, while
     * meltwater on top of that raises them and floods the banks.
     */
    private static void joinWater(ServerLevel level, int x, int h, int z, Particle p) {
        runToLakes += p.volume;
        if (WaterSim.enabled()) WaterSim.addWater(level, x, h, z, p.volume);
        else if (!p.rain || SeasonState.get(level.getServer()).runoff.contains(BlockPos.asLong(x, h - 1, z)))
            settle(level, x, h, z, p.volume, p.rain); // meltwater, or rain filling a pond it made
    }

    /**
     * Shows water passing through a spot, if enough is coming through and the spot is open air.
     * A little water is a thin line: a strip lying on the ground (from the middle of the block out
     * the sides it runs through) or a sheet running down the face of a drop, wider the more water
     * there is. A lot is real flowing water. It stays while water keeps coming.
     *
     * @param shape {@link #FLOOR} for water lying on the ground here, bits 0-3 for the sides it
     *              runs out through, bits 4-7 for the sides it runs down the face of (2D data values)
     */
    private static void show(ServerLevel level, int x, int y, int z, float vol, int shape, long now) {
        if (vol < SHOW_VOLUME && FLOW.get(col(x, z)) < STREAM_FLOW) return; // a film too thin to see
        BlockPos pos = new BlockPos(x, y, z);
        long k = pos.asLong();
        boolean held = SHOWN.containsKey(k);
        if (!held && SHOWN.size() >= SeasonsConfig.get().maxRunoffBlocks) return;
        if (WaterSim.holdsFilm(pos)) return; // standing shallow water already shows here
        BlockState s = level.getBlockState(pos);
        boolean flowing = held && s.is(Blocks.WATER) && !s.getFluidState().isSource();
        boolean line = held && MicroBlocks.is(s);
        if (!s.isAir() && !flowing && !line) return; // plants, snow, anything else: the water runs under or through it unseen
        if (vol < THIN_MAX && !flowing) {
            int old = LINES.get(k);
            int width = Math.max(old >>> WIDTH_SHIFT, Mth.clamp(2 * Math.round(1 + vol * 1.5f), 2, 14));
            int now2 = (old & ~(-1 << WIDTH_SHIFT)) | shape | width << WIDTH_SHIFT;
            if (now2 != old || !line) {
                if (!MicroBlocks.set(level, pos, line(now2), Block.UPDATE_CLIENTS, TRAIL_TICKS * 4)) return;
                LINES.put(k, now2);
            } else {
                MicroBlocks.keep(level, pos, TRAIL_TICKS * 4);
            }
        } else {
            // Depth grows with the square root of the flow: only a big gully stream comes near a full block.
            int amount = Mth.clamp((int) Math.ceil(Math.sqrt(vol)), 1, 7);
            boolean falling = (shape & FLOOR) == 0;
            if (flowing) {
                amount = Math.max(amount, s.getFluidState().getAmount());
                falling |= s.getFluidState().getValue(net.minecraft.world.level.material.FlowingFluid.FALLING);
            }
            BlockState want = Fluids.FLOWING_WATER.getFlowing(amount, falling).createLegacyBlock();
            if (s != want) level.setBlock(pos, want, Block.UPDATE_CLIENTS);
            LINES.remove(k);
        }
        SHOWN.put(k, now + TRAIL_TICKS);
    }

    /** The water parts of a thin line (see {@link #show} for the shape bits; width in sixteenths above them). */
    private static java.util.List<MicroPart> line(int shape) {
        int w = shape >>> WIDTH_SHIFT;
        int c0 = (16 - w) / 2, c1 = c0 + w;
        int t = w >= 8 ? 2 : 1; // depth on the ground
        var water = net.minecraft.world.level.material.Fluids.WATER;
        java.util.List<MicroPart> parts = new java.util.ArrayList<>();
        if ((shape & FLOOR) != 0) parts.add(MicroPart.fluid(c0, 0, c0, c1, t, c1, water));
        for (int i = 0; i < 4; i++) {
            Direction d = Direction.from2DDataValue(i);
            boolean arm = (shape & 1 << i) != 0, sheet = (shape & 1 << (i + 4)) != 0;
            int s = sheet ? 1 : 0; // a sheet down the face on that side: the strip stops short of it
            if (arm && (shape & FLOOR) != 0) {
                switch (d) {
                    case NORTH -> { if (s < c0) parts.add(MicroPart.fluid(c0, 0, s, c1, t, c0, water)); }
                    case SOUTH -> { if (c1 < 16 - s) parts.add(MicroPart.fluid(c0, 0, c1, c1, t, 16 - s, water)); }
                    case WEST -> { if (s < c0) parts.add(MicroPart.fluid(s, 0, c0, c0, t, c1, water)); }
                    case EAST -> { if (c1 < 16 - s) parts.add(MicroPart.fluid(c1, 0, c0, 16 - s, t, c1, water)); }
                    default -> {}
                }
            }
            if (sheet) {
                switch (d) {
                    case NORTH -> parts.add(MicroPart.fluid(c0, 0, 0, c1, 16, 1, water));
                    case SOUTH -> parts.add(MicroPart.fluid(c0, 0, 15, c1, 16, 16, water));
                    case WEST -> parts.add(MicroPart.fluid(0, 0, c0, 1, 16, c1, water));
                    case EAST -> parts.add(MicroPart.fluid(15, 0, c0, 16, 16, c1, water));
                    default -> {}
                }
            }
        }
        return parts;
    }

    /** Water lines and flowing blocks with no water coming through any more dry up. */
    private static void expireTrails(ServerLevel level, long now) {
        if (SHOWN.isEmpty()) return;
        var it = SHOWN.long2LongEntrySet().fastIterator();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        java.util.List<BlockPos> dry = null;
        while (it.hasNext()) {
            var e = it.next();
            if (e.getLongValue() > now) continue;
            long k = e.getLongKey();
            it.remove();
            boolean wasLine = LINES.remove(k) != 0;
            m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
            // Unloaded: it dries itself when the chunk comes back (vanilla's tick, or the line's own timer).
            if (!level.isLoaded(m) || WaterSim.holdsFilm(m)) continue; // standing shallow water took it over
            BlockState s = level.getBlockState(m);
            if (s.is(Blocks.WATER) && !s.getFluidState().isSource() || wasLine && MicroBlocks.is(s)) {
                if (dry == null) dry = new java.util.ArrayList<>();
                dry.add(m.immutable());
            }
        }
        if (dry != null) for (BlockPos p : dry) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * Running water strips what lies in its way: the more water has been coming through here
     * lately (and the steeper it runs), the more likely. Snow washes off and melts into the flow;
     * leaf piles are picked up and carried. Slack water drops its leaves again.
     */
    private static void scour(ServerLevel level, int x, int h, int z, Particle p, boolean downhill) {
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
    private static void strand(ServerLevel level, int x, int z, Particle p) {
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

    /** Water running past: how much has come through here lately decides how it shows and how hard it scours. */
    private static void flow(int x, int z, float vol) {
        long key = col(x, z);
        // Capped, so a stream dries up within a minute or so of the water stopping.
        FLOW.put(key, Math.min(STREAM_FLOW * 4, FLOW.get(key) + vol));
    }

    /**
     * Decays recent flow, forgets pooled water that is gone, and dries up the source-block
     * stream springs older versions made (runoff no longer leaves any).
     */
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
            if (FLOW.get(col(pos.getX(), pos.getZ())) < STREAM_FLOW * 0.4f) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                si.remove();
                changed = true;
            }
        }
        if (changed) st.setDirty();
    }

    // ------------------------------------------------------------------ pooling

    /** The water has nowhere lower to go: it pools here, a block of water per 8 units. */
    private static void settle(ServerLevel level, int x, int h, int z, float vol, boolean rain) {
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
                if (!rain) WeatherController.addMeltwater(level.getServer(), (int) (acc / Math.max(0.01f, SeasonsConfig.get().meltwaterPerLayer)));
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
        // A flood wave over the bank (some soaks into the banks on the way).
        spill(level, o.x(), o.z(), layer.size() * UNITS_PER_BLOCK * 0.75f);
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
        return String.format("Runoff: %d water particles, %d flowing blocks shown, %d pooled blocks; ran into lakes %.0f, ponds %.0f, the sea %.0f, soaked in %.0f, evaporated %.0f (blocks); floods drained %d to the sea, %d downstream",
                AT.size(), SHOWN.size(), st.runoff.size(), runToLakes / 8, runToPonds / 8, runToSea / 8, runSoaked / 8, runEvaporated / 8,
                drainedToSea, drainedDownstream);
    }
}
