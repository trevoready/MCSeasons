package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import com.mcseasons.world.SnowDrift;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Blowing snow around the camera: dense sideways streaks during blizzards, and low drift
 * skimming off exposed snow in gusts, matching where the server moves snow.
 */
public final class BlizzardParticles {
    private BlizzardParticles() {}

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !SeasonsConfig.get().windParticles) return;
        RandomSource r = level.getRandom();
        Vec3 cam = mc.gameRenderer.mainCamera().position();
        BlockPos camPos = BlockPos.containing(cam);
        Biome biome = level.getBiome(camPos).value();
        if (!biome.coldEnoughToSnow(camPos, level.getSeaLevel())) return;
        float wind = ClientWind.strength();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        // Whiteout: airborne snow racing with the wind.
        float rain = level.getRainLevel(1f);
        if (biome.hasPrecipitation() && rain > 0.2f && SeasonClock.storm > 0.55f) {
            float intensity = Math.clamp((SeasonClock.storm - 0.4f) / 0.6f, 0f, 1f) * rain;
            int n = (int) (55 * intensity * Math.min(2.5f, WindField.stormFactor(wind, 0.5f)));
            for (int i = 0; i < n; i++) {
                double x = cam.x + r.nextInt(29) - 14 + r.nextDouble();
                double y = cam.y + r.nextInt(14) - 3 + r.nextDouble();
                double z = cam.z + r.nextInt(29) - 14 + r.nextDouble();
                if (cam.distanceToSqr(x, y, z) < 9) continue; // too close: would fill the screen
                m.set(x, y, z);
                if (!level.canSeeSky(m) || !level.getBlockState(m).isAir()) continue;
                level.addParticle(ModParticles.BLOWING_SNOW, x, y, z, 0, -0.05, 0);
            }
        }

        // Ground drift: streamers of snow skimming off exposed snow in the gusts. Cold powder
        // goes in a breeze, wet snow needs a gale, and behind walls the air is too calm.
        if (wind > 0.2f) {
            float thr = SnowDrift.THRESHOLD * SnowDrift.stickiness(level, camPos);
            int samples = (int) Math.min(192, 48 * WindField.stormFactor(wind, 0.45f));
            for (int i = 0; i < samples; i++) {
                int x = camPos.getX() + r.nextInt(33) - 16;
                int z = camPos.getZ() + r.nextInt(33) - 16;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                if (Math.abs(top - cam.y) > 12) continue;
                m.set(x, top - 1, z);
                BlockState s = level.getBlockState(m);
                if (!s.is(Blocks.SNOW) && !s.is(Blocks.SNOW_BLOCK)) {
                    // Layer snow doesn't always reach the heightmap top; check the block itself.
                    m.set(x, top, z);
                    s = level.getBlockState(m);
                    if (!s.is(Blocks.SNOW)) continue;
                }
                float shelter = ClientAir.shelter(level, x + 0.5, z + 0.5, ClientAir.groundY(level, x, z));
                float push = wind * ClientAir.gust(level, x, z) * WindField.heightFactor(0) * (1 - 0.85f * shelter);
                if (push < thr || r.nextFloat() > (push - thr) * 4f) continue;
                double y = s.is(Blocks.SNOW) && m.getY() == top ? top + s.getValue(SnowLayerBlock.LAYERS) / 8.0 : top;
                level.addParticle(ModParticles.BLOWING_SNOW, x + r.nextDouble(), y + 0.05, z + r.nextDouble(), 0, 0, 0);
            }
        }
    }
}
