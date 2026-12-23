package com.mcseasons.client;

import com.mcseasons.season.SeasonClock;

/** Smoothed wind on the client, so rain slant and leaves don't jump when a sync packet arrives. */
public final class ClientWind {
    private ClientWind() {}

    public static float x, z;

    public static void tick() {
        x += (SeasonClock.windX - x) * 0.02f;
        z += (SeasonClock.windZ - z) * 0.02f;
    }

    public static float strength() { return (float) Math.sqrt(x * x + z * z); }
}
