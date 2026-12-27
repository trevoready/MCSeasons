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
        // Storms get extra room: a gale moves several times what a breeze does.
        SeasonsConfig cfg = SeasonsConfig.get();
        float boost = 1f + 3f * com.mcseasons.season.SeasonClock.storm * cfg.stormWind;
        return carriesThisTick++ < cfg.maxWindCarriesPerTick * boost;
    }
}
