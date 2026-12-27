package com.mcseasons.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Biome.class)
public interface BiomeInvoker {
    /** Height-adjusted temperature, with the season applied (see BiomeMixin). */
    @Invoker("getTemperature")
    float mcseasons$getTemperature(BlockPos pos, int seaLevel);
}
