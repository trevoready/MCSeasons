package com.mcseasons.mixin;

import com.mcseasons.world.Runoff;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {
    /**
     * Snowmelt streams and ponds are temporary. Vanilla would turn the water flowing between
     * them into permanent source blocks that never dry up; not next to our meltwater.
     */
    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;canConvertToSource(Lnet/minecraft/server/level/ServerLevel;)Z"))
    private boolean mcseasons$noMeltSprings(FlowingFluid fluid, ServerLevel level, ServerLevel levelArg, BlockPos pos, BlockState state) {
        if (Runoff.nearTracked(level, pos) || com.mcseasons.world.WaterSim.blocksInfiniteSource(level, pos)) return false;
        return ((FlowingFluidInvoker) fluid).mcseasons$canConvertToSource(level);
    }

    /**
     * Runoff shows passing water, and the water simulation shows shallow water (less than a
     * block), as flowing blocks they place and remove themselves. Vanilla would
     * dry them up at once (no source behind them) or spread them. The tick is put off rather
     * than dropped, so after a restart, when runoff no longer holds them, vanilla dries them up.
     */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void mcseasons$holdRunoff(ServerLevel level, BlockPos pos, BlockState blockState, FluidState state, CallbackInfo ci) {
        if (level instanceof ServerLevel && !state.isSource() && (Runoff.holds(pos) || com.mcseasons.world.WaterSim.holdsFilm(pos))) {
            level.scheduleTick(pos, state.getType(), 10);
            ci.cancel();
            return;
        }
        if (level instanceof ServerLevel sl && !state.isSource() && state.is(net.minecraft.tags.FluidTags.WATER)
                && com.mcseasons.world.WaterSim.vanillaCopy(sl, pos)) {
            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
            ci.cancel();
        }
    }

    /** Simulated water spreads by the water simulation only, never by vanilla too. */
    @Inject(method = "spread", at = @At("HEAD"), cancellable = true)
    private void mcseasons$simulatedDoesntSpread(ServerLevel level, BlockPos pos, BlockState blockState, FluidState state, CallbackInfo ci) {
        if (level instanceof ServerLevel sl && state.is(net.minecraft.tags.FluidTags.WATER) && com.mcseasons.world.WaterSim.moves(sl, pos)) ci.cancel();
    }
}
