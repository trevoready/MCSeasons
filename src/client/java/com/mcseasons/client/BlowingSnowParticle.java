package com.mcseasons.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/**
 * Wind-driven snow. Airborne flakes race sideways with the wind; ground drift (spawned with
 * yd == 0) skims low over the snow surface in short hops.
 */
public class BlowingSnowParticle extends TextureSheetParticle {
    private final boolean drift;
    private final float phase;

    protected BlowingSnowParticle(ClientLevel level, double x, double y, double z, boolean drift, SpriteSet sprites) {
        super(level, x, y, z);
        pickSprite(sprites);
        this.drift = drift;
        this.phase = random.nextFloat() * Mth.TWO_PI;
        this.hasPhysics = true;
        this.gravity = 0f;
        this.friction = 1f;
        this.quadSize = drift ? 0.05f + random.nextFloat() * 0.04f : 0.06f + random.nextFloat() * 0.06f;
        this.lifetime = drift ? 25 + random.nextInt(25) : 40 + random.nextInt(40);
        float speed = drift ? 0.7f : 0.9f;
        this.xd = ClientWind.x * speed;
        this.zd = ClientWind.z * speed;
        this.yd = drift ? 0.02 : -0.03 - random.nextFloat() * 0.03;
        float w = 0.92f + random.nextFloat() * 0.08f;
        setColor(w, w, Math.min(1f, w + 0.03f));
        this.alpha = 0f;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        float speed = drift ? 0.7f : 0.9f;
        xd += (ClientWind.x * speed - xd) * 0.15 + Mth.sin(age * 0.5f + phase) * 0.01;
        zd += (ClientWind.z * speed - zd) * 0.15 + Mth.cos(age * 0.45f + phase) * 0.01;
        if (drift) {
            yd -= 0.006;
            if (onGround) yd = 0.03 + random.nextFloat() * 0.04 * ClientWind.strength(); // hop along the surface
        } else {
            yd += (-0.05 - yd) * 0.1 + Mth.sin(age * 0.3f + phase) * 0.008;
        }
        move(xd, yd, zd);
        if (!drift && onGround) age = Math.max(age, lifetime - 5);

        // Fade in quickly, fade out at the end.
        float in = Math.min(1f, age / 5f);
        float out = Math.min(1f, (lifetime - age) / 8f);
        alpha = Math.min(in, out) * (drift ? 0.75f : 0.9f);
    }

    @Override
    public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        /** yd == 0 → ground drift, anything else → airborne. */
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new BlowingSnowParticle(level, x, y, z, yd == 0, sprites);
        }
    }
}
