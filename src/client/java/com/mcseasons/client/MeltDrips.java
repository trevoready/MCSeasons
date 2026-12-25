package com.mcseasons.client;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Meltwater dripping off snowy roofs and ledges around the camera: from the underside of
 * overhangs and over the lip of every edge, while the snow on top is melting (a thaw, a warm
 * house under it, or bright sun on a cold day, which is when icicles grow).
 */
public final class MeltDrips {
    private MeltDrips() {}

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !SeasonsConfig.get().windParticles) return;
        RandomSource r = level.random;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        int cx = (int) Math.floor(cam.x), cz = (int) Math.floor(cam.z);
        boolean sunny = level.isDay() && level.getRainLevel(1f) < 0.2f;
        int torch = SeasonsConfig.get().torchMeltLight;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        for (int i = 0; i < 40; i++) {
            int x = cx + r.nextInt(41) - 20, z = cz + r.nextInt(41) - 20;
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            m.set(x, y, z);
            if (!isSnow(level.getBlockState(m))) continue;
            while (isSnow(level.getBlockState(m)) && m.getY() > level.getMinBuildHeight()) m.move(Direction.DOWN);
            BlockPos support = m.immutable();
            BlockState sup = level.getBlockState(support);
            if (sup.isAir() || !sup.getFluidState().isEmpty()) continue;
            BlockPos snow = support.above();

            float rate;
            if (!level.getBiome(snow).value().coldEnoughToSnow(snow)
                    && com.mcseasons.season.SeasonClock.meltFactor(snow.getY()) > 0) rate = 0.6f;  // thaw (below the spring snowline)
            else if (level.getBrightness(LightLayer.BLOCK, support.below()) >= torch - 3) rate = 0.3f; // heated house
            else if (sunny && level.canSeeSky(snow)) rate = 0.08f;                            // sun on a frosty day
            else continue;
            if (r.nextFloat() > rate) continue;

            // Under an overhang the water drips straight off the underside.
            if (level.getBlockState(support.below()).isAir()) {
                level.addParticle(ParticleTypes.DRIPPING_WATER,
                        x + 0.15 + r.nextDouble() * 0.7, support.getY() - 0.02, z + 0.15 + r.nextDouble() * 0.7, 0, 0, 0);
                continue;
            }
            // Otherwise it runs to the edge and over the lip.
            Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(r);
            BlockPos out = support.relative(d);
            if (!level.getBlockState(out).isAir() || !level.getBlockState(out.below()).isAir()) continue;
            double along = 0.1 + r.nextDouble() * 0.8;
            double px = x + 0.5 + d.getStepX() * 0.56 + (d.getStepX() == 0 ? along - 0.5 : 0);
            double pz = z + 0.5 + d.getStepZ() * 0.56 + (d.getStepZ() == 0 ? along - 0.5 : 0);
            level.addParticle(ParticleTypes.DRIPPING_WATER, px, support.getY() + 0.85, pz, 0, 0, 0);
        }
    }

    private static boolean isSnow(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK);
    }
}
