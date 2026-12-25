package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.block.LeafColor;
import com.mcseasons.world.LeafSpecies;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/**
 * Seasonal tints. In autumn the colour line starts at the mountain tops (colder) and rolls
 * downhill as the season goes on. In summer droughts grass turns straw-yellow.
 */
public final class ClientColors {
    private ClientColors() {}

    /** Mixed-woods palette for leaves we don't know (modded trees). */
    public static final int[] AUTUMN = {0xD9661E, 0xE8A623, 0xB8341B, 0xC98A2B, 0x9C5B2A};
    private static final int[] OAK = {0xC9621C, 0xB8501A, 0xD98A2B, 0xA8642E, 0xC2401C};
    private static final int[] BIRCH = {0xE8C22A, 0xF0D040, 0xD9A920, 0xE3B835};
    private static final int[] ACACIA = {0xD9A425, 0xE0B83A, 0xC98A28};
    private static final int[] DARK_OAK = {0x9E2A18, 0x7A2416, 0xA8401E, 0x6E3A1E};
    private static final int[] VINE = {0xB0201C, 0xC2301E, 0x8C1C24};
    private static final int WINTER_BROWN = 0x8A6A45;
    private static final int STRAW = 0xC9B35B;

    public static boolean enabled() { return SeasonsConfig.get().seasonalColors; }

    /** Generic foliage tint (from the BiomeColors mixin): modded leaves, anything we don't recognise. */
    public static int foliage(int base, BlockPos pos) {
        return tint(base, pos, AUTUMN);
    }

    /** Tint for a known tree species, so birches go gold, dark oaks go red and spruces stay green. */
    public static int foliage(int base, BlockPos pos, LeafSpecies species) {
        if (pos == null) return base;
        return switch (species) {
            case OAK -> tint(base, pos, OAK);
            case BIRCH -> tint(base, pos, BIRCH);
            case ACACIA -> tint(base, pos, ACACIA);
            case DARK_OAK -> tint(base, pos, DARK_OAK);
            case VINE -> tint(base, pos, VINE);
            case EVERGREEN -> enabled() && SeasonClock.season() == Season.WINTER ? lerp(base, 0x2E4A36, 0.25f) : base;
            default -> base;
        };
    }

    private static int tint(int base, BlockPos pos, int[] palette) {
        if (!enabled()) return base;
        // Each tree turns on its own schedule: shift its height by a few blocks.
        int h = hash(pos.getX() >> 2, pos.getZ() >> 2);
        float t = SeasonClock.leafTurn(pos.getY() + (h >>> 4) % 13 - 6);
        if (t <= 0) return base;
        int autumn = palette[Math.floorMod(h, palette.length)];
        // Leaves go through yellow-green before they reach full colour.
        int mid = lerp(base, 0xB8B030, 0.6f);
        int c = t < 0.5f ? lerp(base, mid, t * 2) : lerp(mid, autumn, (t - 0.5f) * 2);
        if (SeasonClock.season() == Season.WINTER || SeasonClock.season() == Season.SPRING) {
            c = lerp(c, WINTER_BROWN, 0.6f * t);
        }
        return c;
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

    /** Leaf pile tint: the colour of its top layer, varied a little block to block. */
    public static int pileColor(LeafColor color, BlockPos pos) {
        if (pos == null) return color.rgb;
        int h = hash(pos.getX(), pos.getZ());
        float shade = 0.88f + (h & 15) / 15f * 0.2f;
        int c = color.rgb;
        int r = Math.min(255, (int) ((c >> 16 & 255) * shade)), g = Math.min(255, (int) ((c >> 8 & 255) * shade)), b = Math.min(255, (int) ((c & 255) * shade));
        return r << 16 | g << 8 | b;
    }

    /** Changes whenever the visible colours would change enough to need a chunk rebuild. */
    public static int colorKey() {
        Season s = SeasonClock.season();
        int k = s.ordinal() * 100000;
        if (s == Season.AUTUMN) k += (int) (SeasonClock.leafTurnLine() / 8);
        if (s == Season.SPRING) k += (int) (Mth.clamp(SeasonClock.seasonProgress() / 0.25, 0, 1) * 8);
        k += dryStep() * 1000;
        return k;
    }

    private static int lastDryStep = -1;

    /**
     * Grass dryness in eighths, with hysteresis: the water balance drifts up and down, and
     * without this the step would flip back and forth across a boundary and rebuild chunks
     * over and over.
     */
    private static int dryStep() {
        float raw = grassDryness() * 8;
        if (lastDryStep < 0 || raw < lastDryStep - 0.3f || raw > lastDryStep + 1.3f) lastDryStep = (int) raw;
        return lastDryStep;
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
