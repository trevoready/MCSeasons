package com.mcseasons;

import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

public final class ModParticles {
    private ModParticles() {}

    /** A single leaf riding the wind. Its colour comes from the foliage tint where it spawns. */
    public static final SimpleParticleType FALLING_LEAF = Registry.register(BuiltInRegistries.PARTICLE_TYPE,
            ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "falling_leaf"), FabricParticleTypes.simple());

    /** Wind-driven snow: blizzard streaks and drift skimming off the ground. */
    public static final SimpleParticleType BLOWING_SNOW = Registry.register(BuiltInRegistries.PARTICLE_TYPE,
            ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "blowing_snow"), FabricParticleTypes.simple());

    public static void init() {}
}
