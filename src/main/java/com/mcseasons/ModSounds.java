package com.mcseasons;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Vanilla block sounds by id (block sounds are data-driven sound sets now, without SoundEvents constants). */
public final class ModSounds {
    private ModSounds() {}

    public static final SoundEvent GLASS_BREAK = vanilla("block.glass.break");
    public static final SoundEvent SNOW_BREAK = vanilla("block.snow.break");
    public static final SoundEvent SNOW_FALL = vanilla("block.snow.fall");
    public static final SoundEvent WOOD_BREAK = vanilla("block.wood.break");
    public static final SoundEvent POWDER_SNOW_BREAK = vanilla("block.powder_snow.break");
    public static final SoundEvent ROOTED_DIRT_BREAK = vanilla("block.rooted_dirt.break");
    public static final SoundEvent AZALEA_LEAVES_FALL = vanilla("block.azalea_leaves.fall");
    public static final SoundEvent AZALEA_LEAVES_STEP = vanilla("block.azalea_leaves.step");
    public static final SoundEvent HONEY_BLOCK_PLACE = vanilla("block.honey_block.place");

    private static SoundEvent vanilla(String id) {
        return SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(id));
    }
}
