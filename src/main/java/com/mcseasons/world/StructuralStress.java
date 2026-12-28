package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonState;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Building stress. When a player places or breaks a block, the structure around it is checked
 * with the same load paths {@link Collapse} uses (straight up a wall or pillar is free, every
 * block of horizontal span costs one, each material carries only so much span). If part of it
 * is now past its limit, it doesn't fall at once: it creaks, sheds dust and visibly cracks, and
 * the further past the limit, the faster. Prop it up in time (a pillar, a wall, a shorter
 * span) and it settles; otherwise the whole overhang, from its last support outward, comes down.
 * <p>
 * Trees count as ground: the world's own logs hold builds up and never fall themselves.
 */
public final class StructuralStress {
    private StructuralStress() {}

    private static final int COMPONENT_LIMIT = 4096;
    private static final int MAX_CRACKS = 96;
    private static final int MIN_GRACE_TICKS = 60;
    private static final int RECHECK_TICKS = 10;
    /** Unreachable from any ground at all: as bad as it gets. */
    private static final int NO_SUPPORT = 99;

    private static final SoundEvent WOOD_CREAK = vanilla("block.wood.hit");
    private static final SoundEvent WOOD_CRACK = vanilla("entity.zombie.attack_wooden_door");
    private static final SoundEvent STONE_CREAK = vanilla("block.stone.hit");
    private static final SoundEvent STONE_CRACK = vanilla("block.gravel.break");
    private static final SoundEvent GLASS_CREAK = vanilla("block.glass.hit");

    private record Trigger(ServerLevel level, BlockPos pos) {}

    /** The part of a structure that is past its limit and what comes down with it. */
    private record Overhang(LongOpenHashSet falls, LongArrayList overloaded, int excess) {}

    private static final class Site {
        final ServerLevel level;
        final BlockPos origin;
        Overhang overhang;
        float progress;
        int nextSound = 5;
        int age;
        /** Crack stage shown at each block, so only changes go out. */
        final Long2IntOpenHashMap shown = new Long2IntOpenHashMap();

        Site(ServerLevel level, BlockPos origin, Overhang overhang) {
            this.level = level;
            this.origin = origin;
            this.overhang = overhang;
        }
    }

    private static final ArrayDeque<Trigger> TRIGGERS = new ArrayDeque<>();
    private static final LongOpenHashSet TRIGGERED = new LongOpenHashSet();
    private static final List<Site> SITES = new ArrayList<>();

    public static void clear() {
        TRIGGERS.clear();
        TRIGGERED.clear();
        SITES.clear();
    }

    /** A player placed {@code state} at {@code pos}: terrain blocks they place are building material. */
    public static void placed(ServerLevel level, BlockPos pos, BlockState state, Player player) {
        if (level.dimension() == Level.OVERWORLD && Runoff.natural(state)
                && !(state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock)) SeasonState.get(level.getServer()).markPlacedTerrain(pos);
        if (solid(level, pos, state)) changed(level, pos, player); // torches and carpets weigh nothing here
    }

    /** A player broke {@code state} at {@code pos}. */
    public static void broken(ServerLevel level, BlockPos pos, BlockState state, Player player) {
        if (level.dimension() == Level.OVERWORLD) SeasonState.get(level.getServer()).unmarkPlacedTerrain(pos);
        if (solid(level, pos, state)) changed(level, pos, player); // grass and torches held nothing up
    }

    private static boolean solid(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
    }

