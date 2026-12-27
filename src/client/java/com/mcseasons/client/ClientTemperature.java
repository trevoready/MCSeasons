package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.world.Temperature;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The corner of the screen: the season, the day, and the air temperature where you stand
 * with an arrow for which way it's going.
 */
public final class ClientTemperature {
    private ClientTemperature() {}

    private static boolean known;
    private static float celsius;
    /** One reading a second for the last half minute, for the trend arrow. */
    private static final float[] HISTORY = new float[30];
    private static int samples;

    public static void receive(float c) {
        celsius = c;
        known = true;
        HISTORY[samples % HISTORY.length] = c;
        samples++;
    }

    public static void reset() {
        known = false;
        samples = 0;
    }

    private static String arrow() {
        if (samples < 10) return "";
        int back = Math.min(samples - 1, HISTORY.length - 1);
        float then = HISTORY[(samples - 1 - back) % HISTORY.length];
        float change = celsius - then;
        return change > 0.6f ? " ↗" : change < -0.6f ? " ↘" : "";
    }

    static int color(float c) {
        if (c < 0) return 0x9FD4FF;
        if (c < 15) return 0xFFFFFF;
        if (c < 28) return 0xFFE27A;
        if (c < 60) return 0xFFA050;
        return 0xFF5A40;
    }

    public static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!known || mc.player == null || !SeasonsConfig.get().temperatureHud) return; // hidden HUD skips elements by itself
        if (mc.getDebugOverlay().showDebugScreen()) return;
        int day = (int) (SeasonClock.seasonProgress() * SeasonClock.daysPerSeason) + 1;
        String line1 = SeasonClock.season().displayName + " day " + day;
        String line2 = Math.round(Temperature.display(celsius)) + "°" + arrow();
        g.text(mc.font, line1, 6, 6, 0xFFFFFFFF, true);
        g.text(mc.font, line2, 6, 17, 0xFF000000 | color(celsius), true);
    }
}
