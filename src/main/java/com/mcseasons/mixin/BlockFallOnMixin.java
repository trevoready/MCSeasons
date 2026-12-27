package com.mcseasons.mixin;

import com.mcseasons.world.SnowColumn;
import com.mcseasons.world.SnowReactor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Block.class)
public abstract class BlockFallOnMixin {
    /** Landing hard on snow shakes the snowpack. */
    @Inject(method = "fallOn", at = @At("HEAD"))
    private void mcseasons$heavyLanding(Level level, BlockState state, BlockPos pos, Entity entity, double fallDistance, CallbackInfo ci) {
        if (fallDistance > 3f && SnowColumn.isSnow(state) && level instanceof ServerLevel server) {
            SnowReactor.disturb(server, pos, Math.min(0.8f, (float) fallDistance * 0.05f));
        }
    }
}
