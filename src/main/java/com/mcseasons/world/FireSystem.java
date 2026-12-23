package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wildfire: in dry weather a fire runs downwind across grassland, leaving burned soil,
 * until it reaches water (or rain puts it out).
 */
public final class FireSystem {
    private FireSystem() {}

    public static void onFireTick(ServerLevel level, BlockPos pos, RandomSource r) {
        if (!SeasonsConfig.get().wildfires || level.isRainingAt(pos)) return;
        float balance = SeasonClock.waterBalance;
        float dryness = (SeasonClock.season() == Season.SUMMER ? 1f : 0.4f) * Mth.clamp(0.5f - balance, 0f, 1.5f);
        if (dryness <= 0) return;

        BlockPos below = pos.below();
        if (level.getBlockState(below).is(SeasonTags.SCORCHABLE) && r.nextFloat() < 0.6f) {
            level.setBlockAndUpdate(below, ModBlocks.BURNED_SOIL.defaultBlockState());
        }

        float s = SeasonClock.windStrength();
        if (s < 0.05f || r.nextFloat() > 0.3f * dryness * (0.3f + s)) return;

        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + (r.nextFloat() - 0.5f) * 1.2f;
        int dist = 1 + (s > 0.6f && r.nextBoolean() ? 1 : 0);
        int tx = pos.getX() + (int) Math.round(Math.cos(ang) * dist);
        int tz = pos.getZ() + (int) Math.round(Math.sin(ang) * dist);
        if (tx == pos.getX() && tz == pos.getZ()) return;

        for (int dy = 2; dy >= -3; dy--) {
            BlockPos t = new BlockPos(tx, pos.getY() + dy, tz);
            if (!level.isLoaded(t)) return;
            BlockState ground = level.getBlockState(t.below());
            BlockState at = level.getBlockState(t);
            if (!(at.isAir() || at.canBeReplaced()) || !at.getFluidState().isEmpty()) continue;
            if (!ground.is(SeasonTags.SCORCHABLE) && !ground.ignitedByLava()) continue;
            if (touchesWater(level, t.below())) return; // fire stops at water
            level.setBlockAndUpdate(t, BaseFireBlock.getState(level, t));
            return;
        }
    }

    private static boolean touchesWater(ServerLevel level, BlockPos ground) {
        if (level.getFluidState(ground).is(FluidTags.WATER) || level.getFluidState(ground.above()).is(FluidTags.WATER)) return true;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(ground.relative(d)).is(FluidTags.WATER)) return true;
        }
        return false;
    }
}
