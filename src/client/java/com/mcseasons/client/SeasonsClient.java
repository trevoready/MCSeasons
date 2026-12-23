package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.net.SeasonSyncPayload;
import com.mcseasons.season.SeasonClock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;

public class SeasonsClient implements ClientModInitializer {
    private static int lastColorKey = Integer.MIN_VALUE;
    private static long lastReload;

    @Override
    public void onInitializeClient() {
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.LEAF_PILE, RenderType.cutoutMipped());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.THIN_ICE, RenderType.translucent());

        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) ->
                pos == null ? ClientColors.AUTUMN[0] : ClientColors.pileColor(pos), ModBlocks.LEAF_PILE);
        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> 0x5A4E48, ModBlocks.BURNED_SOIL);
        ColorProviderRegistry.ITEM.register((stack, tint) -> ClientColors.AUTUMN[0], ModBlocks.LEAF_PILE_ITEM);
        ColorProviderRegistry.ITEM.register((stack, tint) -> 0x5A4E48, ModBlocks.BURNED_SOIL_ITEM);

        ClientPlayNetworking.registerGlobalReceiver(SeasonSyncPayload.TYPE, (payload, context) -> {
            SeasonClock.dayOffset = payload.dayOffset();
            SeasonClock.daysPerSeason = payload.daysPerSeason();
            SeasonClock.waterBalance = payload.waterBalance();
            SeasonClock.windX = payload.windX();
            SeasonClock.windZ = payload.windZ();
            SeasonClock.storm = payload.storm();
        });

        ParticleFactoryRegistry.getInstance().register(ModParticles.FALLING_LEAF, FallingLeafParticle.Provider::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.BLOWING_SNOW, BlowingSnowParticle.Provider::new);

        ClientTickEvents.END_CLIENT_TICK.register(SeasonsClient::tick);
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null) {
            lastColorKey = Integer.MIN_VALUE;
            return;
        }
        // In multiplayer the client is the only writer; in singleplayer it matches the server anyway.
        if (mc.getSingleplayerServer() == null) SeasonClock.dayTime = mc.level.getDayTime();
        ClientWind.tick();
        WindParticles.tick(mc);
        BlizzardParticles.tick(mc);

        // Leaf/grass colours are baked into chunk meshes, so rebuild them when the colours shift.
        int key = ClientColors.colorKey();
        long now = mc.level.getGameTime();
        if (key != lastColorKey && (lastColorKey == Integer.MIN_VALUE || Math.abs(now - lastReload) > 600)) {
            boolean first = lastColorKey == Integer.MIN_VALUE;
            lastColorKey = key;
            lastReload = now;
            if (!first && ClientColors.enabled()) mc.levelRenderer.allChanged();
        }
    }
}
