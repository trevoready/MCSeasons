package com.mcseasons.world;

import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Near-player water simulation: rivers and lakes rise after rain and snowmelt, drop in
 * droughts, small ponds dry out completely, and still water freezes from the shore inward.
 * Every change is recorded so it can be undone when conditions reverse.
 */
public final class WaterSystem {
    private WaterSystem() {}

    private static final int FILL_LIMIT = 400;
    /** Seasonal temperature below which open sea starts to freeze (fresh water freezes at 0.15). */
    private static final float SEA_FREEZE = -0.45f;

    public static void process(ServerLevel level, int x, int z, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockPos pos = new BlockPos(x, topY, z);
        BlockState s = level.getBlockState(pos);
        Holder<Biome> biome = level.getBiome(pos.above());
        boolean cold = biome.value().coldEnoughToSnow(pos.above());

        if (s.is(Blocks.ICE) || s.is(ModBlocks.THIN_ICE)) {
            if (!cold && s.is(Blocks.ICE) && SeasonClock.meltFactor(pos.getY()) > 0) { // lakes thaw from the valleys up
                float chance = SunUtil.isSunlit(level, pos.above()) ? 0.3f : 0.06f;
                if (r.nextFloat() < chance) level.setBlockAndUpdate(pos, ModBlocks.THIN_ICE.defaultBlockState()
                        .setValue(com.mcseasons.block.ThinIceBlock.AGE, 3));
            }
            return;
        }

        if (WaterSim.enabled()) {
            // Finite water: rain, evaporation and flow are the water simulation's job; ice is still ours.
            if (cold && cfg.ice && isSurfaceWater(level, pos)) tryFreeze(level, pos, biome, r);
            else WaterSim.visit(level, x, z, r);
            droughtFarmland(level, pos, cfg, r);
            return;
        }
        if (!cold && s.is(Blocks.WATER) && Runoff.dry(level, pos, r)) return; // meltwater ponds soak away
        if (isSurfaceWater(level, pos)) {
            if (cold && cfg.ice) {
                tryFreeze(level, pos, biome, r);
                return;
            }
            if (cfg.waterEnabled()) surface(level, pos, biome, r);
            return;
        }

        droughtFarmland(level, pos, cfg, r);
    }

    /** Drought dries out farmland that isn't next to water. */
    private static void droughtFarmland(ServerLevel level, BlockPos pos, SeasonsConfig cfg, RandomSource r) {
        if (cfg.waterEnabled() && SeasonClock.waterBalance < -0.5f && !level.isRaining()) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos p = pos.below(dy);
                BlockState fs = level.getBlockState(p);
                if (fs.getBlock() instanceof FarmBlock && fs.getValue(FarmBlock.MOISTURE) > 0 && r.nextFloat() < 0.3f
                        && !nearWater(level, p)) {
                    level.setBlock(p, fs.setValue(FarmBlock.MOISTURE, 0), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static boolean nearWater(ServerLevel level, BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-4, 0, -4), p.offset(4, 1, 4))) {
            if (level.getFluidState(q).is(net.minecraft.tags.FluidTags.WATER)) return true;
        }
        return false;
    }

    static boolean isSurfaceWater(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.is(Blocks.WATER) && s.getFluidState().isSource() && level.getBlockState(p.above()).isAir();
    }

