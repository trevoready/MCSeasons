package com.mcseasons.mixin;

import com.mcseasons.world.Thermal;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LavaFluid.class)
public abstract class LavaFluidMixin {
    /** Sand touching lava fuses into glass, so a lava pool in the desert sits in a glass bowl. */
    @Inject(method = "randomTick", at = @At("HEAD"))
    private void mcseasons$glass(net.minecraft.server.level.ServerLevel level, BlockPos pos, FluidState state, RandomSource random, CallbackInfo ci) {
        if (level instanceof ServerLevel server) Thermal.lavaTick(server, pos, random);
    }
}
