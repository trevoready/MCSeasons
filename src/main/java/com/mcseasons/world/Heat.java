package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Heat from fires, torches, lava and other hot blocks (the {@code heat_sources} tag). It fades
 * out over {@link #RANGE} blocks and reaches the nearest part of a snow pile, so a torch melts
 * a bowl into the snow around it, eating into the sides of deep piles, instead of only clearing
 * the patch right under its light. Glowstone and other cold lights do nothing.
 */
public final class Heat {
    private Heat() {}

    public static final int RANGE = 6;

    /** How hot a source block is (a torch is 1). Unlit campfires, furnaces and candles are 0. */
    public static float power(BlockState s) {
        if (!s.is(SeasonTags.HEAT_SOURCES)) return 0f;
        if (s.hasProperty(BlockStateProperties.LIT) && !s.getValue(BlockStateProperties.LIT)) return 0f;
        if (s.is(Blocks.LAVA) || s.is(BlockTags.FIRE)) return 3f;
        if (s.is(BlockTags.CAMPFIRES)) return 2.5f;
        if (s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.FURNACE) || s.is(Blocks.SMOKER) || s.is(Blocks.BLAST_FURNACE)) return 1.5f;
        if (s.is(Blocks.LANTERN) || s.is(Blocks.SOUL_LANTERN)) return 0.8f;
        if (s.getBlock() instanceof CandleBlock) return 0.25f * s.getValue(CandleBlock.CANDLES);
        return 1f;
    }

    /**
     * Heat at one spot (an icicle, a water surface, an eave): 0 none, about 1 right beside a
     * torch. Same falloff as for snow; only looks for sources where there is block light.
     */
    public static float atPoint(Level level, BlockPos pos) {
        if (level.getBrightness(LightLayer.BLOCK, pos) < 3) return 0f;
        float heat = 0f;
        int r = RANGE - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > r * r) continue;
            for (int dy = -3; dy <= 3; dy++) {
                float p = power(level.getBlockState(m.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz)));
                if (p <= 0f) continue;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                heat += p * Math.max(0f, 1f - d / RANGE);
            }
        }
        return heat;
    }

    /**
     * Heat reaching the snow of this column (0 none, about 1 right beside a torch). Only looks
     * for sources where there is block light, so open country costs next to nothing.
     */
    public static float at(ServerLevel level, SnowColumn c) {
        int x = c.x(), z = c.z();
        int bottom = c.baseY(), top = Math.max(bottom, c.topSnowY());
        int light = level.getBrightness(LightLayer.BLOCK, new BlockPos(x, top + 1, z));
        for (Direction d : Direction.Plane.HORIZONTAL) {
            light = Math.max(light, level.getBrightness(LightLayer.BLOCK, new BlockPos(x + d.getStepX(), bottom, z + d.getStepZ())));
        }
        if (light < 3) return 0f;
        float heat = 0f;
        int r = RANGE - 1;
        int y0 = bottom - 3, y1 = Math.min(top + 3, y0 + 12);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > r * r) continue;
            for (int y = y0; y <= y1; y++) {
                float p = power(level.getBlockState(m.set(x + dx, y, z + dz)));
                if (p <= 0f) continue;
                int ny = Math.max(bottom, Math.min(top, y)); // nearest bit of the pile
                float d = (float) Math.sqrt(dx * dx + dz * dz + (y - ny) * (y - ny));
                heat += p * Math.max(0f, 1f - d / RANGE);
            }
        }
        return heat;
    }
}
