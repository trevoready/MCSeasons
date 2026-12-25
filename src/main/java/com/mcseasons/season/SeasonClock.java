package com.mcseasons.season;

/**
 * Shared season/weather snapshot readable from any thread (server, client, worldgen).
 * The server writes it every tick; the client writes it from sync packets.
 */
public final class SeasonClock {
    private SeasonClock() {}

    public static volatile long dayTime;
    public static volatile int dayOffset;
    public static volatile int daysPerSeason = 8;
    /** -1 = severe drought, +1 = flooding. */
    public static volatile float waterBalance;
    public static volatile float windX;
    public static volatile float windZ;
    /** 0 = calm, 1 = violent storm. */
    public static volatile float storm;
    /** Set by the server when crops should not grow. */
    public static volatile boolean dormancyActive;

    /** Biome temperature offset at the middle of each season. */
    private static final float[] SEASON_TEMP = {-0.10f, 0.10f, -0.20f, -0.85f};

    public static double yearProgress() {
        double days = dayTime / 24000.0 + dayOffset;
        double year = 4.0 * Math.max(1, daysPerSeason);
        double m = days % year;
        if (m < 0) m += year;
        return m / year;
    }

    public static Season season() {
        return Season.values()[Math.min(3, (int) (yearProgress() * 4))];
    }

    /** 0..1 progress through the current season. */
    public static double seasonProgress() {
        double p = yearProgress() * 4;
        return p - Math.floor(p);
    }

    /**
     * The season's offset for a biome of this base temperature. Temperate and cold biomes get the
     * full swing; warm ones (jungle, desert, savanna) much less, so the tropics stay snow-free and
     * a desert winter is only cooler.
     */
    public static float temperatureOffset(float baseTemp) {
        return temperatureOffset() * swing(baseTemp);
    }

    /** 1 up to plains warmth (0.8), down to 0.3 by jungle warmth (1.0) and beyond. */
    public static float swing(float baseTemp) {
        return (float) (1.0 - 0.7 * Math.max(0, Math.min(1, (baseTemp - 0.8) / 0.2)));
    }

    /** Smooth temperature offset for a temperate biome: holds steady mid-season, blends around season boundaries. */
    public static float temperatureOffset() {
        double x = yearProgress() * 4 - 0.5; // integers land on season midpoints
        int i = (int) Math.floor(x);
        double f = x - i;
        float a = SEASON_TEMP[Math.floorMod(i, 4)];
        float b = SEASON_TEMP[Math.floorMod(i + 1, 4)];
        double t = smoothstep(0.3, 0.7, f);
        return (float) (a + (b - a) * t);
    }

    // ---- Altitude timelines: autumn comes down the mountain, spring climbs up it ----
    /** Treeline-ish top and valley-floor bottom of the colour sweep (where trees actually grow). */
    public static final int LEAF_TOP_Y = 170;
    public static final int LEAF_BOTTOM_Y = 55;
    public static final int LEAF_BAND = 16;

    /**
     * Autumn: height above which leaves have turned. Starts at the treeline and rolls down to the
     * valley floors over the first 70% of autumn, so hilltops blaze while valleys are still green.
     * Spring: height below which trees have leafed out again, climbing from the valleys to the
     * treeline over the first 60% of spring. Elsewhere: off the scale.
     */
    public static double leafTurnLine() {
        double p = seasonProgress();
        int span = LEAF_TOP_Y - LEAF_BOTTOM_Y + LEAF_BAND;
        return switch (season()) {
            case AUTUMN -> LEAF_TOP_Y - smoothstep(0, 0.7, p) * span;
            case SPRING -> LEAF_BOTTOM_Y - LEAF_BAND + smoothstep(0, 0.6, p) * span;
            default -> 0;
        };
    }

    /** 0 = summer green, 1 = fully turned, for deciduous leaves at height y. */
    public static float leafTurn(int y) {
        return switch (season()) {
            case AUTUMN -> (float) Math.max(0, Math.min(1, (y - leafTurnLine()) / LEAF_BAND + 0.5));
            case WINTER -> 1f;
            // Green-up runs the other way: valleys first, the hills last.
            case SPRING -> (float) Math.max(0, Math.min(1, (y - leafTurnLine()) / LEAF_BAND + 0.5));
            case SUMMER -> 0f;
        };
    }

