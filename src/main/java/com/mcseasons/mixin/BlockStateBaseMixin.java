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
    /**
     * Winter: nothing grows where it's freezing, unless it's in a greenhouse (lit, with a roof
     * over it: glass counts, open sky doesn't). Warm biomes with mild winters keep growing.
     */
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void mcseasons$winterDormancy(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!SeasonClock.dormancyActive) return;
        BlockBehaviour.BlockStateBase self = (BlockBehaviour.BlockStateBase) (Object) this;
        if (!self.is(SeasonTags.WINTER_DORMANT) || level.dimension() != Level.OVERWORLD) return;
        if (com.mcseasons.season.Climate.at(level.getBiome(pos).value(), pos) >= com.mcseasons.season.Climate.FREEZE + 0.05f) return;
        boolean lit = level.getBrightness(LightLayer.BLOCK, pos) >= SeasonsConfig.get().greenhouseLight;
        boolean roofed = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) > pos.getY() + 1;
        if (!(lit && roofed)) ci.cancel();
    }
}