    private static void changed(ServerLevel level, BlockPos pos, Player player) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.buildingStress) return;
        if (player != null && (player.isSpectator() || player.isCreative() && !cfg.buildingStressInCreative)) return;
        if (TRIGGERS.size() < 256 && TRIGGERED.add(pos.asLong())) TRIGGERS.add(new Trigger(level, pos.immutable()));
    }

    public static void tick(MinecraftServer server) {
        if (!SeasonsConfig.get().buildingStress) {
            if (!SITES.isEmpty()) {
                for (Site s : SITES) clearCracks(s);
                SITES.clear();
            }
            TRIGGERS.clear();
            TRIGGERED.clear();
            return;
        }
        for (int i = 0; i < 4 && !TRIGGERS.isEmpty(); i++) {
            Trigger t = TRIGGERS.poll();
            TRIGGERED.remove(t.pos().asLong());
            if (t.level().isLoaded(t.pos())) start(t.level(), t.pos());
        }
        for (Iterator<Site> it = SITES.iterator(); it.hasNext(); ) {
            Site s = it.next();
            if (!step(s)) {
                clearCracks(s);
                it.remove();
            }
        }
    }

    private static void start(ServerLevel level, BlockPos pos) {
        Overhang o = analyze(level, List.of(pos));
        if (o == null) return;
        for (Site s : SITES) {
            if (s.level == level && intersects(s.overhang.falls(), o.falls())) {
                s.overhang = o; // grew (or changed): same timer, new load
                return;
            }
        }
        SITES.add(new Site(level, pos, o));
    }

    /** Advances one site by a tick. Returns false when it is done (relieved or fallen). */
    private static boolean step(Site s) {
        ServerLevel level = s.level;
        s.age++;
        if (s.age % RECHECK_TICKS == 0) {
            List<BlockPos> seeds = new ArrayList<>(2);
            seeds.add(s.origin);
            if (!s.overhang.overloaded().isEmpty()) seeds.add(BlockPos.of(s.overhang.overloaded().getLong(0)));
            if (!level.isLoaded(s.origin)) return false;
            Overhang o = analyze(level, seeds);
            if (o == null) {
                settle(s);
                return false;
            }
            // Blocks that stopped being part of it lose their cracks.
            for (var it = s.shown.long2IntEntrySet().iterator(); it.hasNext(); ) {
                long l = it.next().getLongKey();
                if (!o.falls().contains(l)) {
                    level.destroyBlockProgress(crackId(l), BlockPos.of(l), -1);
                    it.remove();
                }
            }
            s.overhang = o;
        }

        int grace = Math.max(MIN_GRACE_TICKS, Math.round(SeasonsConfig.get().stressGraceSeconds * 20f / s.overhang.excess()));
        s.progress += 1f / grace;
        if (s.progress >= 1f) {
            bringDown(s);
            return false;
        }
        showCracks(s);
        if (--s.nextSound <= 0) groan(s);
        return true;
    }

    // ------------------------------------------------------------------ analysis

    /**
     * Load paths through the structure touching {@code seeds}. Returns the overhang that is past its
     * limit (and what would come down with it), or null if everything near the seeds holds.
     */
    private static Overhang analyze(ServerLevel level, List<BlockPos> seeds) {
        LongOpenHashSet comp = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        LongOpenHashSet near = new LongOpenHashSet();
        for (BlockPos seed : seeds) {
            near.add(seed.asLong());
            if (structural(level, seed) && comp.add(seed.asLong())) queue.add(seed);
            for (Direction d : Direction.values()) {
                BlockPos n = seed.relative(d);
                near.add(n.asLong());
                if (structural(level, n) && comp.add(n.asLong())) queue.add(n);
            }
        }
        if (queue.isEmpty()) return null;
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                long nl = n.asLong();
                if (comp.contains(nl) || !level.isLoaded(n) || !structural(level, n)) continue;
                comp.add(nl);
                if (comp.size() > COMPONENT_LIMIT) return null; // part of something huge: assume it holds
                queue.add(n);
            }
        }

        LongOpenHashSet ground = new LongOpenHashSet();
        for (long l : comp) if (grounded(level, BlockPos.of(l), comp)) ground.add(l);
        Long2LongOpenHashMap parent = new Long2LongOpenHashMap();
        Long2IntOpenHashMap capped = paths(level, comp, ground, true, null);
        Long2IntOpenHashMap free = paths(level, comp, ground, false, parent);

        // The part of the structure off its supports that touches the change: only it is judged,
        // so building on an old house doesn't bring down some far wing of it.
        LongOpenHashSet region = new LongOpenHashSet();
        ArrayDeque<Long> rq = new ArrayDeque<>();
        for (long l : near) {
            if (comp.contains(l) && capped.get(l) != 0 && region.add(l)) rq.add(l);
        }
        while (!rq.isEmpty()) {
            BlockPos p = BlockPos.of(rq.poll());
            for (Direction d : Direction.values()) {
                long nl = p.relative(d).asLong();
                if (comp.contains(nl) && capped.get(nl) != 0 && region.add(nl)) rq.add(nl);
            }
        }
        LongArrayList overloaded = new LongArrayList();
        int excess = 1;
        for (long l : region) {
            if (capped.containsKey(l)) continue;
            overloaded.add(l);
            int over = free.containsKey(l) ? free.get(l) - span(level.getBlockState(BlockPos.of(l))) : NO_SUPPORT;
            excess = Math.max(excess, over);
        }
        if (overloaded.isEmpty()) return null;

        // What comes down: each overloaded block's whole arm back to the support it hangs from,
        // and everything that hangs from those blocks in turn.
        LongOpenHashSet falls = new LongOpenHashSet();
        for (long l : overloaded) {
            long cur = l;
            while (falls.add(cur) && parent.containsKey(cur)) {
                long up = parent.get(cur);
                if (free.get(up) == 0) break; // the support itself stays
                cur = up;
            }
        }
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<LongArrayList> children = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        for (var e : parent.long2LongEntrySet()) children.computeIfAbsent(e.getLongValue(), k -> new LongArrayList()).add(e.getLongKey());
        ArrayDeque<Long> hang = new ArrayDeque<>(falls);
        while (!hang.isEmpty()) {
            LongArrayList kids = children.get((long) hang.poll());
            if (kids != null) for (long k : kids) if (falls.add(k)) hang.add(k);
        }
        return new Overhang(falls, overloaded, Math.min(excess, NO_SUPPORT));
    }

    /** 0-1 breadth-first search on span cost from the ground. With {@code capped}, no block goes past its own span. */
    private static Long2IntOpenHashMap paths(ServerLevel level, LongOpenHashSet comp, LongOpenHashSet ground,
                                             boolean capped, Long2LongOpenHashMap parent) {
        Long2IntOpenHashMap dist = new Long2IntOpenHashMap();
        dist.defaultReturnValue(Integer.MAX_VALUE);
        ArrayDeque<Long> dq = new ArrayDeque<>();
        for (long l : ground) {
            dist.put(l, 0);
            dq.add(l);
        }
        while (!dq.isEmpty()) {
            long l = dq.pollFirst();
            BlockPos p = BlockPos.of(l);
            int d = dist.get(l);
            boolean rotten = level.getBlockState(p).is(com.mcseasons.block.ModBlocks.ROTTEN_WOOD);
            for (Direction dir : Direction.values()) {
                long nl = p.relative(dir).asLong();
                if (!comp.contains(nl)) continue;
                int cost = dir == Direction.UP ? (rotten ? 1 : 0) : 1;
                int nd = d + cost;
                if (nd >= dist.get(nl)) continue;
                if (capped && nd > span(level.getBlockState(BlockPos.of(nl)))) continue;
                dist.put(nl, nd);
                if (parent != null) parent.put(nl, l);
                if (cost == 0) dq.addFirst(nl);
                else dq.addLast(nl);
            }
        }
        return dist;
    }

    /** Built and load-bearing; the world's own trees are ground instead, and stone a player placed counts. */
    private static boolean structural(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (placedTerrain(level, p, s)) return !s.getCollisionShape(level, p).isEmpty();
        return Collapse.structural(level, p, s) && !tree(level, p, s);
    }

    private static boolean structural(ServerLevel level, BlockPos p, BlockState s) {
        return placedTerrain(level, p, s) || Collapse.structural(level, p, s);
    }

    /** Stone, dirt and the like that a player put there (only the overworld keeps track). */
    private static boolean placedTerrain(ServerLevel level, BlockPos p, BlockState s) {
        return level.dimension() == Level.OVERWORLD && Runoff.natural(s)
                && SeasonState.get(level.getServer()).placedTerrain.contains(p.asLong());
    }

    /** A log the world grew (not one a player placed). Only the overworld keeps track of placed wood. */
    private static boolean tree(ServerLevel level, BlockPos p, BlockState s) {
        if (!s.is(BlockTags.LOGS)) return false;
        if (level.dimension() != Level.OVERWORLD) return true;
        return !SeasonState.get(level.getServer()).placedWood.contains(p.asLong());
    }

    /** Standing on anything solid that isn't part of this structure, or built into a hillside or a tree. */
    private static boolean grounded(ServerLevel level, BlockPos p, LongOpenHashSet comp) {
        BlockPos b = p.below();
        if (!comp.contains(b.asLong())) {
            BlockState bs = level.getBlockState(b);
            if (!bs.isAir() && bs.getFluidState().isEmpty() && !bs.canBeReplaced() && !SnowColumn.isSnow(bs)) return true;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            if (comp.contains(n.asLong())) continue;
            BlockState ns = level.getBlockState(n);
            if (Runoff.natural(ns) && !placedTerrain(level, n, ns) || tree(level, n, ns)) return true;
        }
        return false;
    }

    static int span(BlockState s) {
        return Collapse.span(s);
    }

    // ------------------------------------------------------------------ effects

    private enum Material { WOOD, STONE, GLASS }

    private static Material material(BlockState s) {
        if (s.is(SeasonTags.SNOW_FRAGILE)) return Material.GLASS;
        if (s.is(SeasonTags.ROTS) || s.is(BlockTags.LOGS) || s.is(com.mcseasons.block.ModBlocks.ROTTEN_WOOD)) return Material.WOOD;
        return Material.STONE;
    }

    private static int crackId(long pos) {
        // Negative, so it never matches a real entity (the player who'd be left out of the packet).
        return -1 - (int) (it.unimi.dsi.fastutil.HashCommon.mix(pos) & 0x3FFF_FFFF);
    }

    private static void showCracks(Site s) {
        int stage = Math.min(9, (int) (s.progress * 10f));
        boolean refresh = s.age % 200 == 0; // clients forget cracks nobody touched for 20 s
        int n = 0;
        // Overloaded blocks crack first and hardest; the rest of the arm follows a little behind.
        for (long l : s.overhang.overloaded()) {
            if (n++ >= MAX_CRACKS) return;
            crack(s, l, stage, refresh);
        }
        int behind = Math.max(0, stage - 2);
        for (long l : s.overhang.falls()) {
            if (n >= MAX_CRACKS) return;
            if (s.overhang.overloaded().contains(l)) continue;
            n++;
            crack(s, l, behind, refresh);
        }
    }

    private static void crack(Site s, long l, int stage, boolean refresh) {
        if (!refresh && s.shown.containsKey(l) && s.shown.get(l) == stage) return;
        s.shown.put(l, stage);
        s.level.destroyBlockProgress(crackId(l), BlockPos.of(l), stage);
    }

    private static void clearCracks(Site s) {
        for (long l : s.shown.keySet()) s.level.destroyBlockProgress(crackId(l), BlockPos.of(l), -1);
        s.shown.clear();
    }

    /** Creaks and dust: slow and quiet at first, quick and loud just before it goes. */
    private static void groan(Site s) {
        ServerLevel level = s.level;
        RandomSource r = level.getRandom();
        LongArrayList over = s.overhang.overloaded();
        BlockPos p = BlockPos.of(over.getLong(r.nextInt(over.size())));
        BlockState state = level.getBlockState(p);
        float t = s.progress;
        s.nextSound = Math.max(3, Math.round(40 - 34 * t)) + r.nextInt(8);

        Material m = material(state);
        SoundEvent creak = switch (m) {
            case WOOD -> WOOD_CREAK;
            case STONE -> STONE_CREAK;
            case GLASS -> GLASS_CREAK;
        };
        level.playSound(null, p, creak, SoundSource.BLOCKS, 0.6f + t, 0.45f + r.nextFloat() * 0.2f);
        if (t > 0.4f && r.nextFloat() < t) {
            SoundEvent crack = switch (m) {
                case WOOD -> WOOD_CRACK;
                case STONE -> STONE_CRACK;
                case GLASS -> net.minecraft.sounds.SoundEvents.GLASS_BREAK;
            };
            float vol = m == Material.GLASS ? 0.15f + 0.3f * t : 0.3f + 0.7f * t;
            level.playSound(null, p, crack, SoundSource.BLOCKS, vol, 0.5f + r.nextFloat() * 0.2f);
        }
        if (!state.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, state),
                    p.getX() + 0.5, p.getY() - 0.05, p.getZ() + 0.5, 2 + (int) (t * 8), 0.4, 0.0, 0.4, 0);
        }
    }

    private static void settle(Site s) {
        BlockPos p = s.origin;
        s.level.playSound(null, p, STONE_CREAK, SoundSource.BLOCKS, 0.4f, 0.8f);
    }

    private static void bringDown(Site s) {
        ServerLevel level = s.level;
        clearCracks(s);
        LongArrayList order = new LongArrayList(s.overhang.falls());
        order.sort((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
        int n = 0;
        BlockPos loudest = s.origin;
        boolean wood = false;
        for (long l : order) {
            BlockPos p = BlockPos.of(l);
            BlockState st = level.getBlockState(p);
            if (!structural(level, p, st)) continue;
            if (n == 0) {
                loudest = p;
                wood = material(st) == Material.WOOD;
            }
            Collapse.fall(level, p, st);
            if (level.dimension() == Level.OVERWORLD) SeasonState.get(level.getServer()).unmarkPlacedTerrain(p);
            n++;
        }
        if (n > 0) {
            level.playSound(null, loudest, wood ? net.minecraft.sounds.SoundEvents.WOOD_BREAK : STONE_CRACK, SoundSource.BLOCKS, 2f, 0.5f);
            level.playSound(null, loudest, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.5f, 1.6f);
        }
    }

    private static boolean intersects(LongOpenHashSet a, LongOpenHashSet b) {
        LongOpenHashSet small = a.size() < b.size() ? a : b, big = small == a ? b : a;
        for (long l : small) if (big.contains(l)) return true;
        return false;
    }

    private static SoundEvent vanilla(String id) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.withDefaultNamespace(id));
    }
}
