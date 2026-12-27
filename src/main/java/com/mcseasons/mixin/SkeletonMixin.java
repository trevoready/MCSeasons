package com.mcseasons.mixin;

import com.mcseasons.world.MobClimate;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Skeleton.class)
public abstract class SkeletonMixin {
    @Unique private boolean mcseasons$freezing;

    /**
     * A skeleton left out in a blizzard freezes into a stray, as it would standing in powder snow:
     * the stray conversion runs first in tick() and reads isInPowderSnow from the last tick.
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void mcseasons$blizzard(CallbackInfo ci) {
        Skeleton self = (Skeleton) (Object) this;
        if (self.level().isClientSide()) return;
        if (self.tickCount % 20 == 0) mcseasons$freezing = MobClimate.freezing(self);
        if (mcseasons$freezing) self.isInPowderSnow = true;
    }
}
