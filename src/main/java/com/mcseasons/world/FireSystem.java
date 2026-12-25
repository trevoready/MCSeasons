package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import com.mcseasons.season.SeasonState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wildfire: in dry weather a fire runs downwind across grassland, leaving burned soil,
 * until it reaches water (or rain puts it out). How far and fast it goes depends on how dry
 * each spot is: summer droughts and hot biomes burn, meltwater, lakes and snow don't.
 * In very dry wind, flames leap through the treetops as a crown fire.
 */
public final class FireSystem {
    private FireSystem() {}

    public static void onFireTick(ServerLevel level, BlockPos pos, RandomSource r) {
        if (!SeasonsConfig.get().wildfires || level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        if (!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOFIRETICK)) return; // fire spread is off
        if (level.isRainingAt(pos)) return;
        float dryness = dryness(level, pos);
        if (dryness <= 0.05f) return;

        BlockPos below = pos.below();
        if (level.getBlockState(below).is(SeasonTags.SCORCHABLE) && r.nextFloat() < 0.6f) {
            level.setBlockAndUpdate(below, ModBlocks.BURNED_SOIL.defaultBlockState());
        }

        float s = SeasonClock.windStrength();
        // Crown fire: in very dry, windy weather flames leap through the treetops downwind.
        if (dryness > 0.8f && s > 0.25f && r.nextFloat() < 0.25f * (dryness - 0.6f) * (0.5f + s)) crownJump(level, pos, s, r);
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
            if (r.nextFloat() > dryness(level, t)) return; // wet ground (meltwater, shade by a lake) doesn't catch
            level.setBlockAndUpdate(t, BaseFireBlock.getState(level, t));
            return;
        }
    }

    /** Sets a burnable block (leaves, logs) 2-4 blocks downwind and up to 3 up alight. */
    private static void crownJump(ServerLevel level, BlockPos pos, float wind, RandomSource r) {
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + (r.nextFloat() - 0.5f) * 0.8f;
        int dist = 2 + r.nextInt(wind > 0.6f ? 3 : 2);
        BlockPos t = pos.offset((int) Math.round(Math.cos(ang) * dist), r.nextInt(4) - 1, (int) Math.round(Math.sin(ang) * dist));
        if (!level.isLoaded(t) || !level.getBlockState(t).isAir()) return;
        for (Direction d : Direction.values()) {
            BlockState n = level.getBlockState(t.relative(d));
            if (n.ignitedByLava() && (n.is(BlockTags.LEAVES) || n.is(BlockTags.LOGS_THAT_BURN))) {
                level.setBlockAndUpdate(t, BaseFireBlock.getState(level, t));
                return;
            }
        }
    }

    /**
     * How ready this spot is to burn, 0 (wet) to about 2 (tinder dry). Season, the water
     * balance and days without rain set the background; then the spot itself: snow or water
     * nearby (streams, ponds, floods) make it wet, hot dry biomes and open sun make it drier.
     */
    public static float dryness(ServerLevel level, BlockPos pos) {
        if (level.isRainingAt(pos)) return 0f;
        float seasonF = switch (SeasonClock.season()) {
            case SUMMER -> 1f;
            case AUTUMN -> 0.6f;
            case SPRING -> 0.3f;
            case WINTER -> 0.1f;
        };
        float d = seasonF * Mth.clamp(0.5f - SeasonClock.waterBalance, 0f, 1.5f);
        d += Math.min(1f, SeasonState.get(level.getServer()).daysSinceRain / 4f) * 0.4f * seasonF;
        float temp = level.getBiome(pos).value().getBaseTemperature();
        if (temp >= 1.0f) d *= 1.4f;      // savanna, badlands, desert edges
        else if (temp < 0.3f) d *= 0.6f;  // cold, damp
        if (level.getBiome(pos).is(net.minecraft.tags.BiomeTags.IS_JUNGLE)) d *= 0.5f;
        if (wetNearby(level, pos)) d *= 0.25f;
        if (level.canSeeSky(pos) && level.isDay()) d *= 1.15f;
        return Mth.clamp(d, 0f, 2f);
    }

    /** Snow on the ground or water within a few blocks. */
    private static boolean wetNearby(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dz = -4; dz <= 4; dz += 2) {
                for (int dy = -2; dy <= 1; dy++) {
                    m.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    BlockState s = level.getBlockState(m);
                    if (s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.getFluidState().is(FluidTags.WATER)) return true;
                }
            }
        }
        return false;
    }

    private static boolean touchesWater(ServerLevel level, BlockPos ground) {
        if (level.getFluidState(ground).is(FluidTags.WATER) || level.getFluidState(ground.above()).is(FluidTags.WATER)) return true;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(ground.relative(d)).is(FluidTags.WATER)) return true;
        }
        return false;
    }
}
