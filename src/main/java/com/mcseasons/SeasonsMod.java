package com.mcseasons;

import com.mcseasons.block.ModBlocks;
import com.mcseasons.command.SeasonsCommand;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.net.SeasonSyncPayload;
import com.mcseasons.weather.WeatherController;
import com.mcseasons.world.AvalancheManager;
import com.mcseasons.world.PlayerClimate;
import com.mcseasons.world.StructureLoad;
import com.mcseasons.world.WorldSim;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SeasonsMod implements ModInitializer {
    public static final String MOD_ID = "mcseasons";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        SeasonsConfig.load();
        ModBlocks.init();
        com.mcseasons.item.ModItems.init();
        ModParticles.init();

        PayloadTypeRegistry.playS2C().register(SeasonSyncPayload.TYPE, SeasonSyncPayload.CODEC);
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, env) -> SeasonsCommand.register(dispatcher));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            WeatherController.tick(server);
            WorldSim.tick(server);
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (level instanceof net.minecraft.server.level.ServerLevel sl) com.mcseasons.world.WaterSim.disturb(sl, pos);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                sender.sendPacket(WeatherController.payload()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            AvalancheManager.clear();
            com.mcseasons.world.Runoff.clear();
            com.mcseasons.world.Collapse.clear();
            com.mcseasons.world.WaterSim.clear();
            StructureLoad.clear();
            com.mcseasons.world.SnowReactor.clear();
            PlayerClimate.clear();
            com.mcseasons.world.LeafSystem.clear();
            com.mcseasons.world.WorldSim.clearJobs();
        });
        LOGGER.info("MC Seasons loaded");
    }
}
