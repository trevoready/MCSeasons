package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Wood that stands in water rots. Each wet face speeds it up; flood water (rivers over their
 * banks, meltwater ponds) soaks in faster than a lake lapping at a jetty, warmth speeds it and
 * frost all but stops it. Planks and everything made from them rot about three times faster
 * than whole logs; living trees don't rot. Fully rotted planks and logs turn into rotten wood,
 * which is weak (it breaks under a snow load and carries little span) and crumbles away if it
 * stays wet; slabs, stairs, fences and doors simply crumble. Whatever a crumbled block held up
 * is then checked by {@link Collapse}.
 *
 * <p>It takes years: about three for a plank with one face in flood water, a year soaked
 * through, a decade where a lake laps at it. Only wood players placed rots; the world's own
 * docks, huts and shipwrecks are spared.</p>
 */
public final class WoodRot {
    private WoodRot() {}

    private static final int SCAN_DEPTH = 20;
    private static final int MAX_TRACKED = 50000;
    /** Years for a plank with one face in flood water, at mild temperatures, to rot through. */
    private static final float PLANK_YEARS = 3f;

    /** Called from the column simulation. */
    public static void columnTick(ServerLevel level, int x, int z, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.woodRot || cfg.woodRotRate <= 0) return;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        int bottom = Math.max(level.getMinY(), top - SCAN_DEPTH);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, top, z);
        SeasonState st = null;
        for (int y = top; y >= bottom; y--) {
            m.setY(y);
            BlockState s = level.getBlockState(m);
            boolean rotten = s.is(ModBlocks.ROTTEN_WOOD);
            if (!rotten && (!s.is(SeasonTags.ROTS) || s.is(SeasonTags.TREATED))) continue;
            if (st == null) st = SeasonState.get(level.getServer());
            if (!rotten && st.treated.contains(m.asLong())) continue; // brushed with preservative
            if (!rotten && !st.placedWood.contains(m.asLong())) continue; // the world's own wood is spared
            float wet = wetness(level, m.immutable(), s, st);
            if (wet <= 0) continue;
            if (!rotten && s.is(BlockTags.LOGS) && livingTree(level, m.immutable())) continue;
            rot(level, m.immutable(), s, wet, st, r);
        }
    }

    /** 0 = dry. Each face against water counts, flood water double; waterlogged blocks are soaked through. */
    static float wetness(ServerLevel level, BlockPos p, BlockState s, SeasonState st) {
        float w = 0;
        if (s.getFluidState().is(FluidTags.WATER)) w += 2f; // waterlogged stairs, slabs, fences
        for (Direction d : Direction.values()) {
            BlockPos n = p.relative(d);
            BlockState ns = level.getBlockState(n);
            if (!ns.getFluidState().is(FluidTags.WATER)) continue;
            long l = n.asLong();
            boolean flood = st.flooded.contains(l) || st.runoff.contains(l) || st.streams.contains(l)
                    || !ns.getFluidState().isSource(); // running water: floods pouring through
            w += flood ? 1f : 0.3f;
        }
        return w;
    }

    private static void rot(ServerLevel level, BlockPos p, BlockState s, float wet, SeasonState st, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        boolean rotten = s.is(ModBlocks.ROTTEN_WOOD);
        float material = rotten ? 1.5f : s.is(BlockTags.LOGS) ? 0.33f : 1f;
        float temp = switch (SeasonClock.season()) {
            case SUMMER -> 1.3f;
            case SPRING, AUTUMN -> 1f;
            case WINTER -> 0.4f;
        };
        if (level.getBiome(p).value().coldEnoughToSnow(p, level.getSeaLevel())) temp = 0.1f; // frozen: next to nothing
        // A column is visited every 256 / columnsPerChunkPerTick ticks on average: rot per visit is
        // that share of the years it takes. Soaked through (wet 3) is three times a single face.
        float yearTicks = 4f * Math.max(1, cfg.daysPerSeason) * 24000f;
        float perVisit = 256f / (Math.max(0.01f, cfg.columnsPerChunkPerTick) * yearTicks);
        float add = perVisit / PLANK_YEARS * cfg.woodRotRate * material * temp * Math.min(3f, wet);
        long key = p.asLong();
        if (!st.rot.containsKey(key) && st.rot.size() >= MAX_TRACKED) return;
        float v = st.rot.get(key) + add;
        st.setDirty();
        if (v > 0.5f && r.nextInt(3) == 0) {
            level.sendParticles(ParticleTypes.MYCELIUM, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0);
        }
        if (v < 1f) {
            st.rot.put(key, v);
            return;
        }
        st.rot.remove(key);
        st.placedWood.remove(key);
        if (!rotten && (s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(net.minecraft.world.level.block.Blocks.BAMBOO_MOSAIC)
                || s.is(net.minecraft.world.level.block.Blocks.BAMBOO_BLOCK))) {
            level.setBlock(p, ModBlocks.ROTTEN_WOOD.defaultBlockState(), Block.UPDATE_ALL);
            level.playSound(null, p, com.mcseasons.ModSounds.ROOTED_DIRT_BREAK, SoundSource.BLOCKS, 0.8f, 0.6f);
            return;
        }
        crumble(level, p, s);
    }

    /** Rotted through: it falls apart, and anything it held up is checked. */
    public static void crumble(ServerLevel level, BlockPos p, BlockState s) {
        level.levelEvent(2001, p, Block.getId(s));
        level.playSound(null, p, com.mcseasons.ModSounds.ROOTED_DIRT_BREAK, SoundSource.BLOCKS, 1f, 0.5f);
        level.setBlock(p, s.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
        SeasonState.get(level.getServer()).rot.remove(p.asLong());
        Collapse.queue(p);
    }

    /** A trunk still crowned with natural leaves: a tree standing in a swamp, not a log wall. */
    public static boolean livingTree(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        BlockPos.MutableBlockPos m = p.mutable();
        for (int i = 0; i < 16; i++) {
            m.move(Direction.UP);
            BlockState s = level.getBlockState(m);
            if (s.is(BlockTags.LOGS)) continue;
            if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) return true;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockState n = level.getBlockState(m.below().relative(d));
                if (n.getBlock() instanceof LeavesBlock && !n.getValue(LeavesBlock.PERSISTENT)) return true;
            }
            return false;
        }
        return false;
    }

    /** Forget rot on blocks that have been replaced. */
    private static int treatedCursor, rotCursor, placedCursor;

    public static void validate(ServerLevel level) {
        SeasonState st = SeasonState.get(level.getServer());
        // Treated wood that has been broken or replaced forgets its treatment.
        // Each pass checks the next 2000 entries, so big worlds get all of theirs looked at in turn.
        var ti = st.treated.iterator();
        if (!st.treated.isEmpty()) {
            treatedCursor %= st.treated.size();
            ti.skip(treatedCursor);
            treatedCursor += 2000;
        }
        int tc = 0;
        while (ti.hasNext() && tc++ < 2000) {
            BlockPos p = BlockPos.of(ti.nextLong());
            if (level.isLoaded(p) && !level.getBlockState(p).is(SeasonTags.ROTS)) {
                ti.remove();
                st.setDirty();
            }
        }
        // Placed wood that has since been broken: forget it.
        var pi = st.placedWood.iterator();
        if (!st.placedWood.isEmpty()) {
            placedCursor %= st.placedWood.size();
            pi.skip(placedCursor);
            placedCursor += 2000;
        }
        int pc = 0;
        while (pi.hasNext() && pc++ < 2000) {
            BlockPos p = BlockPos.of(pi.nextLong());
            if (level.isLoaded(p) && !level.getBlockState(p).is(SeasonTags.ROTS)) {
                pi.remove();
                st.setDirty();
            }
        }
        if (st.rot.isEmpty()) return;
        var it = st.rot.long2FloatEntrySet().fastIterator();
        rotCursor %= st.rot.size();
        it.skip(rotCursor);
        rotCursor += 2000;
        int checked = 0;
        while (it.hasNext() && checked++ < 2000) {
            BlockPos p = BlockPos.of(it.next().getLongKey());
            if (!level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (!s.is(SeasonTags.ROTS) && !s.is(ModBlocks.ROTTEN_WOOD)) {
                it.remove();
                st.setDirty();
            }
        }
    }

    public static String stats(ServerLevel level) {
        SeasonState st = SeasonState.get(level.getServer());
        int soft = 0;
        for (float v : st.rot.values()) if (v >= 0.5f) soft++;
        return String.format("Wood rot: %d soaked blocks (%d over half rotted); avalanche rubble buried in %d columns",
                st.rot.size(), soft, st.rubble.size());
    }
}
