package com.mcseasons.weather;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.net.SeasonSyncPayload;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Drives seasonal weather, storms, wind and the water balance (rain fills it, dry days drain it).
 */
public final class WeatherController {
    private WeatherController() {}

    //                                  spring summer autumn winter
    private static final float[] RAIN_CHANCE    = {0.55f, 0.20f, 0.45f, 0.50f};
    private static final float[] THUNDER_CHANCE = {0.25f, 0.50f, 0.45f, 0.35f};
    private static final float[] BASE_WIND      = {0.30f, 0.15f, 0.45f, 0.35f};
    private static final float[] EVAPORATION    = {5e-6f, 9e-6f, 4e-6f, 1.5e-6f};

    private static int syncTimer;
    private static float lastSentBalance, lastSentStorm;

    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        SeasonState st = SeasonState.get(server);
        SeasonsConfig cfg = SeasonsConfig.get();
        RandomSource r = level.getRandom();

        SeasonClock.dayTime = level.getOverworldClockTime();
        SeasonClock.dayOffset = st.dayOffset;
        SeasonClock.daysPerSeason = cfg.daysPerSeason;
        Season season = SeasonClock.season();
        int si = season.ordinal();
        SeasonClock.dormancyActive = cfg.winterDormancy && season == Season.WINTER;

        // --- weather decisions ---
        if (cfg.controlWeather && level.getGameRules().get(GameRules.ADVANCE_WEATHER)) {
            if (--st.weatherTimer <= 0) decideWeather(level, st, season, r);
        }
        if (st.dryStormTicks > 0) st.dryStormTicks--;

        // --- storm intensity follows the sky ---
        float targetStorm;
        if (level.isThundering()) targetStorm = Math.min(1f, st.stormPeak);
        else if (st.dryStormTicks > 0) targetStorm = 0.7f;
        else if (level.isRaining()) targetStorm = st.stormPeak * 0.4f; // a front's rain is as hard as its storm would be

        else targetStorm = 0f;
        st.storm += (targetStorm - st.storm) * 0.002f;

        // --- wind ---
        if (st.windOverrideTicks > 0) {
            st.windOverrideTicks--;
        } else {
            float gust = (float) Math.sin(level.getGameTime() / 300.0) * 0.08f;
            float targetWind = BASE_WIND[si] + st.storm * 0.65f + gust;
            st.windStrength += (targetWind - st.windStrength) * 0.003f;
            st.windAngle += (r.nextFloat() - 0.5f) * 0.004f;
        }
        SeasonClock.windX = Mth.cos(st.windAngle) * st.windStrength;
        SeasonClock.windZ = Mth.sin(st.windAngle) * st.windStrength;
        SeasonClock.storm = st.storm;

        // --- water balance: rain fills, sun drains ---
        if (level.isRaining()) {
            boolean snowing = SeasonClock.temperatureOffset() < -0.5f;
            float rate = (snowing ? 0.4e-5f : 1.7e-5f) * (level.isThundering() ? 1.5f : 1f);
            st.waterBalance += rate;
            st.daysSinceRain = 0;
        } else {
            st.waterBalance -= EVAPORATION[si];
            st.daysSinceRain += 1f / 24000f;
        }
        // High water runs off downstream: the more surplus, the faster the rivers carry it away.
        if (st.waterBalance > 0) st.waterBalance -= st.waterBalance * st.waterBalance * 4e-6f * cfg.riverDrainRate;
        st.waterBalance = Math.clamp(st.waterBalance, -1f, 1f);
        SeasonClock.waterBalance = st.waterBalance;

        // --- dry lightning starts summer wildfires ---
        if (st.dryStormTicks > 0 && cfg.wildfires) {
            for (ServerPlayer p : level.players()) {
                if (r.nextInt(700) == 0) dryLightning(level, p, r);
            }
        }

        if (level.getGameTime() % 200 == 0) st.setDirty();

