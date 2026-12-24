package com.mcseasons.client;

import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

/** The air around the camera, as light particles feel it: gusts, the ground boundary layer and lee eddies. */
public final class ClientAir {
    private ClientAir() {}

    public static int groundY(ClientLevel level, double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
    }

    /**
     * 0..1: how sheltered a spot is from the wind. The lee behind an obstacle at least two
     * blocks tall reaches about three times its height and is calmest close behind it.
     */
    public static float shelter(ClientLevel level, double x, double z, int ground) {
        float s = ClientWind.strength();
        if (s < 0.05f) return 0f;
        double dx = ClientWind.x / s, dz = ClientWind.z / s;
        float best = 0f;
        for (int k = 1; k <= 8; k++) {
            int h = groundY(level, x - dx * k, z - dz * k);
            int tall = h - ground;
            if (tall < 2 || k > 3 * tall) continue;
            best = Math.max(best, 1f - (float) k / (3 * tall + 1));
        }
        return best;
    }

    /** Wind speed multiplier from gusts at a point (about 0.25 to 2.4). */
    public static float gust(ClientLevel level, double x, double z) {
        return WindField.gust(x, z, level.getGameTime(), ClientWind.x, ClientWind.z, SeasonClock.storm);
    }
}
