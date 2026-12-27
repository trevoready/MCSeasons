package com.mcseasons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mcseasons.world.MobClimate;
import net.minecraft.world.entity.monster.Skeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Skeleton.class)
public abstract class SkeletonMixin {
    @Unique private boolean mcseasons$freezing;

    /** A skeleton left out in a blizzard freezes into a stray, as it would standing in powder snow. */
    @ModifyExpressionValue(method = "tick", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/monster/Skeleton;isInPowderSnow:Z"))
    private boolean mcseasons$blizzard(boolean inPowderSnow) {
        Skeleton self = (Skeleton) (Object) this;
        if (self.tickCount % 20 == 0) mcseasons$freezing = MobClimate.freezing(self);
        return inPowderSnow || mcseasons$freezing;
    }
}
