package com.mcseasons.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/**
 * A leaf that flutters down and is carried by the wind. On the ground it tumbles along
 * in strong wind and settles when it's calm.
 */
public class FallingLeafParticle extends TextureSheetParticle {
    private final float phase;
    private float spin;
    private int groundTicks;

    protected FallingLeafParticle(ClientLevel level, double x, double y, double z, double gustLift, SpriteSet sprites) {
        super(level, x, y, z);
        pickSprite(sprites);
        this.quadSize = 0.07f + random.nextFloat() * 0.05f;
        this.lifetime = 220 + random.nextInt(120);
        this.gravity = 0f;
        this.friction = 1f;
        this.hasPhysics = true;
        this.phase = random.nextFloat() * Mth.TWO_PI;
        this.spin = (random.nextFloat() - 0.5f) * 0.25f;
        this.xd = ClientWind.x * 0.2;
        this.zd = ClientWind.z * 0.2;
        this.yd = gustLift;
        this.roll = random.nextFloat() * Mth.TWO_PI;
        this.oRoll = roll;

        int c = BiomeColors.getAverageFoliageColor(level, BlockPos.containing(x, y, z));
        float shade = 0.85f + random.nextFloat() * 0.25f;
        setColor(Math.min(1f, (c >> 16 & 255) / 255f * shade),
                Math.min(1f, (c >> 8 & 255) / 255f * shade),
                Math.min(1f, (c & 255) / 255f * shade));
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        oRoll = roll;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        float wind = ClientWind.strength();
        float wx = ClientWind.x * 0.35f, wz = ClientWind.z * 0.35f;

        if (!onGround) {
            groundTicks = 0;
            xd += (wx - xd) * 0.04 + Mth.sin(age * 0.15f + phase) * 0.006;
            zd += (wz - zd) * 0.04 + Mth.cos(age * 0.13f + phase) * 0.006;
            yd -= 0.004;
            double terminal = -0.05 + Mth.sin(age * 0.2f + phase) * 0.02;
            if (yd < terminal) yd = terminal;
            // Strong gusts occasionally lift a leaf back up.
            if (wind > 0.6f && random.nextFloat() < 0.01f) yd += 0.05 * wind;
            roll += spin * (1f + wind * 2f);
        } else {
            groundTicks++;
            if (wind > 0.4f) {
                // Tumbling along the ground.
                xd += (wx * 0.5 - xd) * 0.1;
                zd += (wz * 0.5 - zd) * 0.1;
                if (random.nextFloat() < 0.05f * wind) yd = 0.06 * wind;
                roll += spin;
            } else {
                xd *= 0.6;
                zd *= 0.6;
                if (groundTicks > 30) age = Math.max(age, lifetime - 20);
            }
        }

        move(xd, yd, zd);
        if (lifetime - age < 20) alpha = (lifetime - age) / 20f;
    }

    @Override
    public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new FallingLeafParticle(level, x, y, z, yd, sprites);
        }
    }
}
