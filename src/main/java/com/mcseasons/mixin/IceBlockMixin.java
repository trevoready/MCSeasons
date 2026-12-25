package com.mcseasons.mixin;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.world.Heat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IceBlock.class)
public abstract class IceBlockMixin {
    /**
     * Vanilla melts ice next to any bright light. Only real heat melts it here: glowstone and
     * other cold lights leave it alone. (Thaws in warm weather are WaterSystem's job.)
     */
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void mcseasons$onlyHeatMelts(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!SeasonsConfig.get().ice || level.dimension() != Level.OVERWORLD) return;
        if (Heat.atPoint(level, pos.above()) < 0.5f && Heat.atPoint(level, pos) < 0.5f) ci.cancel();
    }
}
