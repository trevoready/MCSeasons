package com.mcseasons.mixin;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
    /** Winter: nothing grows, unless it's lit like a greenhouse. */
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void mcseasons$winterDormancy(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!SeasonClock.dormancyActive) return;
        BlockBehaviour.BlockStateBase self = (BlockBehaviour.BlockStateBase) (Object) this;
        if (!self.is(SeasonTags.WINTER_DORMANT) || level.dimension() != Level.OVERWORLD) return;
        if (level.getBrightness(LightLayer.BLOCK, pos) < SeasonsConfig.get().greenhouseLight) ci.cancel();
    }
}
