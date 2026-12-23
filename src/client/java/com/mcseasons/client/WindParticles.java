package com.mcseasons.client;

import com.mcseasons.ModParticles;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Ambient leaves blowing off trees and out of leaf piles around the camera. */
public final class WindParticles {
    private WindParticles() {}

    private static final int RADIUS = 24;

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !SeasonsConfig.get().windParticles) return;
        RandomSource r = level.random;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        float wind = ClientWind.strength();

        float rate;
        if (SeasonClock.season() == Season.AUTUMN) {
            rate = 0.3f + 0.7f * Mth.sin((float) (Math.PI * SeasonClock.seasonProgress()));
        } else if (SeasonClock.storm > 0.5f) {
            rate = 0.25f * SeasonClock.storm; // storms rip green leaves too
        } else if (wind > 0.5f) {
            rate = 0.04f;
        } else {
            rate = 0f;
        }
        rate *= 0.4f + wind;

        float tries = 30 * rate;
        int n = (int) tries + (r.nextFloat() < tries - (int) tries ? 1 : 0);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            m.set(cam.x + r.nextInt(RADIUS * 2 + 1) - RADIUS,
                    cam.y + r.nextInt(21) - 6,
                    cam.z + r.nextInt(RADIUS * 2 + 1) - RADIUS);
            BlockState s = level.getBlockState(m);
            if (!(s.getBlock() instanceof LeavesBlock) || s.getValue(LeavesBlock.PERSISTENT)) continue;
            if (!level.getBlockState(m.below()).isAir()) continue;
            level.addParticle(ModParticles.FALLING_LEAF,
                    m.getX() + r.nextFloat(), m.getY() - 0.05, m.getZ() + r.nextFloat(), 0, 0, 0);
        }

        // Gusts lift leaves out of piles on the ground.
        if (wind > 0.35f) {
            int gusts = (int) (wind * 12);
            for (int i = 0; i < gusts; i++) {
                m.set(cam.x + r.nextInt(33) - 16, cam.y + r.nextInt(9) - 4, cam.z + r.nextInt(33) - 16);
                if (!level.getBlockState(m).is(ModBlocks.LEAF_PILE) || r.nextFloat() > wind - 0.25f) continue;
                level.addParticle(ModParticles.FALLING_LEAF,
                        m.getX() + r.nextFloat(), m.getY() + 0.3, m.getZ() + r.nextFloat(), 0, 0.08 + wind * 0.08, 0);
            }
        }
    }
}
