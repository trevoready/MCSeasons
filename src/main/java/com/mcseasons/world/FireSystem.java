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
import net.minecraft.world.level.Level;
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
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        if (!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOFIRETICK)) return; // fire spread is off
        if (level.isRainingAt(pos)) return;
        SeasonsConfig cfg = SeasonsConfig.get();
        if (cfg.windFire) embers(level, pos, r);
        if (!cfg.wildfires) return;
        float dryness = dryness(level, pos);
        if (dryness <= 0.05f) return;

        BlockPos below = pos.below();
        if (level.getBlockState(below).is(SeasonTags.SCORCHABLE) && r.nextFloat() < 0.6f) {
            level.setBlockAndUpdate(below, ModBlocks.BURNED_SOIL.defaultBlockState());
        }

        float s = windAt(level, pos);
        float storm = com.mcseasons.weather.WindField.stormFactor(s, 0.45f);
        // Crown fire: in very dry, windy weather flames leap through the treetops downwind.
        if (dryness > 0.8f && s > 0.25f && r.nextFloat() < 0.25f * (dryness - 0.6f) * (0.5f + s) * storm) crownJump(level, pos, s, r);
        if (s < 0.05f || r.nextFloat() > 0.3f * dryness * (0.3f + s) * storm) return;

        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + (r.nextFloat() - 0.5f) * (s > 0.6f ? 0.7f : 1.2f);
        int dist = 1 + (s > 0.6f && r.nextBoolean() ? 1 : 0) + (s > 1.0f && r.nextBoolean() ? 1 : 0);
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

    /** Wind speed at a fire, with the gust passing over it. */
    private static float windAt(ServerLevel level, BlockPos pos) {
        float s = SeasonClock.windStrength();
        if (s < 0.01f) return 0f;
        return s * com.mcseasons.weather.WindField.gust(pos.getX(), pos.getZ(), level.getGameTime(),
                SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
    }

    private static boolean windSteersFire(Level level) {
        return SeasonsConfig.get().windFire && level.dimension() == Level.OVERWORLD;
    }

    /**
     * How much more readily fire at {@code from} spreads to {@code to} than in still air: up to
     * about 1 + 4x the wind speed straight downwind, down to a twentieth straight upwind.
     * Straight up and down is unchanged (flames always rise).
     */
    public static float windFactor(Level level, BlockPos from, BlockPos to) {
        if (!windSteersFire(level) || !(level instanceof ServerLevel sl)) return 1f;
        float s = windAt(sl, from) * SeasonsConfig.get().stormWind;
        if (s < 0.05f) return 1f;
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        if (dx == 0 && dz == 0) return 1f;
        double w = Math.sqrt(SeasonClock.windX * SeasonClock.windX + SeasonClock.windZ * SeasonClock.windZ);
        double cos = (dx * SeasonClock.windX + dz * SeasonClock.windZ) / (w * Math.sqrt(dx * dx + dz * dz));
        if (cos >= 0) return (float) (1 + cos * 4 * s);
        return (float) Math.max(0.05, 1 + cos * 1.6 * s);
    }

    /** How much faster fire ticks in wind: 1 in still air, about 2 in a gale. */
    public static float windSpeedup(Level level, BlockPos pos) {
        if (!windSteersFire(level) || !(level instanceof ServerLevel sl)) return 1f;
        return 1f + Mth.clamp(windAt(sl, pos) * SeasonsConfig.get().stormWind, 0f, 1.5f);
    }

    /**
     * Embers: a strong wind lifts burning fragments off the fire and drops them several blocks
     * downwind, starting spot fires ahead of the front on anything that burns (and on dry grass).
     * Dryness makes it likelier, but even in a damp season a gale carries embers.
     */
    private static void embers(ServerLevel level, BlockPos pos, RandomSource r) {
        float push = windAt(level, pos) * SeasonsConfig.get().stormWind;
        if (push < 0.35f) return;
        float dry = dryness(level, pos);
        if (r.nextFloat() > 0.15f * (push - 0.3f) * (0.3f + dry)) return;
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + r.nextGaussian() * 0.35;
        int dist = 2 + r.nextInt(1 + (int) Math.min(8, push * 6));
        BlockPos t = pos.offset((int) Math.round(Math.cos(ang) * dist), r.nextInt(3) - 1, (int) Math.round(Math.sin(ang) * dist));
        if (!level.isLoaded(t)) return;
        for (int i = 0; i < 4 && level.getBlockState(t.below()).isAir(); i++) t = t.below(); // drifts down onto something
        BlockState at = level.getBlockState(t);
        if (!(at.isAir() || at.canBeReplaced()) || !at.getFluidState().isEmpty() || level.isRainingAt(t)) return;
        if (!BaseFireBlock.canBePlacedAt(level, t, Direction.UP)) return;
        boolean fuel = false;
        for (Direction d : Direction.values()) {
            if (level.getBlockState(t.relative(d)).ignitedByLava()) { fuel = true; break; }
        }
        // Dry grassland catches too (only when wildfires are on).
        if (!fuel && SeasonsConfig.get().wildfires && level.getBlockState(t.below()).is(SeasonTags.SCORCHABLE)) {
            fuel = !touchesWater(level, t.below()) && r.nextFloat() < dryness(level, t);
        }
        if (!fuel) return;
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LAVA, t.getX() + 0.5, t.getY() + 0.3, t.getZ() + 0.5, 2, 0.2, 0.1, 0.2, 0);
        level.setBlockAndUpdate(t, BaseFireBlock.getState(level, t));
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
