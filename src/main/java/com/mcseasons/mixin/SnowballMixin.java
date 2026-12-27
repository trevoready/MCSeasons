package com.mcseasons.mixin;

import com.mcseasons.world.SnowReactor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableBallProjectile.class)
public abstract class SnowballMixin {
    /** A snowball hitting a loaded slope can be the last straw. */
    @Inject(method = "onHit", at = @At("HEAD"))
    private void mcseasons$impact(HitResult hit, CallbackInfo ci) {
        if (!((Object) this instanceof Snowball self)) return;
        if (hit instanceof BlockHitResult bhr && self.level() instanceof ServerLevel server) {
            SnowReactor.disturb(server, bhr.getBlockPos(), 0.25f);
        }
    }
}
