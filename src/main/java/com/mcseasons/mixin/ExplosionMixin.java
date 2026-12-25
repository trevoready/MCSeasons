package com.mcseasons.mixin;

import com.mcseasons.world.SnowReactor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
public abstract class ExplosionMixin {
    @Shadow @Final private Level level;

    @Shadow public abstract Vec3 center();

    @Shadow public abstract float radius();

    @Shadow public abstract java.util.List<net.minecraft.core.BlockPos> getToBlow();

    /** The blast shakes snow loose well beyond the crater. */
    @Inject(method = "finalizeExplosion", at = @At("TAIL"))
    private void mcseasons$shockwave(boolean spawnParticles, CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            Vec3 c = center();
            SnowReactor.shockwave(server, c.x, c.y, c.z, radius());
            // The crater may have opened a lake or a dam: wake the water around it.
            for (net.minecraft.core.BlockPos p : getToBlow()) com.mcseasons.world.WaterSim.disturb(server, p);
        }
    }
}
