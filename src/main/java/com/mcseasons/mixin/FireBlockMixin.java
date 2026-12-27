package com.mcseasons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mcseasons.world.FireSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wind steers vanilla fire: blocks downwind catch and burn through far more readily, blocks
 * upwind hardly at all, and in a strong wind the flames tick faster. FireSystem adds embers
 * thrown ahead of the front and the grassland wildfire.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void mcseasons$windSpread(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        FireSystem.onFireTick(level, pos, random);
    }

    /** The six neighbours that can burn away: lower "chance" means more likely. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/FireBlock;checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;I)V"))
    private void mcseasons$windBurnOut(FireBlock self, Level level, BlockPos target, int chance, RandomSource random, int age,
                                       Operation<Void> original, @Local(argsOnly = true) BlockPos pos) {
        float f = FireSystem.windFactor(level, pos, target);
        original.call(self, level, target, Math.max(1, Math.round(chance / f)), random, age);
    }

    /** The air around the fire that can catch: scale how readily each spot ignites by where it lies from the wind. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/FireBlock;getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I"))
    private int mcseasons$windIgnite(FireBlock self, LevelReader reader, BlockPos target, Operation<Integer> original,
                                     @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        int odds = original.call(self, reader, target);
        if (odds <= 0) return odds;
        return Math.round(odds * FireSystem.windFactor(level, pos, target));
    }

    /** Wind feeds the flames: a fire in a gale ticks (spreads and burns out) faster. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/FireBlock;getFireTickDelay(Lnet/minecraft/util/RandomSource;)I"))
    private int mcseasons$windTickDelay(RandomSource random, Operation<Integer> original,
                                        @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        int delay = original.call(random);
        return Math.max(8, Math.round(delay / FireSystem.windSpeedup(level, pos)));
    }
}
