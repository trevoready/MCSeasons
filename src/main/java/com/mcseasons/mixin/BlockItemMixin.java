package com.mcseasons.mixin;

import com.mcseasons.SeasonTags;
import com.mcseasons.season.SeasonState;
import com.mcseasons.world.WaterSim;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notes blocks players place: their wood can rot (the world's own can't), and water next to them wakes up. */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
    @Inject(method = "placeBlock", at = @At("RETURN"))
    private void mcseasons$placed(BlockPlaceContext ctx, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !(ctx.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        if (state.is(SeasonTags.ROTS)) SeasonState.get(level.getServer()).markPlacedWood(ctx.getClickedPos());
        WaterSim.disturb(level, ctx.getClickedPos());
    }
}