    /**
     * Spring snowline: snow below this height melts, above it the mountain is still in winter.
     * It climbs from the valleys at the start of spring to the high peaks by three quarters of
     * the way through. No limit in the other seasons (the biome temperature decides).
     */
    public static double meltLine() {
        if (season() != Season.SPRING) return Double.MAX_VALUE;
        return 56 + smoothstep(0, 0.75, seasonProgress()) * 214;
    }

    /** Year progress when the autumn snowline leaves the peaks (35% into autumn) and reaches the valleys (20% into winter). */
    private static final double SNOWLINE_START = 0.5 + 0.35 * 0.25, SNOWLINE_END = 0.75 + 0.2 * 0.25;

    /**
     * Autumn snowline: above this height it's cold enough to snow, whatever the biome. The first
     * snow dusts the peaks a third of the way into autumn, and the white creeps down the mountains
     * week by week until it reaches the valleys early in winter, when winter's own cold takes over.
     * No line (MAX_VALUE) outside that stretch.
     */
    public static double autumnSnowLine() {
        double yp = yearProgress();
        if (yp < SNOWLINE_START || yp >= SNOWLINE_END) return Double.MAX_VALUE;
        return 250 - smoothstep(SNOWLINE_START, SNOWLINE_END, yp) * 194;
    }

    /** Extra cold at height y from the autumn snowline: enough to turn rain to snow just above it. */
    public static float snowlineChill(int y) {
        double line = autumnSnowLine();
        if (line == Double.MAX_VALUE) return 0f;
        return (float) (-0.9 * Math.max(0, Math.min(1, (y - line + 6) / 12.0)));
    }

    /** How fast snow at height y melts relative to the valleys: slows in the band just under the snowline, 0 above it. */
    public static float meltFactor(int y) {
        double line = meltLine();
        if (line == Double.MAX_VALUE) return 1f;
        return (float) Math.max(0, Math.min(1, (line - y) / 24.0));
    }

    /**
     * How hard deciduous trees at height y are shedding, 0..1. Leaves fall once they've
     * turned, and the trees run out late in autumn. A few dead leaves hang on into winter.
     */
    public static float leafShed(int y) {
        return switch (season()) {
            case AUTUMN -> {
                float t = leafTurn(y);
                float taper = 1f - (float) smoothstep(0.8, 1.0, seasonProgress()) * 0.85f;
                yield t * t * taper;
            }
            case WINTER -> 0.04f * (1f - (float) seasonProgress());
            default -> 0f;
        };
    }

    /**
     * Share of a deciduous tree's leaf blocks at height y that are bare right now, 0..1. They go
     * once they've turned, from the hilltops down; a few dead leaves hang on into early winter;
     * buds open in spring as the green-up line climbs past.
     */
    public static float shedFraction(int y) {
        return switch (season()) {
            case AUTUMN -> 0.92f * leafTurn(y) * (float) smoothstep(0.15, 0.95, seasonProgress());
            case WINTER -> 0.92f + 0.08f * (float) smoothstep(0, 0.4, seasonProgress());
            case SPRING -> leafTurn(y) >= 0.999f ? 1f : (float) Math.min(1, leafTurn(y) * 1.2);
            case SUMMER -> 0f;
        };
    }

    /**
     * Day/night swing on top of the season's temperature, in biome-temperature units: warmest in
     * mid-afternoon, coldest before dawn. About +-0.1 (a few degrees either way).
     */
    public static float diurnal() {
        double t = Math.floorMod(dayTime, 24000L); // 6000 = noon, 18000 = midnight
        return (float) (0.1 * Math.cos((t - 8000) / 24000.0 * 2 * Math.PI));
    }

    public static float windStrength() {
        return (float) Math.sqrt(windX * windX + windZ * windZ);
    }

    public static double smoothstep(double e0, double e1, double x) {
        double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }
}
