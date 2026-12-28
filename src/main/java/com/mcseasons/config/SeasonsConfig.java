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
    public enum TemperatureUnit { CELSIUS, FAHRENHEIT }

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
    /**
     * How hard storms work on snow, leaves and fire: 1 = realistic (gales strip trees and drift
     * snow in sheets), 0 = storms move things no faster than a breeze. Above 1 costs more CPU.
     */
    public float stormWind = 1.0f;
    /** Wind steers fire: flames race downwind, barely creep upwind, and gales throw embers ahead. */
    public boolean windFire = true;

    // --- Water ---
    public int maxFloodBlocks = 6000;
    public int maxRiverRise = 2;
    public int maxRiverDrop = 2;
    /** NEAR_PLAYER: water bodies smaller than this (surface blocks) never drop in a drought (farm holes, pools, fountains). */
    public int smallPondSize = 200;
    /** Melting snow runs downhill as streams and pools in valleys and on river banks. */
    public boolean meltRunoff = true;
    /** Water units (8 = one block) each melted snow layer makes. Fresh snow is about 10:1 snow to water: one layer (1/8 block) melts to 0.1 of a water level. */
    public float meltwaterPerLayer = 0.1f;
    /** Cap on meltwater pond blocks, and separately on flowing runoff blocks shown, in the world. */
    public int maxRunoffBlocks = 20000;
    /** Performance: runoff water particles moved a block downhill per tick. */
    public int runoffParcelsPerTick = 256;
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

    // --- Building ---
    /**
     * Overhangs and spans past what their material carries creak, shed dust and crack when a player
     * builds or removes a support; if not propped up in time, the whole overhang falls.
     */
    public boolean buildingStress = true;
    /** Building stress also applies to players in Creative (for testing builds). */
    public boolean buildingStressInCreative = false;
    /** Seconds an overhang one block past its limit holds; two blocks past holds half as long, and so on (at least 3 s). */
    public float stressGraceSeconds = 15f;
    /** Blocks of horizontal span from the nearest support: planks and other light blocks. */
    public int spanWood = 6;
    public int spanLogs = 8;
    /** Stone, brick, deepslate, iron: anything with blast resistance 6 or more. */
    public int spanStone = 12;
    /** Glass and placed leaves. */
    public int spanFragile = 3;

    // --- Survival ---
    public float blizzardHungerMultiplier = 2.0f;
    /** Block light that lets crops keep growing in winter (greenhouses). */
    public int greenhouseLight = 10;

    // --- Temperature ---
    /** Heat from fires, furnaces and lava warms rooms and conducts through blocks; snow on a heated roof melts. */
    public boolean temperature = true;
    /** Client and commands: how temperatures are shown. */
    public TemperatureUnit temperatureUnit = TemperatureUnit.CELSIUS;
    /** Performance: blocks of the heat field updated per tick. */
    public int heatCellsPerTick = 4000;
    /** Cap on blocks the heat field tracks. */
    public int maxHeatCells = 60000;
    /** Campfire smoke fills a closed room from the ceiling down; a chimney or an opening lets it out. */
    public boolean smoke = true;
    /** Breathing thick smoke hurts. */
    public boolean smokeDamage = true;
    /** Client: hot ground (lava) lifts a gliding elytra, cold ground (ice, snow) sinks it. */
    public boolean thermals = true;
    /** Sand touching lava fuses into glass. */
    public boolean lavaGlass = true;
    /** Skeletons in a blizzard freeze into strays; zombies in hot sun dry into husks. */
    public boolean mobTemperature = true;
    /** Cows, sheep, pigs and horses walk into the shade on hot afternoons. */
    public boolean animalsSeekShade = true;
    /** Exposed players start to freeze below this air temperature (C), blizzard or not. */
    public float freezingTemperature = -20f;
    /** Zombies dry into husks in sun at or above this air temperature (C). */
    public float huskTemperature = 30f;
    /** Animals look for shade at midday at or above this air temperature (C). */
    public float shadeTemperature = 24f;
    /** Client: season, day and the temperature where you stand, in the corner of the screen. */
    public boolean temperatureHud = true;
    /** Client: stone next to lava glows a little red. */
    public boolean heatTint = true;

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
        if (instance.configVersion < 7) {
            // Runoff became particles that move a block per step instead of whole traces.
            if (instance.runoffParcelsPerTick == 48) instance.runoffParcelsPerTick = 256;
            instance.configVersion = 7;
        }
        save();
    }

    public static void save() {
        clampAll(); // the settings screen writes fields directly: keep them in range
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

    /** Allowed range of each number setting; any number not listed must be 0 or more and at most a million. */
    private static final java.util.Map<String, double[]> RANGES = java.util.Map.ofEntries(
            java.util.Map.entry("daysPerSeason", new double[]{1, 365}),
            java.util.Map.entry("stormWind", new double[]{0, 3}),
            java.util.Map.entry("columnsPerChunkPerTick", new double[]{0, 16}),
            java.util.Map.entry("simulationRadius", new double[]{1, 256}),
            java.util.Map.entry("maxSnowDepthLayers", new double[]{1, 256}),
            java.util.Map.entry("roofCapacityLayers", new double[]{1, 256}),
            java.util.Map.entry("slideDifferenceLayers", new double[]{1, 16}),
            java.util.Map.entry("wetSlideDifferenceLayers", new double[]{1, 16}),
            java.util.Map.entry("corniceLayers", new double[]{0, 64}),
            java.util.Map.entry("canopySnowLayers", new double[]{0, 64}),
            java.util.Map.entry("avalancheReleaseRadius", new double[]{1, 64}),
            java.util.Map.entry("avalancheSlabLayers", new double[]{1, 256}),
            java.util.Map.entry("avalancheMaxCells", new double[]{1, 4096}),
            java.util.Map.entry("avalancheTriggerLayers", new double[]{1, 256}),
            java.util.Map.entry("maxActiveAvalanches", new double[]{0, 64}),
            java.util.Map.entry("icicleMaxLength", new double[]{1, 16}),
            java.util.Map.entry("maxRiverRise", new double[]{0, 16}),
            java.util.Map.entry("maxRiverDrop", new double[]{0, 16}),
            java.util.Map.entry("smallPondSize", new double[]{0, 2048}),
            java.util.Map.entry("meltwaterPerLayer", new double[]{0, 8}),
            java.util.Map.entry("waterCellsPerTick", new double[]{0, 100_000}),
            java.util.Map.entry("maxWaterCells", new double[]{0, 2_000_000}),
            java.util.Map.entry("woodRotRate", new double[]{0, 1000}),
            java.util.Map.entry("stressGraceSeconds", new double[]{3, 600}),
            java.util.Map.entry("spanWood", new double[]{1, 64}),
            java.util.Map.entry("spanLogs", new double[]{1, 64}),
            java.util.Map.entry("spanStone", new double[]{1, 64}),
            java.util.Map.entry("spanFragile", new double[]{1, 64}),
            java.util.Map.entry("greenhouseLight", new double[]{0, 15}),
            java.util.Map.entry("heatCellsPerTick", new double[]{0, 100_000}),
            java.util.Map.entry("maxHeatCells", new double[]{0, 1_000_000}),
            java.util.Map.entry("freezingTemperature", new double[]{-80, 20}),
            java.util.Map.entry("huskTemperature", new double[]{-20, 100}),
            java.util.Map.entry("shadeTemperature", new double[]{-20, 100}));

    private static double[] range(String key) {
        return RANGES.getOrDefault(key, new double[]{0, 1_000_000});
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void setValue(String key, String raw) throws ReflectiveOperationException {
        if (key.equals("configVersion")) throw new IllegalArgumentException("configVersion is managed by the mod");
        Field f = SeasonsConfig.class.getField(key);
        Class<?> t = f.getType();
        Object v;
        if (t == int.class || t == float.class) {
            double d = Double.parseDouble(raw);
            double[] r = range(key);
            if (Double.isNaN(d) || d < r[0] || d > r[1]) {
                throw new IllegalArgumentException(key + " must be between " + fmt(r[0]) + " and " + fmt(r[1]));
            }
            if (t == int.class && d != Math.rint(d)) throw new IllegalArgumentException(key + " must be a whole number");
            v = t == int.class ? (Object) (int) d : (Object) (float) d;
        } else if (t == boolean.class) {
            if (!raw.equalsIgnoreCase("true") && !raw.equalsIgnoreCase("false")) throw new IllegalArgumentException(key + " must be true or false");
            v = Boolean.parseBoolean(raw);
        } else if (t.isEnum()) {
            try {
                v = Enum.valueOf((Class<Enum>) t, raw.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(key + " must be one of " + java.util.Arrays.toString(t.getEnumConstants()));
            }
        } else v = raw;
        f.set(instance, v);
        save();
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** Pulls hand-edited out-of-range numbers back into range (logged), so a bad file can't break the world. */
    private static void clampAll() {
        for (Field f : SeasonsConfig.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getName().equals("configVersion")) continue;
            try {
                double[] r = range(f.getName());
                if (f.getType() == int.class) {
                    int v = f.getInt(instance), c = (int) Math.max(r[0], Math.min(r[1], v));
                    if (c != v) { f.setInt(instance, c); SeasonsMod.LOGGER.warn("mcseasons.json: {} = {} is out of range, using {}", f.getName(), v, c); }
                } else if (f.getType() == float.class) {
                    float v = f.getFloat(instance);
                    float c = Float.isNaN(v) ? (float) r[0] : (float) Math.max(r[0], Math.min(r[1], v));
                    if (c != v) { f.setFloat(instance, c); SeasonsMod.LOGGER.warn("mcseasons.json: {} = {} is out of range, using {}", f.getName(), v, c); }
                } else if (f.getType().isEnum() && f.get(instance) == null) {
                    f.set(instance, f.get(new SeasonsConfig()));
                }
            } catch (IllegalAccessException ignored) {
            }
        }
    }
}
