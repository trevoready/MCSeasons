package com.mcseasons.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/** Is this spot in direct sunlight right now? Casts a short ray toward the sun. */
public final class SunUtil {
    private SunUtil() {}

    public static boolean isSunlit(ServerLevel level, BlockPos pos) {
        if (!level.isBrightOutside() || level.isRaining()) return false;
        if (level.getBrightness(LightLayer.SKY, pos) < 15) return false; // under trees / overhangs
        // Sun angle: 0 = noon, a quarter turn = sunset, three quarters = sunrise. Sun rises in +X (east).
        float angle = level.environmentAttributes().getDimensionValue(net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE) * Mth.DEG_TO_RAD;
        double dx = -Mth.sin(angle);
        double dy = Mth.cos(angle);
        if (dy < 0.12) return false; // sun too low: long shadows everywhere
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        for (int i = 1; i <= 14; i++) {
            m.set(Mth.floor(x + dx * i), Mth.floor(y + dy * i), Mth.floor(z));
            if (!level.isLoaded(m)) return true;
            BlockState s = level.getBlockState(m);
            if (s.canOcclude()) return false;
        }
        return true;
    }
}
