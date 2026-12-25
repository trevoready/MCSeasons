package com.mcseasons.world;

import com.mcseasons.block.LeafColor;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** How each kind of tree behaves through the year. */
public enum LeafSpecies {
    OAK(true, LeafColor.ORANGE),
    BIRCH(true, LeafColor.YELLOW),
    ACACIA(true, LeafColor.YELLOW),
    DARK_OAK(true, LeafColor.RED),
    CHERRY(true, LeafColor.RED),
    /** Jungle and mangrove: broadleaf evergreens that shed a trickle all year. */
    TROPICAL(false, LeafColor.GREEN),
    /** Spruce and azalea keep their leaves. */
    EVERGREEN(false, LeafColor.BROWN),
    /** Not a leaf block (vines etc.); only used for tints. */
    VINE(true, LeafColor.RED);

    public final boolean deciduous;
    public final LeafColor autumnColor;

    LeafSpecies(boolean deciduous, LeafColor autumnColor) {
        this.deciduous = deciduous;
        this.autumnColor = autumnColor;
    }

    public static LeafSpecies of(BlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.OAK_LEAVES) return OAK;
        if (b == Blocks.BIRCH_LEAVES) return BIRCH;
        if (b == Blocks.ACACIA_LEAVES) return ACACIA;
        if (b == Blocks.DARK_OAK_LEAVES) return DARK_OAK;
        if (b == Blocks.CHERRY_LEAVES) return CHERRY;
        if (b == Blocks.JUNGLE_LEAVES || b == Blocks.MANGROVE_LEAVES) return TROPICAL;
        if (b == Blocks.SPRUCE_LEAVES || b == Blocks.AZALEA_LEAVES || b == Blocks.FLOWERING_AZALEA_LEAVES) return EVERGREEN;
        if (b == Blocks.VINE) return VINE;
        return OAK; // modded leaves behave like oak
    }

    public static boolean isLeaves(BlockState s) { return s.is(BlockTags.LEAVES); }

    /** Drops its leaves for the winter (shows bare twigs), rather than shedding a trickle. */
    public boolean goesBare() { return deciduous && this != VINE; }

    /** Chance per sample that a leaf block of this kind at height y lets go of a leaf right now. */
    public float shedRate(int y) {
        float rate = 0f;
        Season season = SeasonClock.season();
        if (deciduous) rate = SeasonClock.leafShed(y) * 0.35f; // falling-leaf particles; the litter comes from going bare
        if (this == CHERRY && season == Season.SPRING) {
            rate += 0.2f * Mth.sin((float) (Math.PI * Math.min(1.0, SeasonClock.seasonProgress() * 2))); // petal fall, early spring
        }
        if (this == TROPICAL) rate = 0.008f;
        if (this == EVERGREEN) rate = 0f;
        if (SeasonClock.storm > 0.55f && this != EVERGREEN) rate += 0.012f * SeasonClock.storm;
        return rate;
    }

    /** Colour of a leaf shed at height y right now. */
    public LeafColor colorNow(int y) {
        Season season = SeasonClock.season();
        if (this == CHERRY && season == Season.SPRING) return LeafColor.PINK;
        if (this == TROPICAL) return LeafColor.GREEN;
        if (this == EVERGREEN) return LeafColor.BROWN;
        if (season == Season.WINTER) return LeafColor.BROWN;
        return SeasonClock.leafTurn(y) > 0.5f ? autumnColor : LeafColor.GREEN;
    }
}
