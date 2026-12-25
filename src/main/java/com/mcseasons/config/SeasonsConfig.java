package com.mcseasons.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mcseasons.SeasonsMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * All player-facing settings. Stored in config/mcseasons.json and editable in game
 * with /seasons config <key> <value>.
 */
public class SeasonsConfig {
    public enum DestructionMode { OFF, WEAK_BLOCKS, FULL_COLLAPSE }
    public enum WaterMode { OFF, NEAR_PLAYER, FULL_SIM }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("mcseasons.json");
    private static SeasonsConfig instance = new SeasonsConfig();

    // --- Time ---
    public int daysPerSeason = 8;
    public boolean controlWeather = true;

    // --- Performance ---
    /** Random columns each ticking chunk simulates per tick (fractions allowed). Higher = faster weather, more CPU. */
    public float columnsPerChunkPerTick = 0.3f;
    /** Radius used by /seasons simulate and /seasons snowstats. */
    public int simulationRadius = 48;
    public int maxWindCarriesPerTick = 64;

    // --- Realism / destruction ---
    /** OFF: snow never breaks blocks. WEAK_BLOCKS: glass and placed leaves break. FULL_COLLAPSE: roofs fail by span and material. */
    public DestructionMode snowDestruction = DestructionMode.WEAK_BLOCKS;
    /**
     * OFF; NEAR_PLAYER (rivers rise and fall with the water balance, meltwater ponds); FULL_SIM
     * (finite water: everything above sea level flows downhill, drains, evaporates and is refilled by rain).
     */
    public WaterMode waterSimulation = WaterMode.FULL_SIM;
    /** Bumped when a default changes in a way old config files should pick up (files without it read as 0). */
    public int configVersion = 0;

    // --- Feature toggles ---
    public boolean leaves = true;
    public boolean snowAccumulation = true;
    public boolean windDrifts = true;
    public boolean avalanches = true;
    /** Snow blocks and layers with nothing under them fall when something nearby changes. */
    public boolean snowBlockGravity = true;
    public boolean ice = true;
    /** Icicles grow under snowy ledges when sun or heat melts the snow in freezing air. */
    public boolean icicles = true;
    public boolean wildfires = true;
    public boolean blizzardDamage = true;
    public boolean winterDormancy = true;
    public boolean seasonalColors = true;
    /** Client: rain and snow lean with the wind. */
    public boolean slantedPrecipitation = true;
    /** Client: ambient leaves blowing off trees and out of piles. */
    public boolean windParticles = true;

    // --- Snow ---
    public float snowRate = 1.0f;
    public int maxSnowDepthLayers = 32;
    /** Layers a flat roof holds before it breaks. */
    public int roofCapacityLayers = 8;
    /**
     * Steepest slope cold powder holds, in layers of height per block (8 = 45 degrees). A pile
     * more than this taller than its neighbour slides.
     */
    public int slideDifferenceLayers = 8;
    /** The same for wet snow near melting, which slumps at a gentler angle (5 = about 30 degrees). */
    public int wetSlideDifferenceLayers = 5;
    /** Layers a non-steep edge holds before snow spills over it. */
    public int corniceLayers = 8;
    /** Snow a tree crown holds before the rest drops through the branches to the ground. */
    public int canopySnowLayers = 2;
    /** Deep snow settles under its own weight, so a snowpack levels off instead of growing forever. */
    public boolean snowSettling = true;
    /** A slab avalanche's fracture runs this far across the slope from the break. */
    public int avalancheReleaseRadius = 16;
    /** Snow at least this deep (layers) on a steep slope goes when the slab releases. */
    public int avalancheSlabLayers = 4;
    /** Most columns of snow one avalanche can carry at once. */
    public int avalancheMaxCells = 400;
    /** Layers that must spill at once off natural terrain to start an avalanche. */
    public int avalancheTriggerLayers = 6;
    public int maxActiveAvalanches = 4;
    /** Longest an icicle grows, in blocks. */
    public int icicleMaxLength = 3;

    // --- Leaves ---
    public float leafRate = 1.0f;

