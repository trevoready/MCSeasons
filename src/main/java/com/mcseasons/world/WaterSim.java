package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import com.microparts.MicroBlocks;
import com.microparts.MicroPart;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Finite surface water (waterSimulation = FULL_SIM).
 *
 * <p>Water above sea level is a fixed amount that moves. Every body of water is split into
 * cells, one per column, each holding a volume (8 units = one block). A cell flows into each
 * neighbour whose water surface is lower, through whatever opening there is at its level:
 * over a lip, through a doorway, off a cliff. So lakes with an outlet drain, springs and
 * waterfalls run dry, and the water collects in the hollows below and finally reaches the
 * sea, which swallows anything that flows into it. Only whole blocks are shown (vanilla
 * source blocks); partial amounts are kept as data, with a little hysteresis so surfaces
 * don't flicker.</p>
 *
 * <p>Rain refills it: rain falling on open water adds to it directly, and rain falling on land
 * runs off downhill (more off rock and roofs, less off soil and sand, less still when the
 * ground is dry) as {@link Runoff} particles that end up in ponds, lakes and the sea. Water
 * spilling over the edge of a lake onto lower ground also leaves as runoff particles. Open water
 * evaporates in sun and heat and soaks into soil. Water under cover or in the dark never
 * evaporates or soaks away, so builds and machines keep their water; it only leaves if it
 * has somewhere to flow.</p>
 *
 * <p>Water the simulation hasn't touched is picked up as the column sweep passes over it.
 * Volumes live in memory; after a restart they are rebuilt from the blocks.</p>
 */
public final class WaterSim {
    private WaterSim() {}

    private static final class Cell {
        float v;
        int shown;
        /** Its top is drawn sloped toward neighbours at other levels (see {@link #corners}). */
        boolean sloped;
    }

    /** Where a column of water stands: its lowest free block above the ground, or that it sits on the sea. */
    private record Col(int base, boolean sea) {}

    private static final Long2ObjectOpenHashMap<Cell> CELLS = new Long2ObjectOpenHashMap<>();
    private static final LongLinkedOpenHashSet ACTIVE = new LongLinkedOpenHashSet();
    /**
     * Water someone just disturbed (broke a bank, poured a bucket, blew a hole), and the water it
     * sets moving: stepped first every tick, so it reacts at once however much other water in the
     * world is still settling. Each key maps to the game time it stops being urgent.
     */
    private static final LongLinkedOpenHashSet HOT = new LongLinkedOpenHashSet();
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap HOT_UNTIL = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    /** How long disturbed water stays urgent (ticks). */
    private static final int HOT_TICKS = 1200;
    /** While stepping an urgent cell: when the water it moves stays urgent until (0 = not urgent). */
    private static long hotUntil;
    /** Cells per x/z column, so "is this simulated water?" is a quick lookup. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap COLUMNS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    private static long column(int x, int z) { return BlockPos.asLong(x, 0, z); }

    private static void putCell(long key, Cell c) {
        if (CELLS.put(key, c) == null) COLUMNS.addTo(column(BlockPos.getX(key), BlockPos.getZ(key)), 1);
    }

    /**
     * The layer of water on top of each cell's whole blocks (less than a block's worth, drawn at
     * its real height in sixteenths with Microparts): where it is, per cell.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap TOPS = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    /** The blocks holding those layers. */
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet HELD = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final long NONE = Long.MIN_VALUE;

    static { TOPS.defaultReturnValue(NONE); }

    /** True where a cell's top layer of water is shown (runoff leaves it alone). */
    public static boolean holdsFilm(BlockPos pos) {
        return !HELD.isEmpty() && HELD.contains(pos.asLong());
    }

