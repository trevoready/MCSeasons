package com.mcseasons.season;

import com.mcseasons.mixin.BiomeInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

/** Air temperature in vanilla biome units (snow below 0.15), with height, season and time of day. */
public final class Climate {
    private Climate() {}

    /** Freezing point, in biome-temperature units. */
    public static final float FREEZE = 0.15f;

    /** Overworld sea level; vanilla's height lapse rate starts above it. Set when the server starts. */
    public static volatile int seaLevel = 63;

    /** Season-adjusted temperature at a spot (vanilla's height lapse rate included). */
    public static float at(Biome biome, BlockPos pos) {
        return ((BiomeInvoker) (Object) biome).mcseasons$getTemperature(pos, seaLevel);
    }

    /** As {@link #at}, plus the day/night swing. */
    public static float now(Biome biome, BlockPos pos) {
        return at(biome, pos) + SeasonClock.diurnal();
    }
}
