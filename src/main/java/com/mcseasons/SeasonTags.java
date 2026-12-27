package com.mcseasons;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class SeasonTags {
    private SeasonTags() {}

    /** Breaks under a full roof load (glass, placed leaves). */
    public static final TagKey<Block> SNOW_FRAGILE = tag("snow_fragile");
    /** Fails on wide spans in FULL_COLLAPSE mode (planks, wooden slabs...). */
    public static final TagKey<Block> SNOW_WEAK = tag("snow_weak");
    /** Natural slopes where shed snow can turn into an avalanche. */
    public static final TagKey<Block> AVALANCHE_TERRAIN = tag("avalanche_terrain");
    /** Plants that snow covers instead of skipping. */
    public static final TagKey<Block> SNOW_BURIES = tag("snow_buries");
    /** Plants snow settles over and that come back when it melts (flowers, saplings). */
    public static final TagKey<Block> SNOW_COVERS = tag("snow_covers");
    /** Blocks that stop growing in winter. */
    public static final TagKey<Block> WINTER_DORMANT = tag("winter_dormant");
    /** Ground that wildfire can run across and scorch. */
    public static final TagKey<Block> SCORCHABLE = tag("scorchable");
    /** Wood that rots when it stands in water. */
    public static final TagKey<Block> ROTS = tag("rots");
    /** Pressure-treated wood: in the wooden tags, but never rots. */
    public static final TagKey<Block> TREATED = tag("treated");

    /** Hot blocks that melt snow around them and keep it from settling (torches, fire, lava, furnaces...). */
    public static final TagKey<Block> HEAT_SOURCES = tag("heat_sources");

    /** Blocks that carry heat a long way (copper): a row of it from a lava pit keeps a path clear of snow. */
    public static final TagKey<Block> CONDUCTS_HEAT = tag("conducts_heat");

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, name));
    }
}
