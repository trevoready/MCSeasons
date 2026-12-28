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

        PayloadTypeRegistry.clientboundPlay().register(SeasonSyncPayload.TYPE, SeasonSyncPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.mcseasons.net.TemperaturePayload.TYPE, com.mcseasons.net.TemperaturePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.mcseasons.net.HeatmapPayload.TYPE, com.mcseasons.net.HeatmapPayload.CODEC);
        // Grazing animals look for shade on hot afternoons (goals aren't saved, so add it on every load).
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof net.minecraft.world.entity.animal.cow.Cow || entity instanceof net.minecraft.world.entity.animal.sheep.Sheep
                    || entity instanceof net.minecraft.world.entity.animal.pig.Pig || entity instanceof net.minecraft.world.entity.animal.equine.AbstractHorse) {
                net.minecraft.world.entity.PathfinderMob mob = (net.minecraft.world.entity.PathfinderMob) entity;
                ((com.mcseasons.mixin.MobAccessor) mob).mcseasons$goals().addGoal(4, new com.mcseasons.world.SeekShadeGoal(mob, 1.0));
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, env) -> SeasonsCommand.register(dispatcher));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            WeatherController.tick(server);
            WorldSim.tick(server);
            com.mcseasons.world.SnowReactor.runInternal(() -> com.mcseasons.world.StructuralStress.tick(server));
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (level instanceof net.minecraft.server.level.ServerLevel sl) {
                com.mcseasons.world.WaterSim.disturb(sl, pos);
                com.mcseasons.world.StructuralStress.broken(sl, pos, state, player);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                sender.sendPacket(WeatherController.payload()));
        ServerLifecycleEvents.SERVER_STARTED.register(server ->
                com.mcseasons.season.Climate.seaLevel = server.overworld().getSeaLevel());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            AvalancheManager.clear();
            com.mcseasons.world.Runoff.clear();
            com.mcseasons.world.Collapse.clear();
            com.mcseasons.world.StructuralStress.clear();
            com.mcseasons.world.WaterSim.clear();
            StructureLoad.clear();
            com.mcseasons.world.SnowReactor.clear();
            PlayerClimate.clear();
            com.mcseasons.world.Thermal.clear();
            com.mcseasons.world.Heatmap.clear();
            com.mcseasons.world.LeafSystem.clear();
            com.mcseasons.world.WorldSim.clearJobs();
        });
        LOGGER.info("MC Seasons loaded");
    }
}
