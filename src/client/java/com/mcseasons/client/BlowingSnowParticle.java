package com.mcseasons.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import com.mcseasons.weather.WindField;

/**
 * Wind-driven snow. Airborne flakes race sideways with the gusts; ground drift (spawned with
 * yd == 0) skims low over the snow surface in short hops. Behind walls the air goes calm
 * and swirls.
 */
public class BlowingSnowParticle extends TextureSheetParticle {
    private final boolean drift;
    private final float phase;
    private int groundY;
    private float shelter;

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
        this.groundY = ClientAir.groundY(level, x, z);
        this.shelter = ClientAir.shelter(level, x, z, groundY);
        double[] air = air();
        this.xd = air[0];
        this.zd = air[1];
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
        if ((age & 3) == 0) {
            groundY = ClientAir.groundY(level, x, z);
            shelter = ClientAir.shelter(level, x, z, groundY);
        }
        double[] air = air();
        xd += (air[0] - xd) * 0.2 + Mth.sin(age * 0.5f + phase) * 0.01;
        zd += (air[1] - zd) * 0.2 + Mth.cos(age * 0.45f + phase) * 0.01;
        if (drift) {
            yd -= 0.006;
            if (onGround) { // saltation: hop along the surface, higher in strong gusts
                float push = ClientWind.strength() * ClientAir.gust(level, x, z) * (1 - 0.85f * shelter);
                yd = 0.02 + random.nextFloat() * 0.05 * push;
            }
        } else {
            yd += (-0.05 + air[2] - yd) * 0.1 + Mth.sin(age * 0.3f + phase) * 0.008;
        }
        move(xd, yd, zd);
        if (!drift && onGround) age = Math.max(age, lifetime - 5);

        // Fade in quickly, fade out at the end.
        float in = Math.min(1f, age / 5f);
        float out = Math.min(1f, (lifetime - age) / 8f);
        alpha = Math.min(in, out) * (drift ? 0.75f : 0.9f);
    }

    /** Air velocity here: gusty, slower near the ground, calm and swirling behind walls. */
    private double[] air() {
        float gust = ClientAir.gust(level, x, z);
        float hf = WindField.heightFactor(y - groundY);
        double k = 0.5 * gust * hf * (drift ? 1.0 : 1.2);
        double ax = ClientWind.x * k, az = ClientWind.z * k, ay = 0;
        if (shelter > 0) {
            float e = shelter * ClientWind.strength();
            ax = ax * (1 - 0.85 * shelter) + Mth.cos(age * 0.12f + phase) * 0.06 * e;
            az = az * (1 - 0.85 * shelter) + Mth.sin(age * 0.12f + phase) * 0.06 * e;
            ay = Mth.sin(age * 0.09f + phase) * 0.03 * e;
        }
        return new double[]{ax, az, ay};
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
