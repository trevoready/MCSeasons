package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * Snow load on roofs.
 * <ul>
 * <li>WEAK_BLOCKS: glass and placed leaves break once a full roof load (8 layers) sits on them.</li>
 * <li>FULL_COLLAPSE: capacity depends on material and on how far the block is from a wall or pillar
 *     below it. A wide wooden roof fails at 8 layers; collapses spread to neighbouring roof blocks.</li>
 * </ul>
 */
public final class StructureLoad {
    private StructureLoad() {}

    private enum Strength { FRAGILE, WEAK, STRONG }

    private record Pending(ServerLevel level, BlockPos pos) {}

    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();
    private static final Set<Long> QUEUED = new HashSet<>();

    public static void clear() {
        PENDING.clear();
        QUEUED.clear();
    }

    public static void check(ServerLevel level, SnowColumn c) {
        if (c.depth() <= 0) return;
        DestructionMode mode = SeasonsConfig.get().snowDestruction;
        if (mode == DestructionMode.OFF) return;
        BlockPos pos = c.support();
        BlockState s = level.getBlockState(pos);
        if (s.isAir() || s.getDestroySpeed(level, pos) < 0 || level.getBlockEntity(pos) != null) return;
        Strength str = classify(s);
        int cap = SeasonsConfig.get().roofCapacityLayers;
        int load = c.depth();

        if (mode == DestructionMode.WEAK_BLOCKS) {
            if (str == Strength.FRAGILE && load >= cap) collapse(level, pos, s, false);
            return;
        }
        if (str == Strength.STRONG && s.is(SeasonTags.AVALANCHE_TERRAIN)) return; // ground, not a roof
        int span = spanToSupport(level, pos, 6);
        int capacity = switch (str) {
            case FRAGILE -> cap;
            case WEAK -> span <= 0 ? cap * 3 : span == 1 ? cap * 2 : cap;
            case STRONG -> span <= 0 ? Integer.MAX_VALUE : span <= 2 ? cap * 4 : cap * 3;
        };
        if (load >= capacity) collapse(level, pos, s, str != Strength.FRAGILE);
    }

    private static Strength classify(BlockState s) {
        if (s.is(SeasonTags.SNOW_FRAGILE)) {
            // Only leaves someone placed; trees shrug off snow.
            if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) return Strength.STRONG;
            return Strength.FRAGILE;
        }
        if (s.is(SeasonTags.SNOW_WEAK)) return Strength.WEAK;
        return Strength.STRONG;
    }

    /** Horizontal distance (through roof blocks) to the nearest block that has something solid under it. */
    private static int spanToSupport(ServerLevel level, BlockPos start, int max) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        queue.add(start);
        seen.add(start.asLong());
        int dist = 0;
        while (!queue.isEmpty() && dist <= max) {
            int n = queue.size();
            for (int i = 0; i < n; i++) {
                BlockPos p = queue.poll();
                BlockPos below = p.below();
                if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return dist;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos q = p.relative(d);
                    if (!seen.add(q.asLong()) || !level.isLoaded(q)) continue;
                    BlockState qs = level.getBlockState(q);
                    if (!qs.isAir() && qs.isSolid()) queue.add(q);
                }
            }
            dist++;
        }
        return max + 1;
    }

    private static void collapse(ServerLevel level, BlockPos pos, BlockState state, boolean falls) {
        level.playSound(null, pos, falls ? SoundEvents.WOOD_BREAK : SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.5f, 0.6f);
        if (falls) {
            FallingBlockEntity fb = FallingBlockEntity.fall(level, pos, state);
            fb.setHurtsEntities(2f, 40);
        } else {
            level.destroyBlock(pos, true);
        }
        // Snow on top comes down with it.
        BlockPos p = pos.above();
        while (SnowColumn.isSnow(level.getBlockState(p))) {
            FallingBlockEntity.fall(level, p, level.getBlockState(p));
            p = p.above();
        }
        if (falls) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = pos.relative(d);
                if (QUEUED.add(q.asLong())) PENDING.add(new Pending(level, q));
            }
        }
    }

    /** Progressive collapse: a few neighbouring roof blocks are re-checked each tick. */
    public static void tickPending() {
        for (int i = 0; i < 4 && !PENDING.isEmpty(); i++) {
            Pending p = PENDING.poll();
            QUEUED.remove(p.pos().asLong());
            if (!p.level().isLoaded(p.pos())) continue;
            SnowColumn c = SnowColumn.of(p.level(), p.pos().getX(), p.pos().getZ());
            if (c.support().equals(p.pos())) check(p.level(), c);
        }
    }
}
