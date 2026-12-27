package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Air rising off hot ground carries a glider up, and air sinking off cold ground drags it
 * down: circle over a lava lake for a free climb, cross a frozen lake and lose height. Runs on
 * the client because the client moves its own player.
 */
public final class ClientThermals {
    private ClientThermals() {}

    /** How high (blocks) above the ground a thermal still reaches. */
    private static final double REACH = 96;
    private static final double LIFT = 0.11, SINK = 0.05;

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || !p.isFallFlying() || !SeasonsConfig.get().thermals) return;
        double lift = lift(p.level(), p.getX(), p.getY(), p.getZ());
        if (lift == 0) return;
        Vec3 v = p.getDeltaMovement();
        double vy = v.y + lift;
        if (lift > 0) vy = Math.min(vy, 1.2);
        p.setDeltaMovement(v.x, vy, v.z);
    }

    /** Upward push this tick (negative: sinking), from the ground in a 9x9 patch below. */
    static double lift(Level level, double x, double y, double z) {
        double heat = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            int bx = (int) Math.floor(x) + dx * 3, bz = (int) Math.floor(z) + dz * 3;
            if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) - 1;
            double h = y - top;
            if (h < 0 || h > REACH) continue;
            heat += surfaceHeat(level, level.getBlockState(m.set(bx, top, bz))) * (1 - h / REACH);
        }
        heat /= 9;
        return heat > 0 ? LIFT * heat : SINK * heat;
    }

    private static double surfaceHeat(Level level, BlockState s) {
        if (s.getFluidState().is(FluidTags.LAVA)) return 1.0;
        if (s.is(BlockTags.FIRE) || (s.getBlock() instanceof CampfireBlock && s.getValue(CampfireBlock.LIT))) return 0.7;
        if (s.is(Blocks.MAGMA_BLOCK)) return 0.4;
        if (s.is(BlockTags.ICE) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.SNOW) || s.is(Blocks.POWDER_SNOW)) return -0.5;
        // Sun-baked sand makes gentle thermals on a clear day.
        if ((s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA)) && level.isBrightOutside() && !level.isRaining()) return 0.12;
        return 0;
    }
}
