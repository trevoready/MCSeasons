package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import com.mcseasons.config.SeasonsConfig.WaterMode;
import com.mcseasons.weather.WeatherController;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.function.Consumer;

/** Cloth Config screen for every setting in config/mcseasons.json. */
public final class SeasonsConfigScreen {
    private SeasonsConfigScreen() {}

    private static Component t(String s) { return Component.literal(s); }

    public static Screen create(Screen parent) {
        SeasonsConfig c = SeasonsConfig.get();
        SeasonsConfig d = new SeasonsConfig(); // defaults
        int[] newDays = {c.daysPerSeason};

        ConfigBuilder b = ConfigBuilder.create().setParentScreen(parent).setTitle(t("MC Seasons"));
        ConfigEntryBuilder e = b.entryBuilder();

        // --- Seasons & weather ---
        ConfigCategory time = b.getOrCreateCategory(t("Seasons & Weather"));
        if (Minecraft.getInstance().getSingleplayerServer() == null && Minecraft.getInstance().level != null) {
            time.addEntry(e.startTextDescription(Component.literal("You're on a multiplayer server: world settings come from the server's "
                    + "config. Only the Visuals tab changes anything here.").withStyle(ChatFormatting.YELLOW)).build());
        }
        time.addEntry(e.startIntSlider(t("Days per season"), c.daysPerSeason, 1, 60).setDefaultValue(d.daysPerSeason)
                .setTooltip(t("In-game days in each season. Changing it keeps the current point in the year."))
                .setSaveConsumer(v -> newDays[0] = v).build());
        time.addEntry(bool(e, "Seasonal weather", c.controlWeather, d.controlWeather,
                "Seasons decide when it rains, storms or stays dry.", v -> c.controlWeather = v));

        // --- Snow & ice ---
        ConfigCategory snow = b.getOrCreateCategory(t("Snow & Ice"));
        snow.addEntry(e.startEnumSelector(t("Snow destruction"), DestructionMode.class, c.snowDestruction)
                .setDefaultValue(d.snowDestruction)
                .setTooltip(t("OFF: snow never breaks blocks."), t("WEAK_BLOCKS: glass and placed leaves break under a full roof load."),
                        t("FULL_COLLAPSE: roofs fail by material and span, and collapses spread. Most realistic, most CPU."))
                .setSaveConsumer(v -> c.snowDestruction = v).build());
        snow.addEntry(bool(e, "Snow builds up", c.snowAccumulation, d.snowAccumulation, "Snow settles in layers.", v -> c.snowAccumulation = v));
        snow.addEntry(bool(e, "Avalanches", c.avalanches, d.avalanches, "Big slides off natural slopes run downhill.", v -> c.avalanches = v));
        snow.addEntry(bool(e, "Unsupported snow falls", c.snowBlockGravity, d.snowBlockGravity,
                "Dig under snow blocks and they fall like sand. Turn off to keep igloo roofs up.", v -> c.snowBlockGravity = v));
        snow.addEntry(bool(e, "Ice forms from the shore", c.ice, d.ice, "Thin ice that thickens into vanilla ice.", v -> c.ice = v));
        snow.addEntry(bool(e, "Icicles", c.icicles, d.icicles, "Icicles grow under snowy ledges when sun or a warm house melts the snow.", v -> c.icicles = v));
        snow.addEntry(e.startIntSlider(t("Icicle max length (blocks)"), c.icicleMaxLength, 1, 8).setDefaultValue(d.icicleMaxLength)
                .setSaveConsumer(v -> c.icicleMaxLength = v).build());
        snow.addEntry(e.startFloatField(t("Snowfall rate"), c.snowRate).setDefaultValue(d.snowRate).setMin(0).setMax(10)
                .setSaveConsumer(v -> c.snowRate = v).build());
        snow.addEntry(e.startIntSlider(t("Max snow depth (layers)"), c.maxSnowDepthLayers, 8, 128).setDefaultValue(d.maxSnowDepthLayers)
                .setTooltip(t("8 layers = 1 block. Wind drifts can reach twice this behind walls."))
                .setSaveConsumer(v -> c.maxSnowDepthLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Roof capacity (layers)"), c.roofCapacityLayers, 1, 64).setDefaultValue(d.roofCapacityLayers)
                .setSaveConsumer(v -> c.roofCapacityLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Powder slope (layers/block)"), c.slideDifferenceLayers, 1, 16).setDefaultValue(d.slideDifferenceLayers)
                .setTooltip(t("Steepest slope cold snow holds: a pile more than this taller than its neighbour slides. 8 = 45 degrees."))
                .setSaveConsumer(v -> c.slideDifferenceLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Wet snow slope (layers/block)"), c.wetSlideDifferenceLayers, 1, 16).setDefaultValue(d.wetSlideDifferenceLayers)
                .setTooltip(t("The same for wet snow near melting, which slumps lower. 5 = about 30 degrees."))
                .setSaveConsumer(v -> c.wetSlideDifferenceLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Ledge hold (layers)"), c.corniceLayers, 0, 64).setDefaultValue(d.corniceLayers)
                .setTooltip(t("Snow a flat edge holds before spilling over. Stair roofs always shed."))
                .setSaveConsumer(v -> c.corniceLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Snow held by tree crowns (layers)"), c.canopySnowLayers, 0, 16).setDefaultValue(d.canopySnowLayers)
                .setTooltip(t("More than this drops through the branches to the ground below."))
                .setSaveConsumer(v -> c.canopySnowLayers = v).build());
        snow.addEntry(bool(e, "Snow settles", c.snowSettling, d.snowSettling,
                "Deep snow packs down under its own weight, so the snowpack levels off.", v -> c.snowSettling = v));
        snow.addEntry(e.startIntSlider(t("Avalanche fracture radius"), c.avalancheReleaseRadius, 0, 48).setDefaultValue(d.avalancheReleaseRadius)
                .setTooltip(t("How far the crack runs across a loaded slope: the whole slab inside it comes down."))
                .setSaveConsumer(v -> c.avalancheReleaseRadius = v).build());
        snow.addEntry(e.startIntSlider(t("Avalanche slab depth (layers)"), c.avalancheSlabLayers, 1, 32).setDefaultValue(d.avalancheSlabLayers)
                .setSaveConsumer(v -> c.avalancheSlabLayers = v).build());
        snow.addEntry(e.startIntSlider(t("Avalanche size limit (columns)"), c.avalancheMaxCells, 16, 2000).setDefaultValue(d.avalancheMaxCells)
                .setSaveConsumer(v -> c.avalancheMaxCells = v).build());
        snow.addEntry(e.startIntSlider(t("Avalanches at once"), c.maxActiveAvalanches, 0, 64).setDefaultValue(d.maxActiveAvalanches)
                .setTooltip(t("How many avalanches can run at the same time. 0 turns them off."))
                .setSaveConsumer(v -> c.maxActiveAvalanches = v).build());
        snow.addEntry(e.startIntSlider(t("Avalanche trigger (layers)"), c.avalancheTriggerLayers, 1, 64).setDefaultValue(d.avalancheTriggerLayers)
                .setSaveConsumer(v -> c.avalancheTriggerLayers = v).build());
        snow.addEntry(e.startFloatField(t("Avalanche tree-snapping force"), c.avalancheTreeForce).setDefaultValue(d.avalancheTreeForce)
                .setMin(0).setMax(10000)
                .setTooltip(t("Energy (snow layers x speed squared) an avalanche spends to snap a tree. Smaller ones are stopped by trees."))
                .setSaveConsumer(v -> c.avalancheTreeForce = v).build());
        snow.addEntry(bool(e, "Avalanche rubble", c.avalancheRubble, d.avalancheRubble,
                "Trees and smashed blocks are buried in the avalanche deposit and left as rubble when it melts.", v -> c.avalancheRubble = v));

        // --- Meltwater ---
        ConfigCategory melt = b.getOrCreateCategory(t("Meltwater"));
        melt.addEntry(bool(e, "Snowmelt runoff", c.meltRunoff, d.meltRunoff,
                "Rain and melting snow run downhill as passing streams of flowing water, fill hollows and flood river banks, then dry up.", v -> c.meltRunoff = v));
        melt.addEntry(e.startFloatField(t("Meltwater per snow layer"), c.meltwaterPerLayer).setDefaultValue(d.meltwaterPerLayer).setMin(0).setMax(8)
                .setTooltip(t("8 = one block of water. Fresh snow is about 10:1 snow to water, so 0.1 is realistic."))
                .setSaveConsumer(v -> c.meltwaterPerLayer = v).build());
        melt.addEntry(e.startFloatField(t("Pond drying speed"), c.runoffDryRate).setDefaultValue(d.runoffDryRate).setMin(0).setMax(20)
                .setSaveConsumer(v -> c.runoffDryRate = v).build());
        melt.addEntry(bool(e, "Floods wash things away", c.floodScour, d.floodScour,
                "Running meltwater and rising rivers wash away snow and carry leaf piles to the shore.", v -> c.floodScour = v));
        melt.addEntry(e.startFloatField(t("River drain speed"), c.riverDrainRate).setDefaultValue(d.riverDrainRate).setMin(0).setMax(20)
                .setTooltip(t("How fast flooded rivers and lakes drain downstream toward the sea. Higher water drains faster."))
                .setSaveConsumer(v -> c.riverDrainRate = v).build());
        melt.addEntry(bool(e, "Wood rots in water", c.woodRot, d.woodRot,
                "Flooded wood rots: planks fastest, logs slowly. Rotten wood crumbles if it stays wet.", v -> c.woodRot = v));
        melt.addEntry(e.startFloatField(t("Wood rot speed"), c.woodRotRate).setDefaultValue(d.woodRotRate).setMin(0).setMax(1000)
                .setSaveConsumer(v -> c.woodRotRate = v).build());
        melt.addEntry(bool(e, "Structures collapse", c.structuralCollapse, d.structuralCollapse,
                "When rot or an avalanche takes out supports, what they held up falls. FULL_COLLAPSE also fails overlong spans.",
                v -> c.structuralCollapse = v));
        melt.addEntry(e.startIntField(t("Max meltwater blocks"), c.maxRunoffBlocks).setDefaultValue(d.maxRunoffBlocks).setMin(0).setMax(500000)
                .setSaveConsumer(v -> c.maxRunoffBlocks = v).build());
        melt.addEntry(e.startIntSlider(t("Runoff particles per tick"), c.runoffParcelsPerTick, 0, 2048).setDefaultValue(d.runoffParcelsPerTick)
                .setTooltip(t("Performance: how many runoff water particles move a block downhill each tick. Too few and streams run slowly."))
                .setSaveConsumer(v -> c.runoffParcelsPerTick = v).build());

        // --- Building ---
        ConfigCategory build = b.getOrCreateCategory(t("Building"));
        build.addEntry(bool(e, "Building stress", c.buildingStress, d.buildingStress,
                "Overhangs and spans past what their material carries creak, shed dust and crack. Prop them up in time or the whole overhang falls.",
                v -> c.buildingStress = v));
        build.addEntry(bool(e, "Also in Creative", c.buildingStressInCreative, d.buildingStressInCreative,
                "For testing builds: Creative players are normally exempt.", v -> c.buildingStressInCreative = v));
        build.addEntry(e.startFloatField(t("Time to prop it up (seconds)"), c.stressGraceSeconds).setDefaultValue(d.stressGraceSeconds).setMin(3).setMax(600)
                .setTooltip(t("For an overhang one block past its limit. Two blocks past holds half as long, and so on, down to 3 seconds."))
                .setSaveConsumer(v -> c.stressGraceSeconds = v).build());
        build.addEntry(e.startIntSlider(t("Wood span"), c.spanWood, 1, 64).setDefaultValue(d.spanWood)
                .setTooltip(t("Blocks of horizontal span from the nearest pillar, wall or ground. Also planks, wool and other light blocks."))
                .setSaveConsumer(v -> c.spanWood = v).build());
        build.addEntry(e.startIntSlider(t("Log span"), c.spanLogs, 1, 64).setDefaultValue(d.spanLogs)
                .setSaveConsumer(v -> c.spanLogs = v).build());
        build.addEntry(e.startIntSlider(t("Stone span"), c.spanStone, 1, 64).setDefaultValue(d.spanStone)
                .setTooltip(t("Stone, brick, deepslate, iron: anything with blast resistance 6 or more."))
                .setSaveConsumer(v -> c.spanStone = v).build());
        build.addEntry(e.startIntSlider(t("Glass span"), c.spanFragile, 1, 64).setDefaultValue(d.spanFragile)
                .setTooltip(t("Glass and placed leaves."))
                .setSaveConsumer(v -> c.spanFragile = v).build());

        // --- Wind & leaves ---
        ConfigCategory wind = b.getOrCreateCategory(t("Wind & Leaves"));
        wind.addEntry(bool(e, "Falling leaves", c.leaves, d.leaves, "Autumn leaves fall and pile up.", v -> c.leaves = v));
        wind.addEntry(bool(e, "Wind drifts", c.windDrifts, d.windDrifts, "Wind moves snow off open ground into drifts behind walls.", v -> c.windDrifts = v));
        wind.addEntry(e.startFloatField(t("Leaf fall rate"), c.leafRate).setDefaultValue(d.leafRate).setMin(0).setMax(10)
                .setSaveConsumer(v -> c.leafRate = v).build());
        wind.addEntry(e.startFloatField(t("Storm wind strength"), c.stormWind).setDefaultValue(d.stormWind).setMin(0).setMax(3)
                .setTooltip(t("How hard storms move snow and leaves and drive fire. 1 = realistic (gales strip trees and drift snow in sheets), 0 = no stronger than a breeze. Above 1 costs more CPU."))
                .setSaveConsumer(v -> c.stormWind = v).build());

        // --- Water ---
        ConfigCategory water = b.getOrCreateCategory(t("Water"));
        water.addEntry(e.startEnumSelector(t("Water simulation"), WaterMode.class, c.waterSimulation).setDefaultValue(d.waterSimulation)
                .setTooltip(t("FULL_SIM: finite water. Everything above sea level flows downhill, drains, evaporates and is refilled by rain."),
                        t("NEAR_PLAYER: rivers rise and fall with the weather; meltwater ponds. OFF: vanilla water."))
                .setSaveConsumer(v -> c.waterSimulation = v).build());
        water.addEntry(e.startFloatField(t("Rain amount"), c.rainRate).setDefaultValue(d.rainRate).setMin(0).setMax(20)
                .setTooltip(t("Finite water: how much water rain brings (1 = an eighth of a block a day, double in thunderstorms)."))
                .setSaveConsumer(v -> c.rainRate = v).build());
        water.addEntry(e.startFloatField(t("Evaporation"), c.evaporationRate).setDefaultValue(d.evaporationRate).setMin(0).setMax(20)
                .setTooltip(t("Finite water: how fast open water dries up in sun and heat. Covered or dark water never evaporates."))
                .setSaveConsumer(v -> c.evaporationRate = v).build());
        water.addEntry(bool(e, "Infinite water outdoors", c.outdoorInfiniteWater, d.outdoorInfiniteWater,
                "Finite water: let two sources make a third out in the open too. Under cover it always works.", v -> c.outdoorInfiniteWater = v));
        water.addEntry(e.startIntField(t("Water cells per tick"), c.waterCellsPerTick).setDefaultValue(d.waterCellsPerTick).setMin(0).setMax(100000)
                .setTooltip(t("Performance: how much water moves each tick."))
                .setSaveConsumer(v -> c.waterCellsPerTick = v).build());
        water.addEntry(e.startIntField(t("Max water cells"), c.maxWaterCells).setDefaultValue(d.maxWaterCells).setMin(0).setMax(2_000_000)
                .setTooltip(t("Finite water: cap on tracked water cells. Past it, new water soaks into the ground."))
                .setSaveConsumer(v -> c.maxWaterCells = v).build());
        water.addEntry(e.startIntSlider(t("Max river rise"), c.maxRiverRise, 0, 2).setDefaultValue(d.maxRiverRise)
                .setSaveConsumer(v -> c.maxRiverRise = v).build());
        water.addEntry(e.startIntSlider(t("Max river drop"), c.maxRiverDrop, 0, 2).setDefaultValue(d.maxRiverDrop)
                .setSaveConsumer(v -> c.maxRiverDrop = v).build());
        water.addEntry(e.startIntField(t("Protected pond size"), c.smallPondSize).setDefaultValue(d.smallPondSize).setMin(0).setMax(2048)
                .setTooltip(t("Near-player mode: water bodies with fewer surface blocks never drop in droughts."))
                .setSaveConsumer(v -> c.smallPondSize = v).build());
        water.addEntry(e.startIntField(t("Max flood blocks"), c.maxFloodBlocks).setDefaultValue(d.maxFloodBlocks).setMin(0).setMax(100000)
                .setSaveConsumer(v -> c.maxFloodBlocks = v).build());

        // --- Fire & survival ---
        ConfigCategory survival = b.getOrCreateCategory(t("Fire & Survival"));
        survival.addEntry(bool(e, "Wind drives fire", c.windFire, d.windFire, "Fire races downwind, barely creeps upwind, and gales throw embers ahead of it.", v -> c.windFire = v));
        survival.addEntry(bool(e, "Wildfires", c.wildfires, d.wildfires, "Dry lightning; fire runs downwind until it reaches water.", v -> c.wildfires = v));
        survival.addEntry(bool(e, "Blizzard damage", c.blizzardDamage, d.blizzardDamage, "Exposed players freeze in blizzards.", v -> c.blizzardDamage = v));
        survival.addEntry(e.startFloatField(t("Blizzard hunger multiplier"), c.blizzardHungerMultiplier).setDefaultValue(d.blizzardHungerMultiplier)
                .setMin(1).setMax(10).setSaveConsumer(v -> c.blizzardHungerMultiplier = v).build());
        survival.addEntry(bool(e, "Nothing grows in winter", c.winterDormancy, d.winterDormancy, "Crops and saplings pause unless lit like a greenhouse.", v -> c.winterDormancy = v));
        survival.addEntry(e.startIntSlider(t("Greenhouse light level"), c.greenhouseLight, 0, 15).setDefaultValue(d.greenhouseLight)
                .setSaveConsumer(v -> c.greenhouseLight = v).build());

        // --- Temperature ---
        ConfigCategory heat = b.getOrCreateCategory(t("Temperature"));
        heat.addEntry(bool(e, "Temperature", c.temperature, d.temperature,
                "Fires, furnaces and lava heat rooms and conduct through blocks; snow melts off heated roofs.", v -> c.temperature = v));
        heat.addEntry(bool(e, "Campfire smoke", c.smoke, d.smoke, "Smoke fills a closed room from the ceiling down; a chimney lets it out.", v -> c.smoke = v));
        heat.addEntry(bool(e, "Smoke hurts", c.smokeDamage, d.smokeDamage, "Breathing thick smoke costs half a heart every two seconds.", v -> c.smokeDamage = v));
        heat.addEntry(bool(e, "Lava makes glass", c.lavaGlass, d.lavaGlass, "Sand touching lava fuses into glass.", v -> c.lavaGlass = v));
        heat.addEntry(bool(e, "Mobs feel the weather", c.mobTemperature, d.mobTemperature,
                "Skeletons in a blizzard freeze into strays; zombies in desert sun dry into husks.", v -> c.mobTemperature = v));
        heat.addEntry(bool(e, "Animals seek shade", c.animalsSeekShade, d.animalsSeekShade, "On hot afternoons the herd stands under a tree.", v -> c.animalsSeekShade = v));
        heat.addEntry(e.startFloatField(t("Freezing temperature (C)"), c.freezingTemperature).setDefaultValue(d.freezingTemperature)
                .setMin(-80).setMax(20).setTooltip(t("Out in the open below this, you freeze even without a blizzard. Leather armour protects."))
                .setSaveConsumer(v -> c.freezingTemperature = v).build());
        heat.addEntry(e.startFloatField(t("Husk temperature (C)"), c.huskTemperature).setDefaultValue(d.huskTemperature)
                .setMin(-20).setMax(100).setSaveConsumer(v -> c.huskTemperature = v).build());
        heat.addEntry(e.startFloatField(t("Shade temperature (C)"), c.shadeTemperature).setDefaultValue(d.shadeTemperature)
                .setMin(-20).setMax(100).setSaveConsumer(v -> c.shadeTemperature = v).build());
        heat.addEntry(e.startIntField(t("Heat blocks per tick"), c.heatCellsPerTick).setDefaultValue(d.heatCellsPerTick).setMin(0).setMax(100_000)
                .setTooltip(t("Performance: how fast heat spreads through blocks.")).setSaveConsumer(v -> c.heatCellsPerTick = v).build());
        heat.addEntry(e.startIntField(t("Max heat blocks"), c.maxHeatCells).setDefaultValue(d.maxHeatCells).setMin(0).setMax(1_000_000)
                .setSaveConsumer(v -> c.maxHeatCells = v).build());

        // --- Visuals (client) ---
        ConfigCategory visuals = b.getOrCreateCategory(t("Visuals"));
        visuals.addEntry(bool(e, "Seasonal colours", c.seasonalColors, d.seasonalColors, "Leaves turn in autumn, grass yellows in drought.", v -> c.seasonalColors = v));
        visuals.addEntry(bool(e, "Slanted rain & snow", c.slantedPrecipitation, d.slantedPrecipitation, "Precipitation leans with the wind.", v -> c.slantedPrecipitation = v));
        visuals.addEntry(bool(e, "Wind particles", c.windParticles, d.windParticles, "Blowing leaves and blowing snow.", v -> c.windParticles = v));
        visuals.addEntry(e.startEnumSelector(t("Temperature unit"), SeasonsConfig.TemperatureUnit.class, c.temperatureUnit)
                .setDefaultValue(d.temperatureUnit).setSaveConsumer(v -> c.temperatureUnit = v).build());
        visuals.addEntry(bool(e, "Temperature display", c.temperatureHud, d.temperatureHud, "Season, day and the temperature where you stand.", v -> c.temperatureHud = v));
        visuals.addEntry(bool(e, "Hot stone glows", c.heatTint, d.heatTint, "Stone next to lava turns a little red.", v -> c.heatTint = v));
        visuals.addEntry(bool(e, "Thermals", c.thermals, d.thermals, "Hot ground lifts a gliding elytra, cold ground sinks it.", v -> c.thermals = v));

        // --- Performance ---
        ConfigCategory perf = b.getOrCreateCategory(t("Performance"));
        perf.addEntry(e.startFloatField(t("Columns per chunk per tick"), c.columnsPerChunkPerTick).setDefaultValue(d.columnsPerChunkPerTick)
                .setMin(0).setMax(8)
                .setTooltip(t("How much weather work each loaded chunk does per tick."), t("Higher = faster snow/melt/floods, more CPU."))
                .setSaveConsumer(v -> c.columnsPerChunkPerTick = v).build());
        perf.addEntry(e.startIntSlider(t("Fast-forward radius"), c.simulationRadius, 1, 256).setDefaultValue(d.simulationRadius)
                .setTooltip(t("Blocks around you that /seasons simulate works on."))
                .setSaveConsumer(v -> c.simulationRadius = v).build());
        perf.addEntry(e.startIntSlider(t("Wind carries per tick"), c.maxWindCarriesPerTick, 0, 512).setDefaultValue(d.maxWindCarriesPerTick)
                .setSaveConsumer(v -> c.maxWindCarriesPerTick = v).build());

        b.setSavingRunnable(() -> {
            MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
            if (newDays[0] != c.daysPerSeason) {
                if (server != null) {
                    int dps = newDays[0];
                    server.execute(() -> WeatherController.setDaysPerSeason(server, dps));
                } else {
                    c.daysPerSeason = newDays[0];
                }
            }
            SeasonsConfig.save();
            if (server != null) server.execute(() -> WeatherController.syncAll(server));
        });
        return b.build();
    }

    private static me.shedaniel.clothconfig2.api.AbstractConfigListEntry<Boolean> bool(ConfigEntryBuilder e, String name, boolean value,
                                                                                    boolean def, String tip, Consumer<Boolean> save) {
        return e.startBooleanToggle(t(name), value).setDefaultValue(def).setTooltip(t(tip)).setSaveConsumer(save).build();
    }
}
