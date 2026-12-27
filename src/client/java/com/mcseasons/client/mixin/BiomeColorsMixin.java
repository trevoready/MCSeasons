package com.mcseasons.client.mixin;

import com.mcseasons.client.ClientColors;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeColors.class)
public abstract class BiomeColorsMixin {
    @Inject(method = "getAverageFoliageColor", at = @At("RETURN"), cancellable = true)
    private static void mcseasons$foliage(BlockAndTintGetter level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(ClientColors.foliage(cir.getReturnValueI(), pos));
    }

    @Inject(method = "getAverageGrassColor", at = @At("RETURN"), cancellable = true)
    private static void mcseasons$grass(BlockAndTintGetter level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(ClientColors.grass(cir.getReturnValueI(), pos));
    }
}
