package com.mcseasons.mixin;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.world.PlayerClimate;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Player.class)
public abstract class PlayerMixin {
    /** Blizzards burn through your food twice as fast. */
    @ModifyVariable(method = "causeFoodExhaustion", at = @At("HEAD"), argsOnly = true)
    private float mcseasons$blizzardHunger(float exhaustion) {
        Player self = (Player) (Object) this;
        if (!self.level().isClientSide() && PlayerClimate.IN_BLIZZARD.contains(self.getUUID())) {
            return exhaustion * SeasonsConfig.get().blizzardHungerMultiplier;
        }
        return exhaustion;
    }
}