    // --- Water ---
    public int maxFloodBlocks = 6000;
    public int maxRiverRise = 2;
    public int maxRiverDrop = 2;
    /** NEAR_PLAYER: water bodies smaller than this (surface blocks) never drop in a drought (farm holes, pools, fountains). */
    public int smallPondSize = 200;
    /** Melting snow runs downhill as streams and pools in valleys and on river banks. */
    public boolean meltRunoff = true;
    /** Water units (8 = one block) each melted snow layer makes. Real snow is mostly air: 0.3-0.5 looks right. */
    /** Fresh snow is about 10:1 snow to water: one layer (1/8 block) melts to 0.1 of a water level. */
    public float meltwaterPerLayer = 0.1f;
    /** Cap on meltwater pond and stream blocks in the world. */
    public int maxRunoffBlocks = 20000;
    /** Performance: meltwater parcels traced downhill per tick. */
    public int runoffParcelsPerTick = 48;
    /** How fast meltwater ponds soak away and evaporate (1 = normal). */
    public float runoffDryRate = 1.0f;
    /** Finite water: how hard it rains (1 = an eighth of a block of water per day of rain, double in thunderstorms). */
    public float rainRate = 1.0f;
    /** Finite water: how fast open water evaporates in sun and heat (1 = about a block a week in summer). */
    public float evaporationRate = 1.0f;
    /** Finite water performance: water cells moved per tick. */
    public int waterCellsPerTick = 512;
    /** Finite water: cap on tracked water cells. */
    public int maxWaterCells = 200000;
    /** Finite water: allow vanilla's two-sources-make-a-third rule out in the open too (it always works under cover). */
    public boolean outdoorInfiniteWater = false;
    /** Flood water and runoff wash away leaf piles (stranding them on the shore) and snow. */
    public boolean floodScour = true;
    /** How fast raised rivers and lakes drain downstream toward the sea; higher water drains faster (1 = normal). */
    public float riverDrainRate = 1.0f;

    // --- Avalanche debris ---
    /** Energy (snow layers x speed squared) an avalanche spends to snap a tree in its path and carry it off. */
    public float avalancheTreeForce = 60f;
    /** Trees and smashed blocks are carried along and buried in the deposit; they come out as rubble when it melts. */
    public boolean avalancheRubble = true;

    // --- Wood rot ---
    /** Wood that stands in water rots (planks fastest), turns to rotten wood and finally crumbles. */
    public boolean woodRot = true;
    /** 1 = real-ish: a plank with one face in flood water rots through in about 3 years. 10 = ten times faster. */
    public float woodRotRate = 1.0f;
    /** Parts of a structure that lose their support (rot, avalanches) fall. With FULL_COLLAPSE, overlong spans fail too. */
    public boolean structuralCollapse = true;

    // --- Survival ---
    public float blizzardHungerMultiplier = 2.0f;
    /** Block light that lets crops keep growing in winter (greenhouses). */
    public int greenhouseLight = 10;

    public static SeasonsConfig get() { return instance; }

    public static void load() {
        try {
            if (Files.exists(PATH)) {
                try (Reader r = Files.newBufferedReader(PATH)) {
                    SeasonsConfig loaded = GSON.fromJson(r, SeasonsConfig.class);
                    if (loaded != null) instance = loaded;
                }
            }
        } catch (Exception e) {
            SeasonsMod.LOGGER.error("Failed to read mcseasons.json, using defaults", e);
        }
        if (instance.configVersion < 2) {
            // FULL_SIM used to be a placeholder; configs from then get the real thing.
            if (instance.waterSimulation == WaterMode.NEAR_PLAYER) instance.waterSimulation = WaterMode.FULL_SIM;
            instance.configVersion = 2;
        }
        if (instance.configVersion < 3) {
            // Meltwater used to be 2:1; real fresh snow is about 10:1.
            if (instance.meltwaterPerLayer == 0.5f) instance.meltwaterPerLayer = 0.1f;
            instance.configVersion = 3;
        }
        if (instance.configVersion < 4) {
            // Avalanche force became energy (layers x speed squared) with slab avalanches.
            if (instance.avalancheTreeForce == 150f) instance.avalancheTreeForce = 60f;
            instance.configVersion = 4;
        }
        if (instance.configVersion < 5) {
            // The slide rule was 2 layers per block (14 degrees); real snow holds 30-45 degrees.
            if (instance.slideDifferenceLayers == 2) instance.slideDifferenceLayers = 8;
            instance.configVersion = 5;
        }
        if (instance.configVersion < 6) {
            // Small ponds used to dry out completely; now they're protected and this is the floor.
            if (instance.smallPondSize == 48) instance.smallPondSize = 200;
            instance.configVersion = 6;
        }
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(PATH.getParent());
            try (Writer w = Files.newBufferedWriter(PATH)) { GSON.toJson(instance, w); }
        } catch (Exception e) {
            SeasonsMod.LOGGER.error("Failed to write mcseasons.json", e);
        }
    }

    public boolean waterEnabled() { return waterSimulation != WaterMode.OFF; }

    // ---- reflection helpers for the /seasons config command ----

    public static List<String> keys() {
        List<String> out = new ArrayList<>();
        for (Field f : SeasonsConfig.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) out.add(f.getName());
        }
        return out;
    }

    public static String getValue(String key) throws ReflectiveOperationException {
        return String.valueOf(SeasonsConfig.class.getField(key).get(instance));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void setValue(String key, String raw) throws ReflectiveOperationException {
        Field f = SeasonsConfig.class.getField(key);
        Class<?> t = f.getType();
        Object v;
        if (t == int.class) v = Integer.parseInt(raw);
        else if (t == float.class) v = Float.parseFloat(raw);
        else if (t == boolean.class) v = Boolean.parseBoolean(raw);
        else if (t.isEnum()) v = Enum.valueOf((Class<Enum>) t, raw.toUpperCase());
        else v = raw;
        f.set(instance, v);
        save();
    }
}
