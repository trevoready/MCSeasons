package com.mcseasons.mixin;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(FlowingFluid.class)
public interface FlowingFluidInvoker {
    @Invoker("canConvertToSource")
    boolean mcseasons$canConvertToSource(net.minecraft.server.level.ServerLevel level);
}
