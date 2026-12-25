package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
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
 * their hunger. Strong storms shove players around in the open.
 */
public final class PlayerClimate {
    private PlayerClimate() {}

    public static final Set<UUID> IN_BLIZZARD = new HashSet<>();
    private static final Map<UUID, Boolean> NEAR_HEAT = new HashMap<>();

    public static void clear() {
        IN_BLIZZARD.clear();
        NEAR_HEAT.clear();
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
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.isCreative()) {
                IN_BLIZZARD.remove(p.getUUID());
                continue;
            }
            BlockPos head = p.blockPosition().above();
            boolean exposed = level.canSeeSky(head);

            if (time % 20 == 0) NEAR_HEAT.put(p.getUUID(), nearHeat(level, p.blockPosition()));
            boolean warm = NEAR_HEAT.getOrDefault(p.getUUID(), false);

            Biome biome = level.getBiome(head).value();
            boolean snowyHere = biome.hasPrecipitation() && biome.coldEnoughToSnow(head);
            if (blizzard && snowyHere && exposed && !warm) {
                IN_BLIZZARD.add(p.getUUID());
                if (cfg.blizzardDamage && p.canFreeze()) {
                    int need = p.getTicksRequiredToFreeze();
                    p.setTicksFrozen(Math.min(need + 10, p.getTicksFrozen() + 3));
                }
            } else {
                IN_BLIZZARD.remove(p.getUUID());
            }

            if (exposed && SeasonClock.storm > 0.6f && time % 5 == 0 && !p.getAbilities().flying) {
                double f = 0.04 * SeasonClock.storm;
                p.push(SeasonClock.windX * f, 0, SeasonClock.windZ * f);
                p.hurtMarked = true;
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
