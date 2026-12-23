package com.mcseasons.season;

public enum Season {
    SPRING("Spring"),
    SUMMER("Summer"),
    AUTUMN("Autumn"),
    WINTER("Winter");

    public final String displayName;

    Season(String displayName) { this.displayName = displayName; }
}