    /** Takes away the top layer shown for a cell, if any. */
    private static void clearFilm(ServerLevel level, long key) {
        long at = TOPS.remove(key);
        if (at == NONE) return;
        HELD.remove(at);
        BlockPos pos = BlockPos.of(at);
        if (!level.isLoaded(pos)) return; // its own timer removes it when the chunk is back
        BlockState s = level.getBlockState(pos);
        if (MicroBlocks.is(s) && s.canBeReplaced() || s.is(Blocks.WATER) && !s.getFluidState().isSource()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** Removes a cell and the top layer shown for it. */
    private static void dropCell(ServerLevel level, long key) {
        clearFilm(level, key);
        removeCell(key);
    }

    /** Forgets a cell's top layer without touching the block (its timer will clear it). */
    private static void forgetFilm(long key) {
        long at = TOPS.remove(key);
        if (at != NONE) HELD.remove(at);
    }

    private static void removeCell(long key) {
        if (CELLS.remove(key) == null) return;
        long col = column(BlockPos.getX(key), BlockPos.getZ(key));
        if (COLUMNS.addTo(col, -1) <= 1) COLUMNS.remove(col);
    }
    private static final int MAX_STACK = 48;
    /**
     * Pour over a lip, units per step = WEIR x depth^1.5 (depth in units above the lip): about half
     * a block's depth pours a sixth of a unit a step, so the water before the lip slopes about an
     * eighth of a block per block there.
     */
    private static final float WEIR = 0.02f;
    /** A film this thin clings to the ground: it doesn't run on flat ground, it evaporates or soaks in. */
    private static final float RETAINED = 1f;
    /** Size of one parcel of rain runoff (units). */
    private static final float RAIN_PARCEL = 0.5f;
    private static double rained, evaporated, soaked, toSea, seeped;

    public static boolean enabled() {
        return SeasonsConfig.get().waterSimulation == SeasonsConfig.WaterMode.FULL_SIM;
    }

    public static void clear() {
        CELLS.clear();
        TOPS.clear();
        HELD.clear();
        COLUMNS.clear();
        ACTIVE.clear();
        HOT.clear();
        HOT_UNTIL.clear();
    }

    // ------------------------------------------------------------------ geometry

    static boolean isSource(BlockState s) {
        return s.is(Blocks.WATER) && s.getFluidState().isSource();
    }

    /** Space water can move into: air, flowing water, plants, snow layers, leaf piles. */
    static boolean free(BlockState s) {
        if (s.isAir() || s.is(Blocks.SNOW) || s.is(ModBlocks.LEAF_PILE)) return true;
        if (s.is(Blocks.WATER)) return !s.getFluidState().isSource();
        return s.getFluidState().isEmpty() && (s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES));
    }

    private static boolean solid(BlockState s) {
        return !free(s) && !isSource(s);
    }

    /** Follows a column of water (or open space) down from y to what it stands on. Null if y is inside something solid. */
    private static Col resolve(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        if (solid(level.getBlockState(m))) return null;
        int sea = level.getSeaLevel() - 1;
        int min = level.getMinBuildHeight();
        while (y > min) {
            m.setY(y - 1);
            BlockState s = level.getBlockState(m);
            if (solid(s)) break;
            if (y - 1 <= sea && isSource(s)) return new Col(y, true); // standing on the sea (or a sea-level river)
            y--;
        }
        return new Col(y, false);
    }

    private static int stack(ServerLevel level, int x, int base, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, base, z);
        int n = 0;
        while (n < MAX_STACK && isSource(level.getBlockState(m))) {
            n++;
            m.setY(base + n);
        }
        return n;
    }

