package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;

/**
 * Caps how many parcels of snow and leaves the wind moves per tick (setting
 * {@code maxWindCarriesPerTick}). The physics are in {@link SnowDrift} and {@link LeafSystem}.
 */
public final class WindTransport {
    private WindTransport() {}

    private static int carriesThisTick;

    public static void resetBudget() {
        carriesThisTick = 0;
        Terrain.clearCache();
    }

    public static boolean budget() {
        return carriesThisTick++ < SeasonsConfig.get().maxWindCarriesPerTick;
    }
}
