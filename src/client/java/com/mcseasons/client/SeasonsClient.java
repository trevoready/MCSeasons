package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.block.LeafColor;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.world.LeafSpecies;
import com.mcseasons.net.SeasonSyncPayload;
import com.mcseasons.season.SeasonClock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class SeasonsClient implements ClientModInitializer {
    private static int lastColorKey = Integer.MIN_VALUE;
    private static long lastReload;

    @Override
    public void onInitializeClient() {
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.LEAF_PILE, RenderType.cutoutMipped());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.THIN_ICE, RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.ICICLE, RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderType.cutout(), ModBlocks.TREATED_DOOR, ModBlocks.TREATED_TRAPDOOR);

        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) ->
                ClientColors.pileColor(state.getValue(LeafPileBlock.COLOR), pos), ModBlocks.LEAF_PILE);
        registerFoliage();
        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> 0x5A4E48, ModBlocks.BURNED_SOIL);
        ColorProviderRegistry.ITEM.register((stack, tint) -> LeafColor.ORANGE.rgb, ModBlocks.LEAF_PILE_ITEM);
        ColorProviderRegistry.ITEM.register((stack, tint) -> 0x5A4E48, ModBlocks.BURNED_SOIL_ITEM);

        ClientPlayNetworking.registerGlobalReceiver(SeasonSyncPayload.TYPE, (payload, context) -> {
            SeasonClock.dayOffset = payload.dayOffset();
            SeasonClock.daysPerSeason = payload.daysPerSeason();
            SeasonClock.waterBalance = payload.waterBalance();
            SeasonClock.windX = payload.windX();
            SeasonClock.windZ = payload.windZ();
            SeasonClock.storm = payload.storm();
        });

        ClientPlayNetworking.registerGlobalReceiver(com.mcseasons.net.TemperaturePayload.TYPE,
                (payload, context) -> ClientTemperature.receive(payload.celsius()));
        ClientPlayNetworking.registerGlobalReceiver(com.mcseasons.net.HeatmapPayload.TYPE,
                (payload, context) -> HeatmapRenderer.receive(payload));
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClientTemperature.reset();
            HeatmapRenderer.reset();
        });
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register(ClientTemperature::render);
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_TRANSLUCENT.register(HeatmapRenderer::render);
        // Stone beside lava glows a little red (these models are tintable, see assets/minecraft/models/block).
        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> ClientHeatTint.stone(level, pos),
                Blocks.STONE, Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE,
                Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF);

        ParticleFactoryRegistry.getInstance().register(ModParticles.FALLING_LEAF, FallingLeafParticle.Provider::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.BLOWING_SNOW, BlowingSnowParticle.Provider::new);

        ClientTickEvents.END_CLIENT_TICK.register(SeasonsClient::tick);
    }

    /** Per-species leaf colours: replaces vanilla's providers, which colour every tree the same. */
    private static void registerFoliage() {
        for (Block b : new Block[]{Blocks.OAK_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.MANGROVE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.VINE}) {
            LeafSpecies species = LeafSpecies.of(b.defaultBlockState());
            ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> {
                if (level == null || pos == null) return FoliageColor.getDefaultColor();
                return ClientColors.foliage(level.getBlockTint(pos, BiomeColors.FOLIAGE_COLOR_RESOLVER), pos, species);
            }, b);
        }
        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) ->
                ClientColors.foliage(FoliageColor.getBirchColor(), pos, LeafSpecies.BIRCH), Blocks.BIRCH_LEAVES);
        ColorProviderRegistry.BLOCK.register((state, level, pos, tint) ->
                ClientColors.foliage(FoliageColor.getEvergreenColor(), pos, LeafSpecies.EVERGREEN), Blocks.SPRUCE_LEAVES);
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
        MeltDrips.tick(mc);
        ClientThermals.tick(mc);

        // Leaf/grass colours are baked into chunk meshes, so rebuild them when the colours shift.
        int key = ClientColors.colorKey();
        long now = mc.level.getGameTime();
        if (key != lastColorKey && (lastColorKey == Integer.MIN_VALUE || Math.abs(now - lastReload) > 600)) {
            boolean first = lastColorKey == Integer.MIN_VALUE;
            lastColorKey = key;
            lastReload = now;
            if (!first && ClientColors.enabled()) ColorRefresh.start(mc);
        }
        ColorRefresh.tick(mc);
    }
}
