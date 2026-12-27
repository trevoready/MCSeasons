package com.mcseasons.weather;

import net.minecraft.util.Mth;

/**
 * Gusty wind, identical on server and client (it only depends on position, time and the
 * base wind). Gust fronts are bands of stronger air that roll across the landscape
 * downwind, so trees shed in waves and leaf piles lift in bursts, not all at once.
 */
public final class WindField {
    private WindField() {}

    /**
     * Gust multiplier on the base wind at a point: around 1, peaks about 2 in a gust, dips
     * to about 0.4 in a lull. Storms are gustier.
     */
    public static float gust(double x, double z, double time, float windX, float windZ, float storm) {
        float s = (float) Math.sqrt(windX * windX + windZ * windZ);
        if (s < 0.01f) return 1f;
        double dx = windX / s, dz = windZ / s;
        double along = x * dx + z * dz;
        double across = -x * dz + z * dx;
        double speed = 0.15 + s * 0.5; // how fast the fronts travel, blocks per tick
        double g = 0.55 * Math.sin((along - time * speed) / 14.0)
                + 0.30 * Math.sin((along - time * speed * 1.3) / 5.5 + across / 11.0)
                + 0.15 * Math.sin(across / 4.0 + time * 0.05);
        // Real gusts are short peaks between longer lulls.
        g = g > 0 ? g * g * 1.6 : g * 0.6;
        float amp = 0.35f + 0.5f * storm;
        return Math.clamp((float) (1 + amp * g), 0.25f, 2.4f);
    }

    /** Wind is weaker near the ground (log profile): about 0.35× at ground level, full strength around 10 blocks up. */
    public static float heightFactor(double heightAboveGround) {
        return Math.clamp(0.35f + 0.3f * (float) Math.log1p(Math.max(0, heightAboveGround)), 0.3f, 1.25f);
    }

    /**
     * How much more a gust moves than a breeze. Wind force goes with the square of speed and
     * blown snow and leaves with about its cube, so a gale does many times a breeze's work:
     * 1 at or below {@code calm}, rising steeply above it. Scaled by the stormWind setting.
     */
    public static float stormFactor(float push, float calm) {
        float scale = com.mcseasons.config.SeasonsConfig.get().stormWind;
        if (push <= calm || scale <= 0f) return 1f;
        float x = push / calm;
        return Math.min(12f, 1f + (x * x * x - 1f) * 0.35f * scale);
    }
}
