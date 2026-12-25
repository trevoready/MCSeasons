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
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {
    /**
     * Snowmelt streams and ponds are temporary. Vanilla would turn the water flowing between
     * them into permanent source blocks that never dry up; not next to our meltwater.
     */
    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;canConvertToSource(Lnet/minecraft/world/level/Level;)Z"))
    private boolean mcseasons$noMeltSprings(FlowingFluid fluid, Level level, Level levelArg, BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel sl && (Runoff.nearTracked(sl, pos) || com.mcseasons.world.WaterSim.blocksInfiniteSource(sl, pos))) return false;
        return ((FlowingFluidInvoker) fluid).mcseasons$canConvertToSource(level);
    }
}
