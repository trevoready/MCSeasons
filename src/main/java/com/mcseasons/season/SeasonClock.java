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

    public static float windStrength() {
        return (float) Math.sqrt(windX * windX + windZ * windZ);
    }

    public static double smoothstep(double e0, double e1, double x) {
        double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }
}