        // --- sync ---
        if (++syncTimer >= 100 || Math.abs(lastSentBalance - st.waterBalance) > 0.05f
                || Math.abs(lastSentStorm - st.storm) > 0.1f) {
            syncAll(server);
        }
    }

    private static void decideWeather(ServerLevel level, SeasonState st, Season season, RandomSource r) {
        int si = season.ordinal();
        if (r.nextFloat() < RAIN_CHANCE[si]) {
            boolean thunder = r.nextFloat() < THUNDER_CHANCE[si];
            int duration = season == Season.SUMMER ? 3000 + r.nextInt(6000) : 6000 + r.nextInt(12000);
            level.getServer().setWeatherParameters(0, duration, true, thunder);
            st.stormPeak = 0.6f + r.nextFloat() * 0.4f;
            if (thunder) st.windAngle += (r.nextFloat() - 0.5f) * 2.0f; // storm fronts swing the wind
            st.weatherTimer = duration;
        } else {
            int duration = season == Season.SUMMER ? 18000 + r.nextInt(24000) : 12000 + r.nextInt(18000);
            level.getServer().setWeatherParameters(duration, 0, false, false);
            st.weatherTimer = duration;
            // A dry, hot summer can brew a thunderstorm with no rain.
            if (season == Season.SUMMER && st.waterBalance < -0.3f && r.nextFloat() < 0.35f) {
                st.dryStormTicks = 3000 + r.nextInt(4000);
                st.windAngle += (r.nextFloat() - 0.5f) * 2.0f;
            }
        }
    }

    /** Dry lightning: of a few candidate strikes, the driest spot is the one that catches. */
    private static void dryLightning(ServerLevel level, ServerPlayer p, RandomSource r) {
        BlockPos pos = null;
        float best = -1;
        for (int i = 0; i < 4; i++) {
            int x = p.getBlockX() + r.nextInt(129) - 64;
            int z = p.getBlockZ() + r.nextInt(129) - 64;
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos c = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
            float d = com.mcseasons.world.FireSystem.dryness(level, c);
            if (d > best) {
                best = d;
                pos = c;
            }
        }
        if (pos == null) return;
        LightningBolt bolt = net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
        if (bolt == null) return;
        bolt.snapTo(Vec3.atBottomCenterOf(pos));
        level.addFreshEntity(bolt);
        if (r.nextFloat() < best && level.canSpreadFireAround(pos) && level.getBlockState(pos).isAir()
                && BaseFireBlock.canBePlacedAt(level, pos, net.minecraft.core.Direction.UP)) {
            level.setBlockAndUpdate(pos, BaseFireBlock.getState(level, pos));
        }
    }

    public static void syncAll(MinecraftServer server) {
        syncTimer = 0;
        lastSentBalance = SeasonClock.waterBalance;
        lastSentStorm = SeasonClock.storm;
        SeasonSyncPayload payload = payload();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) ServerPlayNetworking.send(p, payload);
    }

    public static SeasonSyncPayload payload() {
        return new SeasonSyncPayload(SeasonClock.dayOffset, SeasonClock.daysPerSeason, SeasonClock.waterBalance,
                SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
    }

    /** Changes season length while keeping the same point in the year. Server thread only. */
    public static void setDaysPerSeason(MinecraftServer server, int dps) {
        dps = Math.max(1, dps);
        double progress = SeasonClock.yearProgress();
        SeasonsConfig.get().daysPerSeason = dps;
        SeasonsConfig.save();
        SeasonState st = SeasonState.get(server);
        st.dayOffset = (int) Math.round(progress * 4 * dps - SeasonClock.dayTime / 24000.0);
        st.setDirty();
        SeasonClock.dayOffset = st.dayOffset;
        SeasonClock.daysPerSeason = dps;
        syncAll(server);
    }

    /** -N..+N blocks the rivers should sit relative to normal. */
    public static int riverTarget() {
        SeasonsConfig cfg = SeasonsConfig.get();
        float b = SeasonClock.waterBalance;
        if (b > 0.75f) return Math.min(2, cfg.maxRiverRise);
        if (b > 0.4f) return Math.min(1, cfg.maxRiverRise);
        if (b < -0.7f) return -Math.min(2, cfg.maxRiverDrop);
        if (b < -0.35f) return -Math.min(1, cfg.maxRiverDrop);
        return 0;
    }

    public static void addMeltwater(MinecraftServer server, int layers) {
        SeasonState st = SeasonState.get(server);
        st.waterBalance = Math.clamp(st.waterBalance + layers * 0.000006f, -1f, 1f);
    }

    /** Blizzard = heavy snow storm. */
    public static boolean isBlizzard(ServerLevel level) {
        return level.isRaining() && SeasonClock.storm > 0.55f;
    }
}
