package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stone that touches lava glows a little red, so you can tell where not to dig. The tint is
 * worked out from the blocks around it while the chunk is drawn (the stone models are made
 * tintable in assets/minecraft/models/block).
 */
public final class ClientHeatTint {
    private ClientHeatTint() {}

    private static final int HOT = 0xFF9A78;

    public static int stone(BlockAndTintGetter level, BlockPos pos) {
        if (level == null || pos == null || !SeasonsConfig.get().heatTint) return 0xFFFFFF;
        float h = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            h += hot(level.getBlockState(m.setWithOffset(pos, d)));
            // The edges around it count less (they're further off).
            for (Direction e : Direction.values()) {
                if (e.getAxis() == d.getAxis() || e.ordinal() < d.ordinal()) continue;
                h += 0.4f * hot(level.getBlockState(m.setWithOffset(pos, d).move(e)));
            }
        }
        if (h <= 0) return 0xFFFFFF;
        return ClientColors.lerp(0xFFFFFF, HOT, Math.min(1f, h / 2.5f));
    }

    private static float hot(BlockState s) {
        if (s.getFluidState().is(FluidTags.LAVA)) return 1f;
        if (s.is(Blocks.MAGMA_BLOCK)) return 0.6f;
        if (s.is(BlockTags.FIRE)) return 0.5f;
        return 0f;
    }
}
