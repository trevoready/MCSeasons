package com.mcseasons.mixin;

import com.mcseasons.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SaplingBlock.class)
public abstract class SaplingBlockMixin {
    /** Burned ground grows trees fastest. */
    @Inject(method = "randomTick", at = @At("TAIL"))
    private void mcseasons$ashBoost(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!level.getBlockState(pos.below()).is(ModBlocks.BURNED_SOIL)) return;
        if (level.getMaxLocalRawBrightness(pos.above()) < 9 || random.nextInt(2) != 0) return;
        BlockState now = level.getBlockState(pos);
        if (now.getBlock() instanceof SaplingBlock sapling) sapling.advanceTree(level, pos, now, random);
    }
}
