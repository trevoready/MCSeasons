package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Slab avalanches. When a loaded slope lets go, the fracture runs across the snowpack: every
 * deep column on the steep ground around the break releases its slab at once, down to a thin
 * bed layer. The slab then moves as a whole front of cells, each with its own mass and velocity.
 * Gravity down the slope speeds it up; friction and drag slow it; the flow spreads sideways like
 * a thick fluid and channels into gullies, where cells merge. It scours the old snow it runs
 * over and gets heavier.
 * <p>
 * Everything in its path costs energy (mass x speed squared) to destroy: plants almost
 * nothing, glass and leaves a little, wooden buildings more, trees {@code avalancheTreeForce},
 * stone walls a lot (and only with FULL_COLLAPSE). A cell that can't pay is stopped or turned
 * aside, so a big fast avalanche flattens a forest and a village, while a small one piles up
 * behind the first trees. Where each cell runs out of energy it dumps its snow and the wreckage
 * it carries; the debris stays buried until the snow melts (see {@link Rubble}).
 */
public final class AvalancheManager {
    private AvalancheManager() {}

    /** Gravity along the slope, per step, per block of drop per block. */
    private static final float G = 0.35f;
    /** Sliding friction (per step) and air/snow drag (times speed squared). */
    private static final float MU = 0.06f, DRAG = 0.025f;
    private static final float MAX_SPEED = 4f, STOP_SPEED = 0.12f;
    private static final int MAX_STEPS = 400;
    /** Blast resistance from which blocks only break with FULL_COLLAPSE (stone, bricks, deepslate, iron). */
    private static final float HARD_RESISTANCE = 6f;

    private static final class Cell {
        float x, z, vx, vz, mass;
        int bx, bz, y, still;
        List<BlockState> debris;

        Cell(int bx, int bz, int y, float mass, float vx, float vz) {
            this.bx = bx;
            this.bz = bz;
            this.x = bx + 0.5f;
            this.z = bz + 0.5f;
            this.y = y;
            this.mass = mass;
            this.vx = vx;
            this.vz = vz;
        }

        float speed2() { return vx * vx + vz * vz; }
        float energy() { return mass * speed2(); }

        /** How deep the moving snow is, in blocks: a big flow overruns banks and buildings a small one stops at. */
        int depth() { return Math.max(1, Math.min(6, (int) Math.ceil(mass / 16f))); }

        /** Pays {@code cost} out of the kinetic energy; returns false (and stops) if it can't. */
        boolean pay(float cost) {
            float e = energy();
            if (e < cost) return false;
            float k = (float) Math.sqrt((e - cost) / e);
            vx *= k;
            vz *= k;
            return true;
        }

        void carry(BlockState s) {
            if (debris == null) debris = new ArrayList<>();
            if (debris.size() < Rubble.MAX_CARRIED) debris.add(s);
        }

        Direction dir() {
            if (Math.abs(vx) > Math.abs(vz)) return vx > 0 ? Direction.EAST : Direction.WEST;
            return vz > 0 ? Direction.SOUTH : Direction.NORTH;
        }
    }

    private static final class Avalanche {
        final ServerLevel level;
        final List<Cell> cells = new ArrayList<>();
        /** Stopped: what's left is laid down a few cells per tick, not all at once. */
        boolean settling;
        /** Snow surface (layers) of the bed, cached for one step. */
        final Long2IntOpenHashMap surf = new Long2IntOpenHashMap();
        /** Flow thickness (layers) per column at the start of the step. */
        final Long2FloatOpenHashMap flow = new Long2FloatOpenHashMap();
        int steps;

        Avalanche(ServerLevel level) {
            this.level = level;
            surf.defaultReturnValue(Integer.MIN_VALUE);
        }
    }

    private static final List<Avalanche> ACTIVE = new ArrayList<>();

    public static void clear() { ACTIVE.clear(); }

    public static int activeCount() { return ACTIVE.size(); }

    /** Slab columns that broke loose in the last avalanche started (for the command's report). */
    public static int lastReleased;

