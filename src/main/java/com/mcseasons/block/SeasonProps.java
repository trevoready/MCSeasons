package com.mcseasons.block;

import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Block state properties the mod adds to vanilla blocks. */
public final class SeasonProps {
    private SeasonProps() {}

    /** On leaves: the tree has dropped this block's leaves for the winter (it shows bare twigs). */
    public static final BooleanProperty BARE = BooleanProperty.create("bare");

    public static boolean isBare(net.minecraft.world.level.block.state.BlockState s) {
        return s.hasProperty(BARE) && s.getValue(BARE);
    }
}
