package com.mcseasons.block;

import net.minecraft.util.StringRepresentable;

/** Colour of the leaves in a pile: which tree they came from, and how old they are. */
public enum LeafColor implements StringRepresentable {
    GREEN("green", 0x6A8A2E),   // torn off by a summer storm
    YELLOW("yellow", 0xE3B825), // birch, acacia
    ORANGE("orange", 0xD9661E), // oak
    RED("red", 0xB0301A),       // dark oak
    BROWN("brown", 0x8A6038),   // old, rotting leaves
    PINK("pink", 0xF2A7C3);     // cherry petals

    private final String name;
    public final int rgb;

    LeafColor(String name, int rgb) {
        this.name = name;
        this.rgb = rgb;
    }

    @Override
    public String getSerializedName() { return name; }
}