    /**
     * Snow broke loose just uphill of (x, z) moving {@code dir}, {@code mass} layers of it
     * (already taken from the world). The fracture spreads through the slab around the break and
     * the whole loaded slope comes down. Returns false if it can't start.
     */
    public static boolean start(ServerLevel level, int x, int z, int mass, Direction dir) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.avalanches || ACTIVE.size() >= cfg.maxActiveAvalanches) return false;
        Avalanche a = new Avalanche(level);
        a.cells.add(new Cell(x, z, SnowColumn.of(level, x, z).baseY(), mass, dir.getStepX() * 0.8f, dir.getStepZ() * 0.8f));
        int released = release(a, x - dir.getStepX(), z - dir.getStepZ());
        lastReleased = released;
        ACTIVE.add(a);
        BlockPos at = new BlockPos(x, a.cells.get(0).y, z);
        level.playSound(null, at, com.mcseasons.ModSounds.SNOW_BREAK, SoundSource.BLOCKS, 8f, 0.3f);
        if (released > 8) level.playSound(null, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3f, 0.4f); // the crack of the fracture
        return true;
    }

    /** Fracture propagation: releases the slab of every loaded, steep column connected to the break. */
    private static int release(Avalanche a, int sx, int sz) {
        SeasonsConfig cfg = SeasonsConfig.get();
        ServerLevel level = a.level;
        int r = cfg.avalancheReleaseRadius, max = cfg.avalancheMaxCells;
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        LongOpenHashSet seen = new LongOpenHashSet();
        q.enqueue(BlockPos.asLong(sx, 0, sz));
        seen.add(BlockPos.asLong(sx, 0, sz));
        int released = 0;
        long seed = BlockPos.asLong(sx, 0, sz);
        while (!q.isEmpty() && a.cells.size() < max) {
            long k = q.dequeueLong();
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            // The break itself has already let go (its snow is the first cell), so the crack
            // always runs on from there, even though only the bed layer is left on it.
            SnowColumn c = SnowColumn.of(level, x, z);
            int[] fall = c.depth() >= cfg.avalancheSlabLayers
                    && level.getBlockState(c.support()).is(SeasonTags.AVALANCHE_TERRAIN) ? fallLine(level, c) : null;
            if (fall == null && k != seed) continue; // thin snow or flat ground: the crack stops here
            int took = fall == null ? 0 : c.removeLayers(level, c.depth() - 1); // the bed layer stays: the slab slides on it
            if (took <= 0 && k != seed) continue;
            if (took > 0) {
                a.cells.add(new Cell(x, z, c.baseY(), took, fall[0] * 0.3f, fall[1] * 0.3f));
                released++;
                if (released % 6 == 0) {
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState()),
                            x + 0.5, c.baseY() + 0.5, z + 0.5, 6, 0.5, 0.2, 0.5, 0.05);
                }
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                if (Math.abs(nx - sx) > r || Math.abs(nz - sz) > r) continue;
                long nk = BlockPos.asLong(nx, 0, nz);
                if (seen.add(nk)) q.enqueue(nk);
            }
        }
        return released;
    }

    /** Direction (dx, dz) down a slope of at least ~26 degrees from this column, or null if it isn't that steep. */
    private static int[] fallLine(ServerLevel level, SnowColumn c) {
        int best = 7, bx = 0, bz = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = c.x() + d.getStepX() * 2, nz = c.z() + d.getStepZ() * 2;
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            int drop = c.surface() - SnowColumn.of(level, nx, nz).surface();
            if (drop > best) {
                best = drop;
                bx = d.getStepX();
                bz = d.getStepZ();
            }
        }
        return bx == 0 && bz == 0 ? null : new int[]{bx, bz};
    }

    private static final int DEPOSITS_PER_TICK = 12;

    public static void tick(long gameTime) {
        if (gameTime % 2 != 0) return;
        Iterator<Avalanche> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Avalanche a = it.next();
            if (!a.settling && step(a)) continue;
            a.settling = true;
            // Each deposit runs its snow out into a cone: spread a big front's over several ticks.
            for (int i = 0; i < DEPOSITS_PER_TICK && !a.cells.isEmpty(); i++) deposit(a, a.cells.remove(a.cells.size() - 1));
            if (a.cells.isEmpty()) it.remove();
        }
    }

    private static int surf(Avalanche a, int x, int z, int nearY) {
        long k = BlockPos.asLong(x, 0, z);
        int s = a.surf.get(k);
        if (s == Integer.MIN_VALUE) {
            if (!a.level.hasChunk(x >> 4, z >> 4)) {
                s = (nearY + 8) * 8;
            } else {
                SnowColumn n = columnBelow(a.level, x, z, nearY + 4);
                // Buildings and trees aren't part of the slope: the flow doesn't steer round them, it hits them.
                if (n.baseY() > nearY + 1 && !a.level.getBlockState(n.support()).is(SeasonTags.AVALANCHE_TERRAIN)) {
                    s = groundBelow(a.level, x, z, n.support().getY()) * 8;
                } else {
                    s = n.surface();
                }
            }
            a.surf.put(k, s);
        }
        return s;
    }

    /** One step for the whole front. Returns false when every cell has come to rest. */
    private static boolean step(Avalanche a) {
        ServerLevel level = a.level;
        if (++a.steps > MAX_STEPS || a.cells.isEmpty()) return false;
        a.surf.clear();
        a.flow.clear();
        for (Cell c : a.cells) a.flow.addTo(BlockPos.asLong(c.bx, 0, c.bz), c.mass);

        Iterator<Cell> it = a.cells.iterator();
        while (it.hasNext()) {
            Cell c = it.next();
            if (c.mass < 0.5f || !level.hasChunk(c.bx >> 4, c.bz >> 4)) {
                deposit(a, c);
                it.remove();
                continue;
            }
            // Slope of the flow surface (bed + flowing snow): it runs downhill and spreads out from where it's thick.
            float gx = (height(a, c.bx - 1, c.bz, c.y) - height(a, c.bx + 1, c.bz, c.y)) / 16f;
            float gz = (height(a, c.bx, c.bz - 1, c.y) - height(a, c.bx, c.bz + 1, c.y)) / 16f;
            gx = Math.max(-2f, Math.min(2f, gx));
            gz = Math.max(-2f, Math.min(2f, gz));
            c.vx += G * gx;
            c.vz += G * gz;
            float v = (float) Math.sqrt(c.speed2());
            if (v > 0f) {
                float nv = Math.min(MAX_SPEED, Math.max(0f, v - MU - DRAG * v * v));
                c.vx *= nv / v;
                c.vz *= nv / v;
                v = nv;
            }
            if (v < STOP_SPEED) {
                if (++c.still >= 3) {
                    deposit(a, c);
                    it.remove();
                }
                continue;
            }
            c.still = 0;
            int sub = (int) Math.ceil(v);
            for (int i = 0; i < sub; i++) {
                float nx = c.x + c.vx / sub, nz = c.z + c.vz / sub;
                int tbx = (int) Math.floor(nx), tbz = (int) Math.floor(nz);
                if (tbx != c.bx && tbz != c.bz) { // diagonal: go through one side first
                    if (Math.abs(c.vx) > Math.abs(c.vz)) tbz = c.bz; else tbx = c.bx;
                    nx = Math.max(tbx, Math.min(tbx + 0.999f, nx));
                    nz = Math.max(tbz, Math.min(tbz + 0.999f, nz));
                }
                if ((tbx != c.bx || tbz != c.bz) && !enter(a, c, tbx, tbz)) {
                    // Stopped by something it couldn't break: it bounces off and piles up against it.
                    if (tbx != c.bx) c.vx *= -0.2f; else c.vz *= -0.2f;
                    float dump = Math.min(c.mass, Math.max(1f, c.mass * 0.25f));
                    c.mass -= SnowSystem.spill(level, c.bx, c.bz, (int) dump, c.dir(), level.getRandom());
                    break;
                }
                c.x = nx;
                c.z = nz;
                if (c.mass <= 0f) break; // went into the water
            }
        }
        merge(a);
        hitEntities(a);
        effects(a);
        return !a.cells.isEmpty();
    }

    private static float height(Avalanche a, int x, int z, int nearY) {
        return surf(a, x, z, nearY) + a.flow.get(BlockPos.asLong(x, 0, z));
    }

    /** Moves a cell into the next column, breaking through what it can pay for. Returns false if blocked. */
    private static boolean enter(Avalanche a, Cell c, int x, int z) {
        ServerLevel level = a.level;
        if (!level.hasChunk(x >> 4, z >> 4)) return false;
        int flow = c.depth();
        SnowColumn n = columnBelow(level, x, z, c.y + flow + 2);
        // Anything built in the way at flow height takes the hit, even a single block (a chest, a low wall).
        if (n.baseY() - c.y >= 1 && !smashThrough(a, c, x, z, flow)) return false;
        if (!clearTrunks(a, c, x, z, flow)) return false;
        n = columnBelow(level, x, z, c.y + flow + 2);
        int rise = n.baseY() - c.y;
        if (rise > flow) return false; // a bank higher than the flow is deep: it turns aside
        if (rise > 0 && !c.pay(c.mass * 0.15f * rise)) return false; // runs up a step (lifting its weight)

        c.bx = x;
        c.bz = z;
        c.y = n.baseY();
        if (level.getFluidState(n.support()).is(net.minecraft.tags.FluidTags.WATER)) {
            plunge(a, c, n.support());
            return true;
        }
        // Scours the old snow it runs over: a fast flow digs deeper.
        int scoop = Math.min(n.depth(), 1 + (int) Math.sqrt(c.speed2()));
        if (scoop > 0) {
            int got = n.removeLayers(level, scoop);
            float k = c.mass / (c.mass + got); // the picked-up snow has to be brought up to speed
            c.vx *= k;
            c.vz *= k;
            c.mass += got;
            a.surf.remove(BlockPos.asLong(x, 0, z));
        }
        if (n.depth() - scoop <= 4) {
            List<BlockState> found = new ArrayList<>();
            Rubble.pickUp(level, x, z, found); // old debris scoured up again
            for (BlockState s : found) c.carry(s);
        }
        // Plants, fences and the like at flow level go down with it.
        for (int y = 0; y <= flow; y++) {
            BlockPos p = new BlockPos(x, c.y + y, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir() || SnowColumn.isSnow(s) || !s.getFluidState().isEmpty()) continue;
            if (s.is(BlockTags.LOGS)) continue;
            float cost = cost(level, p, s);
            if (cost >= 0 && c.pay(cost)) smash(level, c, p, s);
        }
        return true;
    }

    /** Breaks the blocks standing in the way at flow level. Returns true if the way is now clear. */
    private static boolean smashThrough(Avalanche a, Cell c, int x, int z, int flow) {
        ServerLevel level = a.level;
        boolean cleared = true;
        for (int y = 0; y <= flow + 1; y++) { // walls and low roofs, as high as the flow reaches
            BlockPos p = new BlockPos(x, c.y + y, z);
            BlockState s = level.getBlockState(p);
            if (SnowColumn.passable(s) || SnowColumn.isSnow(s) || !s.getFluidState().isEmpty()) continue;
            if (s.is(BlockTags.LOGS)) continue; // trunks: see clearTrunks
            if (s.is(SeasonTags.AVALANCHE_TERRAIN)) continue; // the mountain itself: the flow runs up it or turns aside
            float cost = cost(level, p, s);
            if (cost >= 0 && c.pay(cost)) smash(level, c, p, s);
            else cleared = false;
        }
        return cleared;
    }

    /** A trunk in the way: a big enough cell snaps the tree and carries it off, otherwise it's stopped. */
    private static boolean clearTrunks(Avalanche a, Cell c, int x, int z, int flow) {
        ServerLevel level = a.level;
        for (int y = 0; y <= flow; y++) {
            BlockPos p = new BlockPos(x, c.y + y, z);
            if (!level.getBlockState(p).is(BlockTags.LOGS)) continue;
            DestructionMode mode = SeasonsConfig.get().snowDestruction;
            if (mode == DestructionMode.OFF) return false;
            boolean tree = WoodRot.livingTree(level, p);
            // Log walls of cabins break like other wooden blocks; a living tree takes the full force.
            float cost = tree ? SeasonsConfig.get().avalancheTreeForce : 2f + 8f * level.getBlockState(p).getBlock().getExplosionResistance();
            if (!c.pay(cost)) return false;
            if (tree) snapTree(level, c, p);
            else smash(level, c, p, level.getBlockState(p));
        }
        return true;
    }

    /**
     * Energy (mass x speed squared) it takes to break a block, or -1 if it never breaks under
     * the current destruction setting.
     */
    private static float cost(ServerLevel level, BlockPos p, BlockState s) {
        if (s.getDestroySpeed(level, p) < 0) return -1;
        if (s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES)) return 0.5f;
        DestructionMode mode = SeasonsConfig.get().snowDestruction;
        if (mode == DestructionMode.OFF) return -1;
        float resistance = s.getBlock().getExplosionResistance();
        if (resistance >= 100f) return -1; // obsidian and the like
        boolean full = mode == DestructionMode.FULL_COLLAPSE;
        if (level.getBlockEntity(p) != null && !full) return -1;
        if (resistance >= HARD_RESISTANCE && !full) return -1; // stone walls and snow sheds hold
        float cost = 2f + resistance * 8f;
        return s.is(SeasonTags.SNOW_FRAGILE) ? cost * 0.5f : cost;
    }

    /**
     * Knocks a block out. Plants and glass just go; building blocks are torn loose and carried
     * along as debris, and whatever they were holding up is checked for collapse.
     */
    private static void smash(ServerLevel level, Cell c, BlockPos p, BlockState s) {
        boolean flimsy = s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES) || s.getCollisionShape(level, p).isEmpty();
        BlockState debris = flimsy || !SeasonsConfig.get().avalancheRubble || level.getBlockEntity(p) != null ? null : Rubble.debrisOf(s);
        if (debris != null) {
            level.levelEvent(2001, p, Block.getId(s));
            level.setBlock(p, s.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
            c.carry(debris);
        } else {
            level.destroyBlock(p, level.getBlockEntity(p) != null); // containers spill what's in them
        }
        if (!flimsy) Collapse.queue(p);
    }

    /**
     * Snaps a tree at snow level: the trunk and crown above go (logs carried off as debris, the
     * leaves shredded), the stump stays.
     */
    private static void snapTree(ServerLevel level, Cell c, BlockPos start) {
        int snapY = start.getY();
        java.util.ArrayDeque<BlockPos> q = new java.util.ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        List<BlockPos> logs = new ArrayList<>();
        q.add(start);
        seen.add(start.asLong());
        while (!q.isEmpty() && logs.size() < 64) {
            BlockPos p = q.poll();
            logs.add(p);
            for (int dx = -1; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos n = p.offset(dx, dy, dz);
                // A tree's crown spreads a few blocks; past that it's a log cabin or a neighbour's tree.
                if (Math.abs(n.getX() - start.getX()) > 5 || Math.abs(n.getZ() - start.getZ()) > 5) continue;
                if (n.getY() >= snapY && seen.add(n.asLong()) && level.getBlockState(n).is(BlockTags.LOGS)
                        && !builtOn(level, n)) q.add(n);
            }
        }
        boolean keep = SeasonsConfig.get().avalancheRubble;
        for (int i = 0; i < logs.size(); i++) {
            BlockPos p = logs.get(i);
            BlockState s = level.getBlockState(p);
            if (keep && i % 2 == 0) c.carry(s.getBlock().defaultBlockState());
            level.setBlock(p, s.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
        }
        for (BlockPos p : logs) {
            for (BlockPos n : BlockPos.betweenClosed(p.offset(-2, -1, -2), p.offset(2, 2, 2))) {
                BlockState ns = level.getBlockState(n);
                if (ns.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock
                        && !ns.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) {
                    level.setBlock(n, ns.getFluidState().createLegacyBlock(), Block.UPDATE_CLIENTS);
                }
            }
        }
        level.playSound(null, start, com.mcseasons.ModSounds.WOOD_BREAK, SoundSource.BLOCKS, 3f, 0.5f);
        level.playSound(null, start, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 2f, 0.6f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SPRUCE_LEAVES.defaultBlockState()),
                start.getX() + 0.5, start.getY() + 2, start.getZ() + 0.5, 60, 1.5, 2, 1.5, 0.2);
    }

    /** A log touching planks, glass, stone and the like is part of a building, not a tree. */
    private static boolean builtOn(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.relative(d);
            BlockState s = level.getBlockState(n);
            if (s.isAir() || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || SnowColumn.isSnow(s)) continue;
            if (Collapse.structural(level, n, s)) return true;
        }
        return false;
    }

    /** Cells that end up in the same column join: masses add, momentum is conserved. */
    private static void merge(Avalanche a) {
        Long2ObjectOpenHashMap<Cell> at = new Long2ObjectOpenHashMap<>();
        Iterator<Cell> it = a.cells.iterator();
        while (it.hasNext()) {
            Cell c = it.next();
            long k = BlockPos.asLong(c.bx, 0, c.bz);
            Cell o = at.get(k);
            if (o == null) {
                at.put(k, c);
                continue;
            }
            float m = o.mass + c.mass;
            o.vx = (o.vx * o.mass + c.vx * c.mass) / m;
            o.vz = (o.vz * o.mass + c.vz * c.mass) / m;
            o.x = (o.x * o.mass + c.x * c.mass) / m;
            o.z = (o.z * o.mass + c.z * c.mass) / m;
            o.x = Math.max(o.bx, Math.min(o.bx + 0.999f, o.x));
            o.z = Math.max(o.bz, Math.min(o.bz + 0.999f, o.z));
            o.mass = m;
            o.y = Math.max(o.y, c.y);
            if (c.debris != null) for (BlockState s : c.debris) o.carry(s);
            it.remove();
        }
    }

    /** Whatever is caught in the flow is knocked down and swept along. */
    private static void hitEntities(Avalanche a) {
        if (a.cells.isEmpty()) return;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        Long2ObjectOpenHashMap<Cell> at = new Long2ObjectOpenHashMap<>();
        for (Cell c : a.cells) {
            minX = Math.min(minX, c.bx); maxX = Math.max(maxX, c.bx);
            minZ = Math.min(minZ, c.bz); maxZ = Math.max(maxZ, c.bz);
            minY = Math.min(minY, c.y); maxY = Math.max(maxY, c.y);
            at.put(BlockPos.asLong(c.bx, 0, c.bz), c);
        }
        AABB box = new AABB(minX, minY, minZ, maxX + 1, maxY + 4, maxZ + 1);
        for (LivingEntity e : a.level.getEntitiesOfClass(LivingEntity.class, box)) {
            Cell c = at.get(BlockPos.asLong(e.getBlockX(), 0, e.getBlockZ()));
            if (c == null || e.getY() > c.y + 3 || e.getY() < c.y - 1) continue;
            float v = (float) Math.sqrt(c.speed2());
            float force = c.mass * v;
            e.hurt(a.level.damageSources().fallingBlock(null), Math.min(14f, 1f + force / 8f));
            double push = Math.min(1.8, 0.2 + force * 0.03);
            e.push(c.vx / Math.max(0.01f, v) * push, 0.3, c.vz / Math.max(0.01f, v) * push);
            e.needsSync = true;
        }
    }

    private static void effects(Avalanche a) {
        ServerLevel level = a.level;
        BlockParticleOption snow = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState());
        int i = 0;
        long sx = 0, sy = 0, sz = 0;
        for (Cell c : a.cells) {
            sx += c.bx; sy += c.y; sz += c.bz;
            if (((i++ + a.steps) & 1) != 0) continue;
            float v = (float) Math.sqrt(c.speed2());
            double h = Math.min(2.5, 0.3 + c.mass / 24.0); // the flow's thickness
            level.sendParticles(snow, c.x, c.y + h * 0.5, c.z, Math.min(10, 2 + (int) (c.mass / 6)), 0.5, h * 0.4, 0.5, 0.15);
            if (v > 2f) level.sendParticles(ParticleTypes.SNOWFLAKE, c.x, c.y + h + 0.5, c.z, 3, 0.8, 0.8, 0.8, 0.08); // powder cloud
        }
        if (a.steps % 5 == 0 && !a.cells.isEmpty()) {
            int n = a.cells.size();
            BlockPos mid = new BlockPos((int) (sx / n), (int) (sy / n), (int) (sz / n));
            level.playSound(null, mid, com.mcseasons.ModSounds.POWDER_SNOW_BREAK, SoundSource.BLOCKS, 6f, 0.3f);
        }
    }

    /**
     * The flow runs into a lake or river: the snow churns into slush and melts into the water
     * (with the water simulation on, the water rises by what it held), and what it carried sinks.
     */
    private static void plunge(Avalanche a, Cell c, BlockPos surface) {
        ServerLevel level = a.level;
        level.sendParticles(ParticleTypes.SPLASH, c.x, surface.getY() + 1.0, c.z, 20 + (int) Math.min(60, c.mass), 1.0, 0.4, 1.0, 0.2);
        level.sendParticles(ParticleTypes.SNOWFLAKE, c.x, surface.getY() + 1.2, c.z, 10, 1.0, 0.5, 1.0, 0.05);
        level.playSound(null, surface, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 2f, 0.6f);
        if (WaterSim.enabled()) {
            WaterSim.addWater(level, c.bx, surface.getY() + 1, c.bz, c.mass * SeasonsConfig.get().meltwaterPerLayer);
        }
        if (c.debris != null && !c.debris.isEmpty()) Rubble.sink(level, c.bx, c.bz, c.dir(), c.debris);
        c.mass = 0f;
    }

    /** A cell comes to rest: its snow runs out into a cone and the wreckage is buried in it. */
    private static void deposit(Avalanche a, Cell c) {
        ServerLevel level = a.level;
        if (!level.hasChunk(c.bx >> 4, c.bz >> 4)) return;
        Direction dir = c.dir();
        if (c.mass >= 1f) SnowSystem.spill(level, c.bx, c.bz, Math.round(c.mass), dir, level.getRandom());
        if (c.debris != null && !c.debris.isEmpty()) Rubble.bury(level, c.bx, c.bz, dir, c.debris);
    }

    /** The top of the natural ground under whatever is built or grown on it, looking down from {@code y}. */
    private static int groundBelow(ServerLevel level, int x, int z, int y) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        int minY = Math.max(level.getMinY(), y - 24);
        while (y > minY) {
            BlockState s = level.getBlockState(m.setY(y));
            if (s.is(SeasonTags.AVALANCHE_TERRAIN) && !SnowColumn.isSnow(s)) return y + 1;
            y--;
        }
        return y + 1;
    }

    /** Like {@link SnowColumn#of} but looking down from {@code startY}, ignoring anything higher (roofs of snow sheds stay "below"). */
    static SnowColumn columnBelow(ServerLevel level, int x, int z, int startY) {
        int y = Math.min(startY, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
        int minY = level.getMinY();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        BlockState s = level.getBlockState(m);
        while (y > minY && !SnowColumn.isSnow(s) && SnowColumn.passable(s)) {
            m.setY(--y);
            s = level.getBlockState(m);
        }
        int depth = 0, top = -1;
        if (SnowColumn.isSnow(s)) {
            top = y;
            while (y > minY && SnowColumn.isSnow(s)) {
                depth += SnowColumn.layersOf(s);
                m.setY(--y);
                s = level.getBlockState(m);
            }
        }
        return new SnowColumn(x, z, top, depth, new BlockPos(x, y, z), y + 1);
    }
}