    private static Cell cell(ServerLevel level, long key, boolean create) {
        Cell c = CELLS.get(key);
        if (c == null && create) {
            if (CELLS.size() >= SeasonsConfig.get().maxWaterCells) return null;
            c = new Cell();
            c.shown = stack(level, BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
            c.v = c.shown * 8f + topLayer(level, BlockPos.getX(key), BlockPos.getY(key) + c.shown, BlockPos.getZ(key));
            putCell(key, c);
        }
        return c;
    }

    /** Water in a top layer of parts at this spot (e.g. left from before a restart), in units. */
    private static float topLayer(ServerLevel level, int x, int y, int z) {
        float units = 0;
        for (MicroPart p : MicroBlocks.get(level, new BlockPos(x, y, z))) {
            if (p.isFluid() && p.material().getFluidState().is(net.minecraft.tags.FluidTags.WATER) && p.y0() == 0) units += p.volume() * 8f;
        }
        return units;
    }

    /** Someone took or added water blocks behind our back (buckets, ice, vanilla): count them in. */
    private static void reconcile(ServerLevel level, long key, Cell c) {
        int actual = stack(level, BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
        if (actual != c.shown) {
            c.v = Math.max(0, c.v + (actual - c.shown) * 8f);
            c.shown = actual;
        }
    }

    private static void activate(long key) {
        if (hotUntil != 0) {
            heat(key, hotUntil);
        } else if (!HOT.contains(key)) {
            ACTIVE.add(key);
        }
    }

    private static void heat(long key, long until) {
        ACTIVE.remove(key);
        HOT.add(key);
        if (HOT_UNTIL.get(key) < until) HOT_UNTIL.put(key, until);
    }

    // ------------------------------------------------------------------ public API

    /** Water arriving at a spot (runoff, rain, meltwater): joins the water there, or the sea. */
    public static void addWater(ServerLevel level, int x, int y, int z, float units) {
        if (units <= 0 || !level.hasChunk(x >> 4, z >> 4)) return;
        Col col = resolve(level, x, y, z);
        if (col == null) col = resolve(level, x, y + 1, z);
        if (col == null) return;
        if (col.sea()) {
            toSea += units;
            return;
        }
        long key = BlockPos.asLong(x, col.base(), z);
        Cell c = cell(level, key, true);
        if (c == null) { // the simulation is full: it soaks in
            Groundwater.recharge(level, x, z, units);
            return;
        }
        reconcile(level, key, c);
        c.v += units;
        activate(key);
    }

    /** Something was broken, placed, poured or blown up here: wake the water at and around it. */
    public static void disturb(ServerLevel level, BlockPos pos) {
        dropUnsupported(level, pos);
        if (!enabled()) return;
        // Standing water on top of (or beside) what changed, shown as a layer or as blocks.
        long until = level.getGameTime() + HOT_TICKS;
        for (int i = -1; i < 6; i++) {
            BlockPos p = i < 0 ? pos.above() : pos.relative(Direction.from3DDataValue(i));
            for (int dy = 0; dy <= 1; dy++) {
                long key = BlockPos.asLong(p.getX(), p.getY() + dy, p.getZ());
                if (CELLS.containsKey(key)) heat(key, until);
            }
        }
        for (int i = -1; i < 6; i++) {
            BlockPos p = i < 0 ? pos : pos.relative(Direction.from3DDataValue(i));
            if (!isSource(level.getBlockState(p))) continue;
            Col col = resolve(level, p.getX(), p.getY(), p.getZ());
            if (col == null || col.sea()) continue;
            long key = BlockPos.asLong(p.getX(), col.base(), p.getZ());
            if (cell(level, key, true) != null) heat(key, level.getGameTime() + HOT_TICKS);
        }
    }

    /**
     * Water shown as parts needs something to lie on or run down: a layer or line needs ground
     * (or water) under it, a sheet down a face needs that face. When the block at pos goes, the
     * parts it held up go too; the water itself carries on (runoff moves on, a cell drops to the
     * new ground when it next steps).
     */
    public static void dropUnsupported(ServerLevel level, BlockPos pos) {
        if (!holdsUp(level, pos, level.getBlockState(pos), Direction.UP)) {
            trim(level, pos.above(), Direction.DOWN);
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!holdsUp(level, pos, level.getBlockState(pos), d)) trim(level, pos.relative(d), d.getOpposite());
        }
    }

    /** Whether the block at pos still holds up water parts resting on its given face. */
    private static boolean holdsUp(ServerLevel level, BlockPos pos, BlockState s, Direction face) {
        if (!s.getFluidState().isEmpty() || MicroBlocks.is(s) && !MicroBlocks.get(level, pos).isEmpty()) return true;
        return s.isFaceSturdy(level, pos, face);
    }

    /** Takes away the fluid parts of the microblock at at that rest on its side toward support. */
    private static void trim(ServerLevel level, BlockPos at, Direction support) {
        BlockState s = level.getBlockState(at);
        if (!MicroBlocks.is(s)) return;
        java.util.List<MicroPart> parts = MicroBlocks.get(level, at);
        java.util.List<MicroPart> keep = new java.util.ArrayList<>(parts.size());
        for (MicroPart p : parts) {
            if (!(p.isFluid() && restsOn(p, support))) keep.add(p);
        }
        if (keep.size() == parts.size()) return;
        if (keep.isEmpty()) MicroBlocks.remove(level, at, Block.UPDATE_ALL);
        else {
            // Keep its timer: runoff lines and layers are temporary and clear themselves.
            long left = level.getBlockEntity(at) instanceof com.microparts.MicroBlockEntity be && be.expiresAt() != 0
                    ? Math.max(1, be.expiresAt() - level.getGameTime()) : 0;
            MicroBlocks.set(level, at, keep, Block.UPDATE_ALL, (int) Math.min(left, Integer.MAX_VALUE));
        }
    }

    /** A floor part rests on the block below; a sheet (full height, thin) on the face it hugs. */
    private static boolean restsOn(MicroPart p, Direction side) {
        boolean sheet = p.y0() == 0 && p.y1() == 16;
        return switch (side) {
            case DOWN -> p.y0() == 0 && !sheet;
            case NORTH -> sheet && p.z0() == 0 && p.z1() < 16;
            case SOUTH -> sheet && p.z1() == 16 && p.z0() > 0;
            case WEST -> sheet && p.x0() == 0 && p.x1() < 16;
            case EAST -> sheet && p.x1() == 16 && p.x0() > 0;
            default -> false;
        };
    }

    // ------------------------------------------------------------------ column sweep: rain, sun, soil

    /**
     * Called for each column the weather sweep visits (about every 40 seconds per column at
     * default settings): rain falls, open water evaporates and soaks in, and water we haven't
     * met yet joins the simulation.
     */
    public static void visit(ServerLevel level, int x, int z, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockState s = level.getBlockState(new BlockPos(x, topY, z));
        // Shallow flowing water (ours, or runoff passing) lies on the ground: look under it.
        while (s.is(Blocks.WATER) && !s.getFluidState().isSource() && topY > level.getMinBuildHeight()) {
            s = level.getBlockState(new BlockPos(x, --topY, z));
        }
        BlockPos top = new BlockPos(x, topY, z);
        float days = sweepDays();
        float rain = rainFall(level, top.above(), days);

        if (isSource(s)) {
            if (topY <= level.getSeaLevel() - 1) return; // the sea looks after itself
            if (SeasonState.get(level.getServer()).streams.contains(top.asLong())) return; // runoff streams have their own life
            Col col = resolve(level, x, topY, z);
            if (col == null || col.sea()) return;
            long key = BlockPos.asLong(x, col.base(), z);
            Cell c = cell(level, key, true);
            if (c == null) return;
            reconcile(level, key, c);
            if (topY == col.base()) Groundwater.noteSpring(level, top); // a single block of water on a hillside
            if (rain > 0) {
                c.v += rain;
                rained += rain;
            } else if (exposed(level, top.above())) {
                float e = Math.min(c.v, evaporation(level, top) * days);
                c.v -= e;
                evaporated += e;
            }
            // The water table seeps into river and lake beds: they keep running between storms.
            if (Runoff.natural(level.getBlockState(new BlockPos(x, col.base() - 1, z)))) {
                float seep = Groundwater.baseflow(level, x, z, days);
                c.v += seep;
                seeped += seep;
            }
            activate(key);
            return;
        }

        // Dry land (or a thin film of water we're tracking on it).
        long filmKey = BlockPos.asLong(x, topY + 1, z);
        Cell film = CELLS.get(filmKey);
        if (film != null && film.shown == 0 && exposed(level, top.above())) {
            float loss = (soaks(s) ? 4f : 1f) * days + (rain > 0 ? 0 : evaporation(level, top) * days);
            film.v -= loss;
            float in = Math.min(loss, film.v + loss);
            soaked += in;
            if (soaks(s)) Groundwater.recharge(level, x, z, in);
            if (rain > 0) { // rain falling on a puddle adds to it
                film.v += rain;
                rained += rain;
            }
            if (film.v <= 0.05f) dropCell(level, filmKey);
            else activate(filmKey);
            return;
        }
        if (rain > 0) rainOnLand(level, x, z, s, rain, r);
    }

    /** Days since the sweep last visited a column, on average. */
    private static float sweepDays() {
        float rate = SeasonsConfig.get().columnsPerChunkPerTick;
        return 256f / (rate > 0 ? rate : 0.3f) / 24000f;
    }

    /** Units of rain that fell on a spot since the sweep was last there. */
    private static float rainFall(ServerLevel level, BlockPos above, float days) {
        if (!level.isRainingAt(above)) return 0f;
        return (level.isThundering() ? 2f : 1f) * SeasonsConfig.get().rainRate * days;
    }

    /**
     * Rain on land runs off downhill as runoff particles; the rest soaks in. Saturated ground
     * sheds more. Each visit only sees a sip of rain, so it is sent on as one fixed-size parcel
     * with matching odds: the volume comes out right on average, at any sweep rate.
     */
    private static void rainOnLand(ServerLevel level, int x, int z, BlockState s, float rain, RandomSource r) {
        float wet = Mth.clamp((SeasonClock.waterBalance + 1f) / 2f, 0f, 1f);
        float runoff = rain * runoffCoefficient(s) * (0.4f + 0.6f * wet);
        if (r.nextFloat() < runoff / RAIN_PARCEL) Runoff.addRain(level, x, z, RAIN_PARCEL);
        if (enabled() && (soaks(s) || s.is(Blocks.MUD) || SnowColumn.isSnow(s))) Groundwater.recharge(level, x, z, rain - runoff); // the rest soaks in
    }

    /**
     * The river-level modes (no finite water): rain on land still runs downhill and fills
     * hollows. What reaches a river just joins it, since rivers there follow the weather.
     */
    public static void rainRunoff(ServerLevel level, int x, int z, RandomSource r) {
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos top = new BlockPos(x, topY, z);
        BlockState s = level.getBlockState(top);
        if (!s.getFluidState().isEmpty()) return;
        float rain = rainFall(level, top.above(), sweepDays());
        if (rain > 0) rainOnLand(level, x, z, s, rain, r);
    }

    /** Open to the sky and daylight. Covered or dark water keeps (no evaporation, no soaking away). */
    private static boolean exposed(ServerLevel level, BlockPos above) {
        return level.canSeeSky(above) && level.getBrightness(LightLayer.SKY, above) >= 12;
    }

    /** Units a day a sunny open surface loses. */
    private static float evaporation(ServerLevel level, BlockPos pos) {
        float season = switch (SeasonClock.season()) {
            case SPRING -> 0.5f;
            case SUMMER -> 1.2f;
            case AUTUMN -> 0.4f;
            case WINTER -> 0.1f;
        };
        float t = level.getBiome(pos).value().getBaseTemperature();
        float climate = t >= 1f ? 1.5f : t < 0.3f ? 0.5f : 1f;
        float wind = 1f + SeasonClock.windStrength() * 0.5f;
        float soil = soaks(level.getBlockState(pos.below())) ? 1.3f : 1f; // seeps into the bed too
        return season * climate * wind * soil * SeasonsConfig.get().evaporationRate;
    }

    private static boolean soaks(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.FARMLAND);
    }

