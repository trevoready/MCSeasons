package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/**
 * Seasonal tints. In autumn the colour line starts at the mountain tops (colder) and rolls
 * downhill as the season goes on. In summer droughts grass turns straw-yellow.
 */
public final class ClientColors {
    private ClientColors() {}

    public static final int[] AUTUMN = {0xD9661E, 0xE8A623, 0xB8341B, 0xC98A2B, 0x9C5B2A};
    private static final int WINTER_BROWN = 0x8A6A45;
    private static final int STRAW = 0xC9B35B;

    private static final int TOP_Y = 230;
    private static final int BOTTOM_Y = 40;
    private static final int BAND = 20;

    public static boolean enabled() { return SeasonsConfig.get().seasonalColors; }

    /** Height above which leaves have turned. Falls from TOP_Y to BOTTOM_Y over the first ~60% of autumn. */
    private static double turnLine() {
        double p = SeasonClock.seasonProgress();
        return TOP_Y - Math.min(1.0, p / 0.6) * (TOP_Y - BOTTOM_Y + BAND);
    }

    /** 0 = summer green, 1 = fully turned. */
    private static float leafTurn(int y) {
        double p = SeasonClock.seasonProgress();
        return switch (SeasonClock.season()) {
            case AUTUMN -> (float) Mth.clamp((y - turnLine()) / BAND + 0.5, 0, 1);
            case WINTER -> 1f;
            case SPRING -> (float) Mth.clamp(1.0 - p / 0.25, 0, 1);
            case SUMMER -> 0f;
        };
    }

    public static int foliage(int base, BlockPos pos) {
        if (!enabled()) return base;
        float t = leafTurn(pos.getY());
        if (t <= 0) return base;
        int autumn = AUTUMN[Math.floorMod(hash(pos.getX() >> 2, pos.getZ() >> 2), AUTUMN.length)];
        if (SeasonClock.season() == Season.WINTER || SeasonClock.season() == Season.SPRING) {
            autumn = lerp(autumn, WINTER_BROWN, 0.6f);
        }
        return lerp(base, autumn, t);
    }

    private static float grassDryness() {
        float drought = Mth.clamp((-SeasonClock.waterBalance - 0.1f) / 0.6f, 0f, 1f);
        return switch (SeasonClock.season()) {
            case SUMMER -> drought;
            case AUTUMN -> Math.max(drought * 0.5f, 0.25f * (float) SeasonClock.seasonProgress());
            case WINTER -> 0.3f;
            case SPRING -> 0.3f * (float) Mth.clamp(1.0 - SeasonClock.seasonProgress() / 0.25, 0, 1);
        };
    }

    public static int grass(int base, BlockPos pos) {
        if (!enabled()) return base;
        float d = grassDryness();
        return d <= 0 ? base : lerp(base, STRAW, d);
    }

    public static int pileColor(BlockPos pos) {
        return AUTUMN[Math.floorMod(hash(pos.getX(), pos.getZ()), AUTUMN.length)];
    }

    /** Changes whenever the visible colours would change enough to need a chunk rebuild. */
    public static int colorKey() {
        Season s = SeasonClock.season();
        int k = s.ordinal() * 100000;
        if (s == Season.AUTUMN) k += (int) (turnLine() / 8);
        if (s == Season.SPRING) k += (int) (Mth.clamp(SeasonClock.seasonProgress() / 0.25, 0, 1) * 8);
        k += (int) (grassDryness() * 8) * 1000;
        return k;
    }

    private static int hash(int x, int z) {
        int h = x * 73856093 ^ z * 19349663;
        return (h ^ (h >>> 13)) * 0x5bd1e995 >>> 8;
    }

    static int lerp(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        int r = (int) (ar + (br - ar) * t), g = (int) (ag + (bg - ag) * t), bl = (int) (ab + (bb - ab) * t);
        return r << 16 | g << 8 | bl;
    }
}
