package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Temperatures in degrees Celsius. The outdoor air comes from the season-shifted biome
 * temperature (vanilla units, freezing at 0.15) with height and the time of day; buildings,
 * fires, lava and whatever conducts their heat add to it (see {@link Thermal}).
 */
public final class Temperature {
    private Temperature() {}

    /** The Nether is 100 degrees: water boils there, which is why it never worked. */
    public static final float NETHER = 100f;
    public static final float END = -10f;

    /**
     * Vanilla biome units to Celsius. Freezing (0.15) is 0 C; plains in summer about 23 C, a
     * desert about 37 C, a plains winter about -9 C, snowy plains in winter about -22 C. Both
     * ends level off, so even badlands in summer and the frozen peaks stay believable.
     */
    public static float fromBiome(float t) {
        float d = t - Climate.FREEZE;
        return d >= 0 ? 60f * d / (d + 1.2f) : -35f * -d / (-d + 0.6f);
    }

    /** Outdoor air here, in the shade, with no buildings or fires around. */
    public static float ambient(Level level, BlockPos pos) {
        if (level.environmentAttributes().getDimensionValue(net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES)) return NETHER;
        if (level.dimension() == Level.END) return END;
        return fromBiome(Climate.now(level.getBiome(pos).value(), pos));
    }

    /** Air or block temperature at a spot: the outdoor air plus whatever heat reaches it. */
    public static float at(ServerLevel level, BlockPos pos) {
        return ambient(level, pos) + Thermal.excess(level, pos);
    }

    /** What a player standing here feels: the warmer of feet and head. */
    public static float felt(ServerLevel level, BlockPos feet) {
        float amb = ambient(level, feet.above());
        return amb + Math.max(Thermal.excess(level, feet), Thermal.excess(level, feet.above()));
    }

    public static boolean fahrenheit() {
        return SeasonsConfig.get().temperatureUnit == SeasonsConfig.TemperatureUnit.FAHRENHEIT;
    }

    /** Celsius in the unit the settings ask for. */
    public static float display(float celsius) {
        return fahrenheit() ? celsius * 9f / 5f + 32f : celsius;
    }

    public static String format(float celsius) {
        return Math.round(display(celsius)) + (fahrenheit() ? "°F" : "°C");
    }
}
