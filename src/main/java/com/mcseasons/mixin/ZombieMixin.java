package com.mcseasons.mixin;

import com.mcseasons.world.MobClimate;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Zombie.class)
public abstract class ZombieMixin {
    @Shadow protected abstract void convertToZombieType(EntityType<? extends Zombie> type);

    /** Seconds (in ticks) spent drying out in hot sun. */
    @Unique private int mcseasons$dry;
    @Unique private boolean mcseasons$hot;

    /** In desert heat a zombie dries out rather than burning. */
    @Inject(method = "isSunSensitive", at = @At("HEAD"), cancellable = true)
    private void mcseasons$drying(CallbackInfoReturnable<Boolean> cir) {
        if (mcseasons$hot) cir.setReturnValue(false);
    }

    /** Half a minute in hot sun and a zombie has dried into a husk, which the sun can't burn. */
    @Inject(method = "aiStep", at = @At("HEAD"))
    private void mcseasons$dryOut(CallbackInfo ci) {
        Zombie self = (Zombie) (Object) this;
        if (self.getType() != EntityType.ZOMBIE || self.level().isClientSide || self.tickCount % 20 != 0 || !self.isAlive()) return;
        mcseasons$hot = MobClimate.hot(self);
        if (mcseasons$hot && MobClimate.inSun(self)) {
            mcseasons$dry += 20;
            if (mcseasons$dry >= 600) {
                self.playSound(SoundEvents.HUSK_CONVERTED_TO_ZOMBIE, 1f, 0.8f);
                convertToZombieType(EntityType.HUSK);
            }
        } else {
            mcseasons$dry = Math.max(0, mcseasons$dry - 20);
        }
    }
}
