package com.mcseasons.mixin;

import com.mcseasons.world.SnowReactor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Shadow @Final Level level;

    /** Every block change: lets the snowpack notice when snow or its support disappears. */
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void mcseasons$snowReact(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> cir) {
        BlockState old = cir.getReturnValue();
        if (old != null && level instanceof ServerLevel server) {
            SnowReactor.onBlockChanged(server, pos, old, state);
            com.mcseasons.world.Thermal.onBlockChanged(server, pos, old, state);
        }
    }
}
