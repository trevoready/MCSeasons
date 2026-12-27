package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.weather.WindField;
import com.mcseasons.world.LeafSpecies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ambient leaves around the camera. Each tree sheds by its species and how far its leaves
 * have turned, and gust fronts rolling through make trees let go in waves. Gusts also lift
 * leaves out of dry piles, except where a wall shelters them.
 */
public final class WindParticles {
    private WindParticles() {}

    private static final int RADIUS = 24;
    private static final int SAMPLES = 128;

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !SeasonsConfig.get().windParticles) return;
        RandomSource r = level.random;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        float s = ClientWind.strength();
        float mult = SeasonsConfig.get().leafRate;

        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < SAMPLES; i++) {
            m.set(cam.x + r.nextInt(RADIUS * 2 + 1) - RADIUS,
                    cam.y + r.nextInt(21) - 6,
                    cam.z + r.nextInt(RADIUS * 2 + 1) - RADIUS);
            BlockState st = level.getBlockState(m);
            if (!LeafSpecies.isLeaves(st)) continue;
            if (st.hasProperty(LeavesBlock.PERSISTENT) && st.getValue(LeavesBlock.PERSISTENT)) continue;
            if (com.mcseasons.block.SeasonProps.isBare(st)) continue; // nothing left to drop
            if (!level.getBlockState(m.below()).isAir()) continue;
            float rate = LeafSpecies.of(st).shedRate(m.getY());
            if (rate <= 0) continue;
            float gust = ClientAir.gust(level, m.getX(), m.getZ());
            if (r.nextFloat() < rate * mult * (0.3f + s * gust * 1.4f) * WindField.stormFactor(s * gust, 0.5f)) {
                level.addParticle(ModParticles.FALLING_LEAF,
                        m.getX() + r.nextFloat(), m.getY() - 0.05, m.getZ() + r.nextFloat(), 0, 0, 0);
            }
        }

        // Gusts lift leaves out of exposed piles. Wet leaves need a gale.
        if (s < 0.2f) return;
        float thr = level.isRaining() ? 0.3f : 0.12f;
        int samples = (int) Math.min(96, 24 * WindField.stormFactor(s, 0.45f));
        for (int i = 0; i < samples; i++) {
            m.set(cam.x + r.nextInt(33) - 16, cam.y + r.nextInt(9) - 4, cam.z + r.nextInt(33) - 16);
            if (!level.getBlockState(m).is(ModBlocks.LEAF_PILE)) continue;
            float gust = ClientAir.gust(level, m.getX(), m.getZ());
            float shelter = ClientAir.shelter(level, m.getX() + 0.5, m.getZ() + 0.5, ClientAir.groundY(level, m.getX(), m.getZ()));
            float push = s * gust * WindField.heightFactor(0) * (1 - 0.75f * shelter);
            if (push < thr + 0.02f || r.nextFloat() > (push - thr) * 3f) continue;
            level.addParticle(ModParticles.FALLING_LEAF, m.getX() + r.nextFloat(), m.getY() + 0.4, m.getZ() + r.nextFloat(),
                    ClientWind.x * 0.1, 0.05 + push * 0.15, ClientWind.z * 0.1);
        }
    }
}
