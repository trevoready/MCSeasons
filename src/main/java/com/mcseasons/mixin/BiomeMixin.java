package com.mcseasons.mixin;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Biome.class)
public abstract class BiomeMixin {
    /**
     * Seasons shift every biome's temperature (warm biomes less, see SeasonClock.swing): winter
     * brings snow to plains and forests, never to jungles or deserts. In late
     * autumn the mountains get cold first: above the descending snowline it snows (and stays).
     */
    @Inject(method = "getTemperature(Lnet/minecraft/core/BlockPos;I)F", at = @At("RETURN"), cancellable = true)
    private void mcseasons$seasonalTemperature(BlockPos pos, int seaLevel, CallbackInfoReturnable<Float> cir) {
        float base = ((Biome) (Object) this).getBaseTemperature();
        cir.setReturnValue(cir.getReturnValueF() + SeasonClock.temperatureOffset(base) + SeasonClock.snowlineChill(pos.getY()));
    }

    /** Vanilla freezes water anywhere; our IceSystem freezes from the shore in as thin ice. */
    @Inject(method = "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"), cancellable = true)
    private void mcseasons$ownIce(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (SeasonsConfig.get().ice) cir.setReturnValue(false);
    }
}
