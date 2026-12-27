package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.net.TemperaturePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WeatherController;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Blizzards freeze exposed players (leather armor or a fire nearby protects) and double
 * their hunger; so does bitter cold out in the open. Campfire smoke in a room without a
 * chimney chokes you. Strong storms shove players around in the open.
 */
public final class PlayerClimate {
    private PlayerClimate() {}

    public static final Set<UUID> IN_BLIZZARD = new HashSet<>();
    private static final Map<UUID, Boolean> NEAR_HEAT = new HashMap<>();
    private static final Map<UUID, Float> FELT = new HashMap<>();

    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> SMOKE =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(com.mcseasons.SeasonsMod.MOD_ID, "smoke"));

    public static void clear() {
        IN_BLIZZARD.clear();
        NEAR_HEAT.clear();
        FELT.clear();
    }

    /** A blizzard is blowing here and this spot is out in it. */
    public static boolean blizzardAt(ServerLevel level, BlockPos pos) {
        if (!WeatherController.isBlizzard(level) || !level.canSeeSky(pos)) return false;
        Biome biome = level.getBiome(pos).value();
        return biome.hasPrecipitation() && biome.coldEnoughToSnow(pos, level.getSeaLevel());
    }

    public static void tick(ServerLevel level) {
        SeasonsConfig cfg = SeasonsConfig.get();
        boolean blizzard = WeatherController.isBlizzard(level);
        long time = level.getGameTime();
        // Players who logged out or went through a portal are out of the storm.
        IN_BLIZZARD.removeIf(id -> {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            return p == null || p.level() != level;
        });
        NEAR_HEAT.keySet().removeIf(id -> level.getServer().getPlayerList().getPlayer(id) == null);
        FELT.keySet().removeIf(id -> level.getServer().getPlayerList().getPlayer(id) == null);
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.isCreative()) {
                IN_BLIZZARD.remove(p.getUUID());
                continue;
            }
            BlockPos head = p.blockPosition().above();
            boolean exposed = level.canSeeSky(head);

            if (time % 20 == 0) {
                float felt = Temperature.felt(level, p.blockPosition());
                FELT.put(p.getUUID(), felt);
                // A fire close by, or a warm room, keeps the cold off.
                NEAR_HEAT.put(p.getUUID(), nearHeat(level, p.blockPosition()) || (cfg.temperature && felt >= 5f));
                if (ServerPlayNetworking.canSend(p, TemperaturePayload.TYPE)) ServerPlayNetworking.send(p, new TemperaturePayload(felt));
            }
            boolean warm = NEAR_HEAT.getOrDefault(p.getUUID(), false);
            float felt = FELT.getOrDefault(p.getUUID(), 10f);

            Biome biome = level.getBiome(head).value();
            boolean snowyHere = biome.hasPrecipitation() && biome.coldEnoughToSnow(head, level.getSeaLevel());
            boolean inBlizzard = blizzard && snowyHere && exposed && !warm;
            // Bitter cold freezes you too, storm or not; leather armour keeps it off (vanilla's own rule).
            boolean bitter = cfg.temperature && exposed && !warm && felt < cfg.freezingTemperature;
            if (inBlizzard) IN_BLIZZARD.add(p.getUUID());
            else IN_BLIZZARD.remove(p.getUUID());
            if ((inBlizzard || bitter) && cfg.blizzardDamage && p.canFreeze()) {
                int need = p.getTicksRequiredToFreeze();
                p.setTicksFrozen(Math.min(need + 10, p.getTicksFrozen() + 3));
            }

            if (cfg.smoke && cfg.smokeDamage && time % 40 == 0 && Thermal.smoky(level, head)) {
                p.hurt(new net.minecraft.world.damagesource.DamageSource(
                        level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getOrThrow(SMOKE)), 1f);
            }

            if (exposed && SeasonClock.storm > 0.6f && time % 5 == 0 && !p.getAbilities().flying) {
                double f = 0.04 * SeasonClock.storm;
                p.push(SeasonClock.windX * f, 0, SeasonClock.windZ * f);
                p.needsSync = true;
            }
        }
    }

    private static boolean nearHeat(ServerLevel level, BlockPos center) {
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-3, -1, -3), center.offset(3, 2, 3))) {
            BlockState s = level.getBlockState(q);
            if (s.is(BlockTags.FIRE) || s.is(Blocks.LAVA) || s.is(Blocks.MAGMA_BLOCK)) return true;
            if (s.getBlock() instanceof CampfireBlock && s.getValue(CampfireBlock.LIT)) return true;
            if (s.getBlock() instanceof AbstractFurnaceBlock && s.getValue(AbstractFurnaceBlock.LIT)) return true;
        }
        return false;
    }
}
