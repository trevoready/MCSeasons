package com.mcseasons.mixin;

import com.mcseasons.world.SnowReactor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(ServerExplosion.class)
public abstract class ExplosionMixin {
    @Shadow @Final private ServerLevel level;

    @Shadow public abstract Vec3 center();

    @Shadow public abstract float radius();

    /** The crater may have opened a lake or a dam: wake the water around the blocks that went. */
    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private void mcseasons$wakeWater(List<BlockPos> targetBlocks, CallbackInfo ci) {
        for (BlockPos p : targetBlocks) com.mcseasons.world.WaterSim.disturb(level, p);
    }

    /** The blast shakes snow loose well beyond the crater. */
    @Inject(method = "explode", at = @At("TAIL"))
    private void mcseasons$shockwave(CallbackInfoReturnable<Integer> cir) {
        Vec3 c = center();
        SnowReactor.shockwave(level, c.x, c.y, c.z, radius());
    }
}
