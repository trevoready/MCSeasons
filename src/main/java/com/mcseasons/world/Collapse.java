package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayDeque;

/**
 * Structural support. When something knocks out part of a building (wood rotting away, an
 * avalanche), the blocks around it are checked: every built block needs a load path down to
 * the ground. Going straight up a wall or pillar is free; every block of horizontal span costs
 * one, and each material only carries so much span (by default wood 6, logs 8, stone and brick 12,
 * rotten wood 2, glass 3; see the span settings). Whatever has no path any more falls. Spans only count with
 * FULL_COLLAPSE; in the other modes only parts left with no support at all come down.
 */
public final class Collapse {
    private Collapse() {}

    private static final int COMPONENT_LIMIT = 2048;
    private static final ArrayDeque<BlockPos> PENDING = new ArrayDeque<>();
    private static final LongOpenHashSet QUEUED = new LongOpenHashSet();

    public static void clear() {
        PENDING.clear();
        QUEUED.clear();
    }

    /** Something at {@code pos} was just removed: check what it held up (a couple of checks run each tick). */
    public static void queue(BlockPos pos) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.structuralCollapse || cfg.snowDestruction == DestructionMode.OFF) return;
        if (PENDING.size() < 512 && QUEUED.add(pos.asLong())) PENDING.add(pos.immutable());
    }

    public static void tick(ServerLevel level) {
        for (int i = 0; i < 2 && !PENDING.isEmpty(); i++) {
            BlockPos p = PENDING.poll();
            QUEUED.remove(p.asLong());
            if (level.isLoaded(p)) check(level, p);
        }
    }

    /** Returns how many blocks fell. */
    public static int check(ServerLevel level, BlockPos origin) {
        boolean spans = SeasonsConfig.get().snowDestruction == DestructionMode.FULL_COLLAPSE;
        // Gather the built structure touching the gap.
        LongOpenHashSet comp = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (Direction d : Direction.values()) {
            BlockPos n = origin.relative(d);
            if (structural(level, n, level.getBlockState(n)) && comp.add(n.asLong())) queue.add(n);
        }
        if (queue.isEmpty()) return 0;
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (comp.contains(n.asLong()) || !level.isLoaded(n)) continue;
                if (!structural(level, n, level.getBlockState(n))) continue;
                comp.add(n.asLong());
                if (comp.size() > COMPONENT_LIMIT) return 0; // part of something huge: assume it holds
                queue.add(n);
            }
        }

        // Load paths from the ground up (0-1 breadth-first search on span cost).
        Long2IntOpenHashMap dist = new Long2IntOpenHashMap();
        dist.defaultReturnValue(Integer.MAX_VALUE);
        ArrayDeque<Long> dq = new ArrayDeque<>();
        for (long l : comp) {
            BlockPos p = BlockPos.of(l);
            if (grounded(level, p, comp)) {
                dist.put(l, 0);
                dq.add(l);
            }
        }
        while (!dq.isEmpty()) {
            long l = dq.pollFirst();
            BlockPos p = BlockPos.of(l);
            int d = dist.get(l);
            BlockState s = level.getBlockState(p);
            boolean rotten = s.is(ModBlocks.ROTTEN_WOOD);
            for (Direction dir : Direction.values()) {
                BlockPos n = p.relative(dir);
                long nl = n.asLong();
                if (!comp.contains(nl)) continue;
                int cost = dir == Direction.UP ? (rotten ? 1 : 0) : 1;
                if (!spans && cost > 0 && dir != Direction.DOWN) cost = 0; // only "is it attached at all"
                int nd = d + cost;
                if (nd >= dist.get(nl)) continue;
                if (spans && nd > span(level.getBlockState(n))) continue;
                dist.put(nl, nd);
                if (cost == 0) dq.addFirst(nl);
                else dq.addLast(nl);
            }
        }

        LongArrayList falling = new LongArrayList();
        for (long l : comp) if (!dist.containsKey(l)) falling.add(l);
        if (falling.isEmpty()) return 0;
        falling.sort((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
        int n = 0;
        for (long l : falling) {
            BlockPos p = BlockPos.of(l);
            BlockState s = level.getBlockState(p);
            if (!structural(level, p, s)) continue;
            fall(level, p, s);
            n++;
        }
        if (n > 0) {
            level.playSound(null, origin, com.mcseasons.ModSounds.WOOD_BREAK, SoundSource.BLOCKS, 2f, 0.5f);
            level.playSound(null, origin, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.6f, 1.6f);
        }
        return n;
    }

    static void fall(ServerLevel level, BlockPos p, BlockState s) {
        boolean awkward = level.getBlockEntity(p) != null || s.getBlock() instanceof BedBlock
                || s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF);
        if (awkward) {
            level.destroyBlock(p, true); // chests spill, doors and beds break
            return;
        }
        FallingBlockEntity fb = FallingBlockEntity.fall(level, p, s);
        fb.setHurtsEntities(2f, 20);
        // Snow lying on it comes down too.
        SnowColumn.dropStack(level, p.getX(), p.getY() + 1, p.getZ());
    }

    /** Something built: not terrain, plants, snow, fluids, trees' leaves or things with no body (torches). */
    static boolean structural(ServerLevel level, BlockPos p, BlockState s) {
        if (s.isAir() || SnowColumn.isSnow(s) || s.canBeReplaced()) return false;
        if (s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return false;
        if (s.getDestroySpeed(level, p) < 0) return false; // bedrock and friends: ground
        if (Runoff.natural(s) || s.is(SeasonTags.SNOW_BURIES)) return false;
        if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) return false;
        return !s.getCollisionShape(level, p).isEmpty();
    }

    /** Standing on the ground (or anything solid that isn't part of this structure), or built into a hillside. */
    private static boolean grounded(ServerLevel level, BlockPos p, LongOpenHashSet comp) {
        BlockPos b = p.below();
        if (!comp.contains(b.asLong())) {
            BlockState bs = level.getBlockState(b);
            if (!bs.isAir() && bs.getFluidState().isEmpty() && !bs.canBeReplaced() && !SnowColumn.isSnow(bs)) return true;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            if (!comp.contains(n.asLong()) && Runoff.natural(level.getBlockState(n))) return true;
        }
        return false;
    }

    /** Horizontal span a block can carry from its nearest support. */
    static int span(BlockState s) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (s.is(ModBlocks.ROTTEN_WOOD)) return Math.min(2, cfg.spanWood);
        if (s.is(BlockTags.LOGS)) return cfg.spanLogs;
        if (s.is(SeasonTags.SNOW_FRAGILE)) return cfg.spanFragile;
        if (s.is(SeasonTags.ROTS) || s.is(SeasonTags.SNOW_WEAK)) return cfg.spanWood;
        if (s.getBlock().getExplosionResistance() >= 6f) return cfg.spanStone;
        return cfg.spanWood;
    }
}
