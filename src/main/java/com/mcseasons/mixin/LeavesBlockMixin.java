package com.mcseasons.mixin;

import com.mcseasons.block.SeasonProps;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves get a "bare" state: deciduous trees drop their leaves for the winter and grow them back in spring. */
@Mixin(LeavesBlock.class)
public abstract class LeavesBlockMixin extends Block {
    private LeavesBlockMixin(Properties p) { super(p); }

    @Inject(method = "createBlockStateDefinition", at = @At("TAIL"))
    private void mcseasons$addBare(StateDefinition.Builder<Block, BlockState> builder, CallbackInfo ci) {
        builder.add(SeasonProps.BARE);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void mcseasons$notBare(java.util.Optional<?> ambientSounds, Properties p, CallbackInfo ci) {
        // any() would pick bare=true (a boolean's first value): leaves start out in leaf.
        registerDefaultState(defaultBlockState().setValue(SeasonProps.BARE, false));
    }
}