    private static boolean isOceanic(Holder<Biome> b) {
        return b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN) || b.is(BiomeTags.IS_BEACH);
    }

    /**
     * Lakes freeze from the shore in: water only freezes next to land or existing ice. Sea water
     * is salty and keeps moving, so it needs far harder frost (about -2 C rather than 0): only
     * the frozen oceans, and seas in a very cold spell, ice over.
     */
    private static void tryFreeze(ServerLevel level, BlockPos pos, Holder<Biome> holder, RandomSource r) {
        Biome biome = holder.value();
        if (isOceanic(holder) && !holder.is(Biomes.FROZEN_OCEAN) && !holder.is(Biomes.DEEP_FROZEN_OCEAN)
                && biomeTemp(biome, pos) > SEA_FREEZE) return;
        if (Heat.atPoint(level, pos.above()) >= 0.25f) return; // a fire or torch on the bank keeps it open
        boolean shore = false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = level.getBlockState(pos.relative(d));
            if (!n.is(Blocks.WATER)) { shore = true; break; }
        }
        if (!shore) return;
        float coldness = 0.15f - biomeTemp(biome, pos);
        float chance = 0.25f + Math.max(0, coldness) * 0.8f;
        if (r.nextFloat() < chance) level.setBlockAndUpdate(pos, ModBlocks.THIN_ICE.defaultBlockState());
    }

    private static float biomeTemp(Biome biome, BlockPos pos) {
        return biome.getBaseTemperature() + SeasonClock.temperatureOffset(biome.getBaseTemperature());
    }

    private static void surface(ServerLevel level, BlockPos pos, Holder<Biome> biome, RandomSource r) {
        if (isOceanic(biome)) return;
        SeasonState st = SeasonState.get(level.getServer());
        SeasonsConfig cfg = SeasonsConfig.get();
        int target = WeatherController.riverTarget();

        if (st.flooded.contains(pos.asLong())) {
            int rise = 0;
            BlockPos p = pos;
            while (st.flooded.contains(p.asLong())) { rise++; p = p.below(); }
            if (rise > Math.max(0, target)) {
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                st.flooded.remove(pos.asLong());
                st.setDirty();
            } else if (rise < target) {
                flood(level, pos, st, cfg, r);
            }
            return;
        }

        int dried = 0;
        while (dried < 8 && st.dried.contains(pos.above(dried + 1).asLong())) dried++;

        if (target < 0) {
            if (dried < -target) dryLayer(level, pos, st, false);
            else dryLayer(level, pos, st, true); // small ponds keep drying until they're gone
            if (dried > -target) restoreLayer(level, pos.above(), st);
        } else {
            if (dried > 0) restoreLayer(level, pos.above(), st);
            else if (target > 0) flood(level, pos, st, cfg, r);
        }
    }

    private static void flood(ServerLevel level, BlockPos pos, SeasonState st, SeasonsConfig cfg, RandomSource r) {
        BlockPos up = pos.above();
        if (st.flooded.size() >= cfg.maxFloodBlocks || r.nextFloat() > 0.3f) return;
        BlockState at = level.getBlockState(up);
        if (cfg.floodScour && at.is(ModBlocks.LEAF_PILE)) {
            Runoff.washLeaves(level, up, r); // the rising water lifts the leaves and leaves them on the new shore
        } else if (cfg.floodScour && at.is(Blocks.SNOW)) {
            level.setBlock(up, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL); // slush, gone into the river
        } else if (!at.isAir()) {
            return;
        }
        level.setBlockAndUpdate(up, Blocks.WATER.defaultBlockState());
        st.flooded.add(up.asLong());
        st.setDirty();
    }

    /** Removes the top layer of a connected body of water. */
    private static void dryLayer(ServerLevel level, BlockPos start, SeasonState st, boolean onlySmall) {
        List<BlockPos> cells = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        while (!queue.isEmpty() && cells.size() < FILL_LIMIT) {
            BlockPos p = queue.poll();
            cells.add(p);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(d);
                if (!seen.add(q.asLong()) || !level.isLoaded(q)) continue;
                if (isSurfaceWater(level, q) && !isOceanic(level.getBiome(q))) queue.add(q);
            }
        }
        boolean complete = queue.isEmpty();
        boolean small = complete && cells.size() < SeasonsConfig.get().smallPondSize;
        if (onlySmall && !small) return;
        if (!small) {
            // Big rivers and lakes keep a channel of water: need two blocks of depth below.
            if (!level.getBlockState(start.below()).is(Blocks.WATER) || !level.getBlockState(start.below(2)).is(Blocks.WATER)) return;
        }
        for (BlockPos p : cells) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            st.dried.add(p.asLong());
        }
        st.setDirty();
    }

    /** Refills a dried layer (all connected dried cells at this height). */
    private static void restoreLayer(ServerLevel level, BlockPos start, SeasonState st) {
        if (!st.dried.contains(start.asLong())) return;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        int n = 0;
        while (!queue.isEmpty() && n < FILL_LIMIT * 2) {
            BlockPos p = queue.poll();
            if (!st.dried.remove(p.asLong())) continue;
            n++;
            if (level.getBlockState(p).isAir()) level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(d);
                if (st.dried.contains(q.asLong()) && level.isLoaded(q)) queue.add(q);
            }
        }
        st.setDirty();
    }
}
