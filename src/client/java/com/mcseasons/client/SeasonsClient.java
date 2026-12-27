package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.block.LeafColor;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.world.LeafSpecies;
import com.mcseasons.net.SeasonSyncPayload;
import com.mcseasons.season.SeasonClock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class SeasonsClient implements ClientModInitializer {
    private static int lastColorKey = Integer.MIN_VALUE;
    private static long lastReload;

    @Override
    public void onInitializeClient() {
        // Render layers come from the textures now (translucent pixels make a translucent layer).
        // Item tints are in assets/mcseasons/items/*.json.
        tint(state -> ClientColors.pileColor(state.getValue(LeafPileBlock.COLOR), BlockPos.ZERO),
                (state, level, pos) -> ClientColors.pileColor(state.getValue(LeafPileBlock.COLOR), pos), ModBlocks.LEAF_PILE);
        registerFoliage();
        tint(state -> 0x5A4E48, (state, level, pos) -> 0x5A4E48, ModBlocks.BURNED_SOIL);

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
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("mcseasons", "temperature"), ClientTemperature::render);
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(HeatmapRenderer::render);
        // Stone beside lava glows a little red (these models are tintable, see assets/minecraft/models/block).
        tint(state -> -1, (state, level, pos) -> ClientHeatTint.stone(level, pos),
                Blocks.STONE, Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE,
                Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF);

        ParticleProviderRegistry.getInstance().register(ModParticles.FALLING_LEAF, FallingLeafParticle.Provider::new);
        ParticleProviderRegistry.getInstance().register(ModParticles.BLOWING_SNOW, BlowingSnowParticle.Provider::new);

        ClientTickEvents.END_CLIENT_TICK.register(SeasonsClient::tick);
    }

    /** Per-species leaf colours: replaces vanilla's providers, which colour every tree the same. */
    private static void registerFoliage() {
        for (Block b : new Block[]{Blocks.OAK_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.MANGROVE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.VINE}) {
            LeafSpecies species = LeafSpecies.of(b.defaultBlockState());
            int fallback = b == Blocks.MANGROVE_LEAVES ? FoliageColor.FOLIAGE_MANGROVE : FoliageColor.FOLIAGE_DEFAULT;
            tint(state -> fallback, (state, level, pos) ->
                    ClientColors.foliage(level.getBlockTint(pos, BiomeColors.FOLIAGE_COLOR_RESOLVER), pos, species), b);
        }
        tint(state -> FoliageColor.FOLIAGE_BIRCH, (state, level, pos) ->
                ClientColors.foliage(FoliageColor.FOLIAGE_BIRCH, pos, LeafSpecies.BIRCH), Blocks.BIRCH_LEAVES);
        tint(state -> FoliageColor.FOLIAGE_EVERGREEN, (state, level, pos) ->
                ClientColors.foliage(FoliageColor.FOLIAGE_EVERGREEN, pos, LeafSpecies.EVERGREEN), Blocks.SPRUCE_LEAVES);
    }

    private interface WorldTint {
        int at(BlockState state, BlockAndTintGetter level, BlockPos pos);
    }

    /** One tint layer (index 0): {@code inHand} without a world, {@code inWorld} placed. Colours are made opaque. */
    private static void tint(java.util.function.ToIntFunction<BlockState> inHand, WorldTint inWorld, Block... blocks) {
        BlockColorRegistry.register(List.of(new BlockTintSource() {
            @Override
            public int color(BlockState state) {
                int c = inHand.applyAsInt(state);
                return c == -1 ? -1 : 0xFF000000 | c;
            }

            @Override
            public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
                int c = inWorld.at(state, level, pos);
                return c == -1 ? -1 : 0xFF000000 | c;
            }
        }), blocks);
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null) {
            lastColorKey = Integer.MIN_VALUE;
            return;
        }
        // In multiplayer the client is the only writer; in singleplayer it matches the server anyway.
        if (mc.getSingleplayerServer() == null) SeasonClock.dayTime = mc.level.getOverworldClockTime();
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