    /** Share of the rain that runs off instead of soaking in. */
    private static float runoffCoefficient(BlockState s) {
        if (s.is(BlockTags.SAND)) return 0.15f;
        if (s.is(Blocks.GRAVEL)) return 0.25f;
        if (s.is(BlockTags.DIRT) || s.is(Blocks.FARMLAND) || s.is(Blocks.MUD)) return 0.35f;
        if (SnowColumn.isSnow(s)) return 0.2f;
        return 0.85f; // rock, roofs, paths: it all runs off
    }

    // ------------------------------------------------------------------ flow

    /** Once per tick: moves water in a budget of active cells. */
    public static void tick(ServerLevel level) {
        if (!enabled()) return;
        if (level.getGameTime() % 200 == 0) forgetUnloaded(level);
        int budget = SeasonsConfig.get().waterCellsPerTick;
        // Urgent water first, each cell at most once a tick (what it wakes waits for the next tick).
        long now = level.getGameTime();
        for (int n = Math.min(HOT.size(), budget); n > 0; n--, budget--) {
            long key = HOT.removeFirstLong();
            long until = HOT_UNTIL.remove(key);
            hotUntil = until > now ? until : 0;
            try {
                step(level, key);
            } finally {
                hotUntil = 0;
            }
        }
        while (budget-- > 0 && !ACTIVE.isEmpty()) step(level, ACTIVE.removeFirstLong());
    }

