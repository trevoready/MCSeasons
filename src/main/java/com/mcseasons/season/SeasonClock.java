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

    /** Smooth temperature offset: holds steady mid-season, blends around season boundaries. */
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

    public static float windStrength() {
        return (float) Math.sqrt(windX * windX + windZ * windZ);
    }

    public static double smoothstep(double e0, double e1, double x) {
        double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }
}
