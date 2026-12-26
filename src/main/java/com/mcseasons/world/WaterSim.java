package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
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
    }

    /** Where a column of water stands: its lowest free block above the ground, or that it sits on the sea. */
    private record Col(int base, boolean sea) {}

    private static final Long2ObjectOpenHashMap<Cell> CELLS = new Long2ObjectOpenHashMap<>();
    private static final LongLinkedOpenHashSet ACTIVE = new LongLinkedOpenHashSet();
    /** Cells per x/z column, so "is this simulated water?" is a quick lookup. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap COLUMNS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    private static long column(int x, int z) { return BlockPos.asLong(x, 0, z); }

    private static void putCell(long key, Cell c) {
        if (CELLS.put(key, c) == null) COLUMNS.addTo(column(BlockPos.getX(key), BlockPos.getZ(key)), 1);
    }

    /**
     * Shallow water we show as a flowing block (a cell holding less than shows as a full block):
     * vanilla mustn't spread or dry it while we hold it.
     */
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet FILMS = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    /** Units a cell needs before it shows as shallow water (an eighth of a block). */
    private static final float FILM_SHOW = 1f;

    public static boolean holdsFilm(BlockPos pos) {
        return !FILMS.isEmpty() && FILMS.contains(pos.asLong());
    }

    /** Takes away the shallow water shown for a cell, if any. */
    private static void clearFilm(ServerLevel level, long key) {
        if (FILMS.isEmpty() || !FILMS.remove(key)) return;
        BlockPos pos = BlockPos.of(key);
        if (!level.isLoaded(pos)) return; // vanilla dries it when the chunk is back (its tick is still pending)
        BlockState s = level.getBlockState(pos);
        if (s.is(Blocks.WATER) && !s.getFluidState().isSource()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** Removes a cell and the shallow water shown for it. */
    private static void dropCell(ServerLevel level, long key) {
        clearFilm(level, key);
        removeCell(key);
    }

    private static void removeCell(long key) {
        if (CELLS.remove(key) == null) return;
        long col = column(BlockPos.getX(key), BlockPos.getZ(key));
        if (COLUMNS.addTo(col, -1) <= 1) COLUMNS.remove(col);
    }
    private static final int MAX_STACK = 48;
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
        FILMS.clear();
        COLUMNS.clear();
        ACTIVE.clear();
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
            c.v = c.shown * 8f;
            putCell(key, c);
        }
        return c;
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
        ACTIVE.add(key);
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
        if (!enabled()) return;
        for (int i = -1; i < 6; i++) {
            BlockPos p = i < 0 ? pos : pos.relative(Direction.from3DDataValue(i));
            if (!isSource(level.getBlockState(p))) continue;
            Col col = resolve(level, p.getX(), p.getY(), p.getZ());
            if (col == null || col.sea()) continue;
            long key = BlockPos.asLong(p.getX(), col.base(), p.getZ());
            if (cell(level, key, true) != null) activate(key);
        }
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
        if (ACTIVE.isEmpty()) return;
        int budget = SeasonsConfig.get().waterCellsPerTick;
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
            FILMS.remove(key); // left to vanilla, which dries it when the chunk loads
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
            FILMS.remove(key);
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
            float diff = surface - nSurface;
            // Water joins water readily; spreading onto dry ground needs a bit of a head.
            float needed = nv > 0.02f || sea[d] ? 0.25f : 2f;
            if (diff < needed) continue;
            // Each side can take up to a fifth of the difference (it settles in a few steps without sloshing).
            q[d] = Math.min(diff / 5f, 8f);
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

    /** Blocks to show for a volume, with hysteresis: a block appears at 5/8 full and goes below 3/8. */
    private static int wanted(Cell c) {
        int want = c.shown;
        while (want < MAX_STACK && c.v >= want * 8f + 5f) want++;
        while (want > 0 && c.v < (want - 1) * 8f + 3f) want--;
        return want;
    }

    private static void display(ServerLevel level, int x, int base, int z, Cell c) {
        int want = wanted(c);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = c.shown; i < want; i++) {
            m.set(x, base + i, z);
            BlockState s = level.getBlockState(m);
            if (!free(s)) {
                want = i; // something in the way: the rest stays as pressure and flows sideways
                break;
            }
            if (s.is(ModBlocks.LEAF_PILE)) Runoff.washLeaves(level, m.immutable(), level.random);
            else if (!s.isAir() && !s.is(Blocks.WATER) && !s.is(Blocks.SNOW) && !com.microparts.MicroBlocks.is(s)) level.destroyBlock(m, true); // plants wash out (a passing water line just gives way)
            level.setBlock(m, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (int i = c.shown - 1; i >= want; i--) {
            m.set(x, base + i, z);
            if (isSource(level.getBlockState(m))) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        c.shown = want;
        showFilm(level, x, base, z, c);
    }

    /**
     * Less than a full block of water shows as shallow flowing water, its height following the
     * volume: a damp eighth after a shower, nearly full just before it becomes a block. Only in
     * open air (plants and snow keep it out of sight).
     */
    private static void showFilm(ServerLevel level, int x, int base, int z, Cell c) {
        long key = BlockPos.asLong(x, base, z);
        if (c.shown > 0 || c.v < FILM_SHOW) {
            if (c.shown == 0) clearFilm(level, key);
            else FILMS.remove(key); // a real block replaced it
            return;
        }
        BlockPos pos = BlockPos.of(key);
        BlockState s = level.getBlockState(pos);
        boolean flowing = s.is(Blocks.WATER) && !s.getFluidState().isSource();
        if (!s.isAir() && !flowing && !com.microparts.MicroBlocks.is(s)) { // a passing water line gives way to it
            FILMS.remove(key);
            return;
        }
        int amount = Mth.clamp(Math.round(c.v * 1.4f), 1, 7); // 5 units, where a block appears, is nearly full
        BlockState want = net.minecraft.world.level.material.Fluids.FLOWING_WATER.getFlowing(amount, false).createLegacyBlock();
        FILMS.add(key);
        if (s != want) level.setBlock(pos, want, Block.UPDATE_CLIENTS);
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
                CELLS.size(), ACTIVE.size(), total / 8, rained / 8, evaporated / 8, soaked / 8, seeped / 8, toSea / 8);
    }
}
