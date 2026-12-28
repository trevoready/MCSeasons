package com.mcseasons.world;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One enclosed room's air, treated as a single zone the way building simulators do: the heat
 * its fires, furnaces and torches put in balances what leaks out through walls, roof, floor and
 * openings, each according to what it's built of. Warm air rises, so the room is layered: the
 * ceiling runs about twice the room's average and the floor stays near the outdoor cold.
 * <p>
 * Campfire smoke collects here too. It fills the room from the ceiling down until it reaches
 * the highest opening (a window, a door, a chimney) and spills out there; a chimney over the
 * fire is the highest opening of all, so the room stays clear.
 */
final class ThermalRoom {
    /** Bigger spaces than this aren't rooms (caves, the open air under a canopy). */
    static final int MAX_CELLS = 4096;
    /** Layering: weight of each height in the room, from 0.15 at the floor up to 1.15 at the ceiling, before normalising. */
    private static final float LAYER_BASE = 0.15f, LAYER_EXP = 1.5f;

    final long anchor;
    final LongOpenHashSet cells;
    /** Solid blocks round the room, whose heat the field works out from the room's air. */
    final LongArrayList walls;
    final int y0, y1;
    private final float layerNorm;
    /** Average excess over the outdoor air (C). */
    final float mean;
    final float power;
    final int campfires;
    /** Height of the highest opening to the outside; smoke can only stand above it. MIN_VALUE: sealed. */
    final int leakY;
    /** Cells smoke can fill, highest first. */
    final long[] smokeOrder;
    float smoke;
    long solved;
    boolean dirty;

    private ThermalRoom(long anchor, LongOpenHashSet cells, LongArrayList walls, int y0, int y1, float layerNorm,
                        float mean, float power, int campfires, int leakY, long[] smokeOrder) {
        this.anchor = anchor;
        this.cells = cells;
        this.walls = walls;
        this.y0 = y0;
        this.y1 = y1;
        this.layerNorm = layerNorm;
        this.mean = mean;
        this.power = power;
        this.campfires = campfires;
        this.leakY = leakY;
        this.smokeOrder = smokeOrder;
    }

    private static float layerWeight(int y, int y0, int y1) {
        float rel = (y - y0 + 0.5f) / (y1 - y0 + 1);
        return LAYER_BASE + (float) Math.pow(rel, LAYER_EXP);
    }

    /** How much warmer than the room's average the air at this height is (1 = average). */
    float layer(int y) {
        return layerWeight(y, y0, y1) / layerNorm;
    }

    /** Excess temperature of the room's air at this height (C over the outdoors). */
    float air(int y) {
        return mean * layer(y);
    }

    /** Is the air at this height in smoke? */
    boolean smoky(int y) {
        int filled = Math.min(smokeOrder.length, (int) smoke);
        if (filled <= 0) return false;
        return y > leakY && y >= BlockPos.getY(smokeOrder[filled - 1]);
    }

    /**
     * Works out the room around {@code seed}: null when the seed isn't indoor air, the space
     * runs into unloaded chunks, or it's too big to be a room. {@code failed} collects the
     * cells looked at when it isn't a room, so they aren't tried again soon.
     */
    static ThermalRoom build(ServerLevel level, long seed, LongOpenHashSet failed) {
        BlockPos sp = BlockPos.of(seed);
        if (!level.hasChunk(sp.getX() >> 4, sp.getZ() >> 4)) return null;
        BlockState seedState = level.getBlockState(sp);
        if (!Thermal.passable(level, sp, seedState) || !Thermal.sheltered(level, sp)) return null;

        LongOpenHashSet cells = new LongOpenHashSet();
        LongOpenHashSet sources = new LongOpenHashSet();
        LongArrayList walls = new LongArrayList();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        // Faces through which heat leaves: the cell's height, its conductance, and the wall (or NONE: an opening).
        IntArrayList faceY = new IntArrayList();
        FloatArrayList faceG = new FloatArrayList();
        LongArrayList faceWall = new LongArrayList();
        float power = 0;
        int campfires = 0;
        int leakY = Integer.MIN_VALUE;
        cells.add(seed);
        queue.enqueue(seed);
        BlockPos.MutableBlockPos c = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty()) {
            if (cells.size() > MAX_CELLS) {
                failed.addAll(cells);
                return null;
            }
            long ck = queue.dequeueLong();
            c.set(ck);
            Thermal.Source inside = Thermal.source(level.getBlockState(c)); // a torch or candle standing in the room
            if (inside != null && sources.add(ck)) power += inside.power();
            for (Direction d : Thermal.DIRS) {
                n.setWithOffset(c, d);
                if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) {
                    failed.addAll(cells);
                    return null;
                }
                long nk = n.asLong();
                if (cells.contains(nk)) continue;
                BlockState ns = level.getBlockState(n);
                if (Thermal.passable(level, n, ns)) {
                    if (Thermal.outdoor(level, n) && !Thermal.underFlue(level, n)) {
                        faceY.add(c.getY());
                        faceG.add(Thermal.U_OPEN);
                        faceWall.add(Thermal.NONE);
                        leakY = Math.max(leakY, c.getY());
                    } else {
                        cells.add(nk);
                        queue.enqueue(nk);
                    }
                    continue;
                }
                Thermal.Source src = Thermal.source(ns);
                if (src != null) {
                    // A furnace or campfire in the wall: it heats the room, it doesn't take heat out.
                    if (sources.add(nk)) {
                        power += src.power();
                        if (ns.is(BlockTags.CAMPFIRES)) campfires++;
                    }
                    continue;
                }
                faceY.add(c.getY());
                faceG.add(Thermal.film(Thermal.conductivity(ns), Thermal.H_IN));
                faceWall.add(nk);
                walls.add(nk);
            }
        }

        int y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE;
        for (long k : cells) {
            int y = BlockPos.getY(k);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
        }
        double wsum = 0;
        for (long k : cells) wsum += layerWeight(BlockPos.getY(k), y0, y1);
        float norm = (float) (wsum / cells.size());

        // Heat balance: what the sources put in, plus what warm walls give back, equals what
        // leaks out, and the ceiling (warmer) leaks more than the floor.
        double num = power, den = 0;
        for (int i = 0; i < faceY.size(); i++) {
            float g = faceG.getFloat(i);
            den += g * layerWeight(faceY.getInt(i), y0, y1) / norm;
            long wall = faceWall.getLong(i);
            if (wall != Thermal.NONE) num += g * Thermal.fieldAt(wall);
        }
        float mean = den > 0 ? (float) (num / den) : 0f;

        // Where smoke can stand, highest first (kept even without a campfire, so old smoke clears slowly).
        int lk = leakY;
        long[] order = cells.longStream().filter(k -> BlockPos.getY(k) > lk)
                .boxed().sorted((a, b) -> Integer.compare(BlockPos.getY(b), BlockPos.getY(a)))
                .mapToLong(Long::longValue).toArray();
        return new ThermalRoom(seed, cells, walls, y0, y1, norm, mean, power, campfires, leakY, order);
    }
}