    /**
     * Cells in chunks that have unloaded are dropped: their blocks are saved with the chunk and
     * the volume is read back from them when the water is next touched. Without this they pile up.
     */
    private static void forgetUnloaded(ServerLevel level) {
        var it = CELLS.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            long key = it.next().getLongKey();
            if (level.hasChunk(BlockPos.getX(key) >> 4, BlockPos.getZ(key) >> 4)) continue;
            it.remove();
            ACTIVE.remove(key);
            if (HOT.remove(key)) HOT_UNTIL.remove(key);
            forgetFilm(key); // its timer clears the layer if nobody comes back for it
            long col = column(BlockPos.getX(key), BlockPos.getZ(key));
            if (COLUMNS.addTo(col, -1) <= 1) COLUMNS.remove(col);
        }
    }

    private static final Direction[] DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static void step(ServerLevel level, long key) {
        Cell c = CELLS.get(key);
        if (c == null) return;
        int x = BlockPos.getX(key), base = BlockPos.getY(key), z = BlockPos.getZ(key);
        if (!level.hasChunk(x >> 4, z >> 4)) return;

        Col col = resolve(level, x, base, z);
        if (col == null) { // built over or filled in: whatever blocks are left stay as they are
            clearFilm(level, key);
            removeCell(key);
            return;
        }
        if (col.base() != base || col.sea()) {
            // The ground under it went (dug out), or it now stands on the sea: it drops down.
            clearShown(level, x, base, z, c);
            dropCell(level, key);
            if (col.sea()) toSea += c.v;
            else addWater(level, x, col.base(), z, c.v);
            return;
        }
        reconcile(level, key, c);
        if (c.v <= 0.02f && c.shown == 0) {
            dropCell(level, key);
            return;
        }

        float surface = base * 8f + c.v;
        int topWater = Math.max(base, (int) Math.ceil(surface / 8f) - 1);
        float[] q = new float[4];
        long[] nkeys = new long[4];
        boolean[] sea = new boolean[4];
        boolean[] spill = new boolean[4];
        float[] nSurf = new float[4];
        float total = 0;
        var streams = SeasonState.get(level.getServer()).streams;
        int start = level.random.nextInt(4);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 4; i++) {
            int d = (start + i) & 3;
            int nx = x + DIRS[d].getStepX(), nz = z + DIRS[d].getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            // The highest opening in the neighbour at the heights our water stands at.
            int open = Integer.MIN_VALUE;
            for (int y = topWater; y >= base; y--) {
                if (!solid(level.getBlockState(m.set(nx, y, nz)))) {
                    open = y;
                    break;
                }
            }
            if (open == Integer.MIN_VALUE) continue; // a wall
            Col nc = resolve(level, nx, open, nz);
            if (nc == null) continue;
            float nSurface, nv;
            if (nc.sea()) {
                nv = 0;
                nSurface = nc.base() * 8f;
                sea[d] = true;
            } else {
                long nk = BlockPos.asLong(nx, nc.base(), nz);
                if (streams.contains(nk)) continue; // a runoff stream: it runs itself
                Cell n = CELLS.get(nk);
                nv = n != null ? n.v : stack(level, nx, nc.base(), nz) * 8f;
                nSurface = nc.base() * 8f + nv;
                nkeys[d] = nk;
                // Onto dry open ground that is lower (over an edge), or over the rim where the land
                // beyond has a way down: it runs on downhill as runoff, a passing stream rather than
                // standing water. (Dry ground at the pond's own floor level, or a rim with no way
                // down past it, is just more of the basin: the pond spreads over it.)
                spill[d] = nv <= 0.02f && nc.base() != base && Runoff.surface(level, nx, nz) == nc.base()
                        && (nc.base() < base || Runoff.hasExit(level, nx, nz));
            }
            // Over an edge (whatever is below: dry ground, a pool, the sea) the water pours off at a
            // rate set by how deep it stands above its own floor, as over a weir, not by how far it
            // falls; otherwise a cell on a tall drop empties in one step and refills, flickering.
            nSurf[d] = nSurface;
            boolean over = nSurface < base * 8f;
            float diff = surface - Math.max(nSurface, base * 8f);
            // Water joins water readily; spreading onto dry ground needs a bit of a head.
            float needed = nv > 0.02f || sea[d] ? 0.25f : 2f;
            if (diff < needed) continue;
            // Each side can take up to a fifth of the difference (it settles in a few steps without
            // sloshing). Over a lip it's the weir rule instead, flow growing with depth to the 1.5:
            // the water leading up to the lip then has to slope down to carry that flow, a taper that
            // is short and steep while a lot pours over and grows longer and gentler as it empties.
            q[d] = over ? Math.min(WEIR * diff * (float) Math.sqrt(diff), 8f) : Math.min(diff / 5f, 8f);
            total += q[d];
        }

        float available = c.v - RETAINED;
        if (total > 0 && available > 0) {
            float scale = total > available ? available / total : 1f;
            float moved = 0;
            for (int d = 0; d < 4; d++) {
                if (q[d] <= 0) continue;
                float amt = q[d] * scale;
                if (sea[d]) {
                    toSea += amt;
                    moved += amt;
                    continue;
                }
                if (spill[d]) {
                    Runoff.spill(level, BlockPos.getX(nkeys[d]), BlockPos.getZ(nkeys[d]), amt);
                    moved += amt;
                    continue;
                }
                Cell n = cell(level, nkeys[d], true);
                if (n == null) continue; // the cell cap is full: that way is shut for now, the water stays
                reconcile(level, nkeys[d], n);
                n.v += amt;
                moved += amt;
                activate(nkeys[d]);
            }
            c.v -= moved;
            total = moved;
            if (moved > 0) {
                // This cell went down: the water behind it (higher, but idle until now) can follow.
                // Without this a lake drains at its rim and stops a block or two in.
                float after = base * 8f + c.v;
                for (int d = 0; d < 4; d++) {
                    if (q[d] > 0 || sea[d] || nkeys[d] == 0 || nSurf[d] - after < 0.25f) continue;
                    if (!CELLS.containsKey(nkeys[d]) && stack(level, BlockPos.getX(nkeys[d]), BlockPos.getY(nkeys[d]), BlockPos.getZ(nkeys[d])) == 0) continue;
                    if (cell(level, nkeys[d], true) != null) activate(nkeys[d]);
                }
            }
        } else {
            total = 0;
        }
        display(level, x, base, z, c);
        if (c.v <= 0.02f && c.shown == 0) {
            dropCell(level, key);
        } else if (total > 0) {
            activate(key); // still moving: back in the queue
        }
    }

    /**
     * Whole blocks to show for a volume (the rest shows as a layer on top): a block appears when
     * it's all but full and goes once it's a quarter short, so surfaces don't flicker.
     */
    private static int wanted(Cell c) {
        int want = c.shown;
        while (want < MAX_STACK && c.v >= want * 8f + 7.5f) want++;
        while (want > 0 && c.v < want * 8f - 2f) want--;
        return want;
    }

    private static void display(ServerLevel level, int x, int base, int z, Cell c) {
        int want = wanted(c);
        float[] corners = corners(level, x, base, z, c);
        if (corners != null) {
            // Sloped top: whole blocks only up to the block the slope sits in.
            float surface = base * 8f + c.v, lo = surface;
            for (float h : corners) lo = Math.min(lo, h);
            int slot = Math.max(base, Math.min((int) Math.floor(lo / 8f), (int) Math.ceil(surface / 8f) - 1));
            want = Math.min(want, slot - base);
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = c.shown; i < want; i++) {
            m.set(x, base + i, z);
            BlockState s = level.getBlockState(m);
            if (!free(s)) {
                want = i; // something in the way: the rest stays as pressure and flows sideways
                break;
            }
            if (s.is(ModBlocks.LEAF_PILE)) Runoff.washLeaves(level, m.immutable(), level.random);
            else if (!s.isAir() && !s.is(Blocks.WATER) && !s.is(Blocks.SNOW) && !MicroBlocks.is(s)) level.destroyBlock(m, true); // plants wash out (a passing water line just gives way)
            level.setBlock(m, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (int i = c.shown - 1; i >= want; i--) {
            m.set(x, base + i, z);
            if (isSource(level.getBlockState(m))) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        c.shown = want;
        showFilm(level, x, base, z, c, corners);
    }

    /** Slopes start where a cell's corners differ from its own level by this much (units), and stop below half of it. */
    private static final float SLOPE_START = 1.5f;
    /** Water pouring over a brink thins to about this share of its depth there. */
    private static final float BRINK_DEPTH = 0.6f;

    /**
     * Surface heights (units) at a cell's four corners, -x-z, +x-z, -x+z, +x+z, each the average of
     * the water levels of the cells sharing that corner, the way vanilla slopes its water. Banks
     * as high as the water don't count; a drop (dry ground or water below this cell's floor)
     * counts as the brink, where the water thins as it pours over. Null when the top is flat
     * enough to draw level.
     */
    private static float[] corners(ServerLevel level, int x, int base, int z, Cell c) {
        float surface = base * 8f + c.v;
        if (c.v < 0.5f) {
            c.sloped = false;
            return null;
        }
        float brink = base * 8f + BRINK_DEPTH * c.v;
        float[] n = new float[9]; // the 3x3 around it, self in the middle
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                n[(dz + 1) * 3 + dx + 1] = dx == 0 && dz == 0 ? surface : neighbourLevel(level, x + dx, z + dz, base, surface, brink);
            }
        }
        float[] out = new float[4];
        float spread = 0;
        for (int i = 0; i < 4; i++) {
            int sx = (i & 1) == 0 ? -1 : 1, sz = (i & 2) == 0 ? -1 : 1;
            float sum = 0;
            int count = 0;
            for (int k = 0; k < 4; k++) {
                int ox = (k & 1) == 0 ? 0 : sx, oz = (k & 2) == 0 ? 0 : sz;
                float v = n[(oz + 1) * 3 + ox + 1];
                if (Float.isNaN(v)) continue;
                sum += v;
                count++;
            }
            out[i] = sum / count;
            spread = Math.max(spread, Math.abs(out[i] - surface));
        }
        c.sloped = spread >= (c.sloped ? SLOPE_START / 2 : SLOPE_START);
        return c.sloped ? out : null;
    }

    /**
     * The water level (units) in the column next door, as far as sloping this cell goes: NaN for
     * a bank (solid at or above the water) or a dry shore above this cell's floor; the brink level
     * for a drop or for water standing below this cell's floor.
     */
    private static float neighbourLevel(ServerLevel level, int x, int z, int base, float surface, float brink) {
        if (!level.hasChunk(x >> 4, z >> 4)) return Float.NaN;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int top = (int) Math.floor(surface / 8f);
        for (int y = top; y >= top - 12; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            float h;
            if (isSource(s)) {
                h = (y + 1) * 8f + topLayer(level, x, y + 1, z);
            } else if (solid(s)) {
                if ((y + 1) * 8f >= surface) return Float.NaN; // a bank as high as the water
                float film = topLayer(level, x, y + 1, z);
                if (film < 0.25f) return y + 1 < base ? brink : Float.NaN; // dry: a drop, or a shore
                h = (y + 1) * 8f + film;
            } else {
                continue;
            }
            return h < base * 8f ? brink : h;
        }
        return brink; // a deep drop
    }

    /**
     * The water above a cell's whole blocks shows as a flat layer at its real height, in
     * sixteenths of a block: a film after a shower, a puddle, the last of a pond drying out, or a
     * lake a little above its last whole block. Only in open air (or over a passing water line);
     * plants and snow keep it out of sight.
     */
    private static void showFilm(ServerLevel level, int x, int base, int z, Cell c, float[] corners) {
        long key = BlockPos.asLong(x, base, z);
        BlockPos pos = new BlockPos(x, base + c.shown, z);
        long old = TOPS.get(key);
        if (old != NONE && old != pos.asLong()) clearFilm(level, key); // the water rose or fell a block
        java.util.List<MicroPart> parts = corners != null ? slope(corners, pos.getY() * 8f)
                : layer(Mth.clamp(Math.round((c.v - c.shown * 8f) * 2f), 0, 15));
        if (parts.isEmpty() || c.shown >= MAX_STACK) {
            clearFilm(level, key);
            return;
        }
        BlockState s = level.getBlockState(pos);
        boolean open = s.isAir() || MicroBlocks.is(s) && s.canBeReplaced() || s.is(Blocks.WATER) && !s.getFluidState().isSource();
        if (!open) {
            clearFilm(level, key);
            return;
        }
        // Kept a while unless refreshed: the sweep comes round every few minutes, and a cell left
        // behind in an unloaded chunk or before a restart clears itself.
        int life = Math.max(6000, (int) (sweepDays() * 24000f * 4));
        if (!MicroBlocks.set(level, pos, parts, Block.UPDATE_CLIENTS, life)) return;
        TOPS.put(key, pos.asLong());
        HELD.add(pos.asLong());
    }

    /** A flat layer of water this many sixteenths deep (none for 0). */
    private static java.util.List<MicroPart> layer(int px) {
        return px <= 0 ? java.util.List.of() : java.util.List.of(MicroPart.fluid(0, 0, 0, 16, px, 16, net.minecraft.world.level.material.Fluids.WATER));
    }

    /**
     * A sloped top in the block whose floor is at {@code floor} units: 4x4 columns of water, each
     * as high as the surface blended between the corner heights at its middle. Columns of the
     * same height side by side are joined.
     */
    private static java.util.List<MicroPart> slope(float[] corners, float floor) {
        java.util.List<MicroPart> parts = new java.util.ArrayList<>();
        for (int j = 0; j < 4; j++) {
            float fz = (j + 0.5f) / 4f;
            int runStart = 0, runPx = -1;
            for (int i = 0; i <= 4; i++) {
                int px = -1;
                if (i < 4) {
                    float fx = (i + 0.5f) / 4f;
                    float h = Mth.lerp(fz, Mth.lerp(fx, corners[0], corners[1]), Mth.lerp(fx, corners[2], corners[3]));
                    px = Mth.clamp(Math.round((h - floor) * 2f), 0, 16);
                }
                if (px != runPx) {
                    if (runPx > 0) parts.add(MicroPart.fluid(runStart * 4, 0, j * 4, i * 4, runPx, j * 4 + 4, net.minecraft.world.level.material.Fluids.WATER));
                    runStart = i;
                    runPx = px;
                }
            }
        }
        return parts;
    }

    private static void clearShown(ServerLevel level, int x, int base, int z, Cell c) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = c.shown - 1; i >= 0; i--) {
            m.set(x, base + i, z);
            if (isSource(level.getBlockState(m))) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        c.shown = 0;
    }

    // ------------------------------------------------------------------ vanilla's infinite water

    /**
     * Simulated water is finite: two sources don't make a third out in the open, or anywhere
     * next to water the simulation is moving (or it would pump water out of caves and from under
     * overhangs forever). Water the simulation has never touched under cover (indoors, in
     * machines) keeps vanilla's rule.
     */
    public static boolean blocksInfiniteSource(ServerLevel level, BlockPos pos) {
        if (!enabled() || SeasonsConfig.get().outdoorInfiniteWater || pos.getY() < level.getSeaLevel()) return false;
        if (!COLUMNS.isEmpty()) {
            if (COLUMNS.containsKey(column(pos.getX(), pos.getZ()))) return true;
            for (Direction d : DIRS) {
                if (COLUMNS.containsKey(column(pos.getX() + d.getStepX(), pos.getZ() + d.getStepZ()))) return true;
            }
        }
        return open(level, pos);
    }

    /**
     * Water the simulation is moving: vanilla mustn't spread it as well (the simulation moves it
     * itself, and shows the part-filled tops as layers of water; vanilla's flowing water would
     * fight those for the same blocks).
     */
    public static boolean moves(ServerLevel level, BlockPos pos) {
        return enabled() && !COLUMNS.isEmpty() && pos.getY() >= level.getSeaLevel()
                && COLUMNS.containsKey(column(pos.getX(), pos.getZ()));
    }

    /**
     * Vanilla flowing water fed by simulated water (or standing in a simulated column): a second
     * copy of water the simulation already moves and shows. It dries up; the rest of its stream
     * then runs dry as vanilla water normally does when its source goes.
     */
    public static boolean vanillaCopy(ServerLevel level, BlockPos pos) {
        if (!enabled() || COLUMNS.isEmpty()) return false;
        if (moves(level, pos)) return true;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN) continue;
            BlockPos n = pos.relative(d);
            if (level.getFluidState(n).isSource() && moves(level, n)) return true;
        }
        return false;
    }

    /**
     * Nothing but water and air between here and the sky. (Not canSeeSky: water dims skylight
     * by one, so that would call every water block covered.)
     */
    static boolean open(ServerLevel level, BlockPos pos) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        if (top - pos.getY() > 40) return false;
        BlockPos.MutableBlockPos m = pos.mutable();
        for (int y = pos.getY() + 1; y < top; y++) {
            BlockState s = level.getBlockState(m.setY(y));
            if (!s.isAir() && !s.is(Blocks.WATER)) return false;
        }
        return true;
    }

    public static String stats() {
        float total = 0;
        for (Cell c : CELLS.values()) total += c.v;
        return String.format("Water sim: %d cells (%d moving), %.0f blocks of water; rain added %.0f, evaporated %.0f, soaked in %.0f, seeped up %.0f, reached the sea %.0f (blocks)",
                CELLS.size(), ACTIVE.size() + HOT.size(), total / 8, rained / 8, evaporated / 8, soaked / 8, seeped / 8, toSea / 8);
    }
}
