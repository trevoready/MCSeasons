package com.mcseasons.client;

import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import com.mcseasons.world.LeafSpecies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * A falling leaf with real leaf aerodynamics:
 * <ul>
 * <li>Most leaves fall like a pendulum: they swing side to side, dropping fastest in the
 * middle of each swing and almost hanging at the ends, rocking as they go.</li>
 * <li>Some tumble end over end instead and fall faster and straighter.</li>
 * <li>They ride the gusty wind, which is slower near the ground. Behind walls the air goes
 * calm and swirls, and strong gusts can lift a leaf back up.</li>
 * <li>On the ground they skitter along in gusts and rest in lulls; on water they float
 * with the current.</li>
 * </ul>
 * The leaf takes the colour of the tree or pile it came from, and flickers light and dark
 * as it turns over.
 */
public class FallingLeafParticle extends SingleQuadParticle {
    private final float phase, omega, swingAmp, restTicks;
    private final float baseR, baseG, baseB;
    private boolean tumbling;
    private float spin, axis, flip;
    private double driftX, driftZ;
    private int groundTicks;
    private boolean floating;
    // Cached surroundings, refreshed every few ticks.
    private int groundY;
    private float shelter;

    protected FallingLeafParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, SpriteSet sprites) {
        super(level, x, y, z, sprites.get(level.getRandom()));
        this.quadSize = 0.06f + random.nextFloat() * 0.05f;
        this.lifetime = 300 + random.nextInt(200);
        this.gravity = 0f;
        this.friction = 1f;
        this.hasPhysics = true;
        this.phase = random.nextFloat() * Mth.TWO_PI;
        this.omega = 0.10f + random.nextFloat() * 0.08f;
        this.swingAmp = 0.035f + random.nextFloat() * 0.04f;
        this.axis = random.nextFloat() * Mth.TWO_PI;
        this.tumbling = random.nextFloat() < 0.22f;
        this.spin = (random.nextBoolean() ? 1 : -1) * (0.15f + random.nextFloat() * 0.25f);
        this.restTicks = 60 + random.nextInt(160);
        this.driftX = xd + ClientWind.x * 0.1;
        this.driftZ = zd + ClientWind.z * 0.1;
        this.xd = driftX;
        this.zd = driftZ;
        this.yd = yd;
        this.roll = random.nextFloat() * Mth.TWO_PI;
        this.oRoll = roll;
        refreshSurroundings();

        int c = sourceColor(level, x, y, z);
        float shade = 0.85f + random.nextFloat() * 0.25f;
        baseR = Math.min(1f, (c >> 16 & 255) / 255f * shade);
        baseG = Math.min(1f, (c >> 8 & 255) / 255f * shade);
        baseB = Math.min(1f, (c & 255) / 255f * shade);
        setColor(baseR, baseG, baseB);
    }

    /** The colour of the leaves or pile this leaf came from. */
    private static int sourceColor(ClientLevel level, double x, double y, double z) {
        BlockPos p = BlockPos.containing(x, y, z);
        for (int dy : new int[]{0, 1, -1, 2}) {
            BlockPos q = p.above(dy);
            BlockState s = level.getBlockState(q);
            if (s.is(Blocks.CHERRY_LEAVES)) return 0xF2B5CF;
            if (s.is(ModBlocks.LEAF_PILE)) return ClientColors.pileColor(s.getValue(LeafPileBlock.COLOR), q);
            if (LeafSpecies.isLeaves(s) || s.is(Blocks.VINE)) {
                var tintSrc = Minecraft.getInstance().getBlockColors().getTintSource(s, 0);
                int c = tintSrc == null ? -1 : tintSrc.colorInWorld(s, level, q);
                if (c != -1) return c;
            }
        }
        return BiomeColors.getAverageFoliageColor(level, p);
    }

    private void refreshSurroundings() {
        groundY = ClientAir.groundY(level, x, z);
        shelter = ClientAir.shelter(level, x, z, groundY);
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
        if ((age & 3) == 0) refreshSurroundings();

        float s = ClientWind.strength();
        float gust = ClientAir.gust(level, x, z);
        // Air velocity in blocks per tick (matches the server's leaf flights).
        float hf = WindField.heightFactor(y - groundY);
        double ax = ClientWind.x * gust * hf * 0.5, az = ClientWind.z * gust * hf * 0.5, ay = 0;
        if (shelter > 0) {
            // Calm, swirling air behind a wall, with a backflow toward it near the ground.
            float e = shelter * s;
            ax = ax * (1 - 0.85 * shelter) + Mth.cos(age * 0.07f + phase) * 0.05 * e - ClientWind.x * 0.12 * shelter;
            az = az * (1 - 0.85 * shelter) + Mth.sin(age * 0.07f + phase) * 0.05 * e - ClientWind.z * 0.12 * shelter;
            ay = Mth.sin(age * 0.05f + phase) * 0.025 * e;
        }

        BlockPos here = BlockPos.containing(x, y, z);
        FluidState fluid = level.getFluidState(here);
        if (!floating && fluid.is(FluidTags.WATER) && y < here.getY() + fluid.getHeight(level, here) + 0.02) floating = true;

        if (floating) {
            floatOnWater(here, fluid);
        } else if (!onGround) {
            groundTicks = 0;
            if (tumbling) {
                driftX += (ax - driftX) * 0.12;
                driftZ += (az - driftZ) * 0.12;
                xd = driftX;
                zd = driftZ;
                yd += (-0.085 + ay - yd) * 0.2;
                roll += spin * 1.5f;
                flip += spin * 2f;
            } else {
                // Pendulum: swing velocity peaks mid-swing, where the leaf also drops fastest.
                float ph = age * omega + phase;
                float c = Mth.cos(ph);
                driftX += (ax - driftX) * 0.08;
                driftZ += (az - driftZ) * 0.08;
                axis += 0.004f;
                xd = driftX + Mth.cos(axis) * swingAmp * c;
                zd = driftZ + Mth.sin(axis) * swingAmp * c;
                double target = -(0.012 + 0.06 * c * c) + 0.012 * (1 - c * c);
                yd += (target + ay - yd) * 0.15;
                roll = phase + 0.7f * Mth.sin(ph);
                flip = Mth.sin(ph) * 1.2f;
                // A hard gust can knock a gliding leaf into a tumble.
                if (s * gust > 1.0f && random.nextFloat() < 0.01f) tumbling = true;
            }
            if (gust > 1.7f && s > 0.6f && shelter < 0.3f) yd += 0.004; // gusty updraft
        } else {
            float push = s * gust * WindField.heightFactor(0) * (1 - 0.75f * shelter);
            if (push > 0.12f && !level.isRaining()) {
                // Skittering along the ground, with the odd hop.
                driftX += (ax * 0.6 - driftX) * 0.2;
                driftZ += (az * 0.6 - driftZ) * 0.2;
                if (random.nextFloat() < 0.04f) yd = 0.03 + push * 0.12;
                roll += spin * push * 2;
                flip += spin * push * 3;
                groundTicks = Math.max(0, groundTicks - 1);
            } else {
                driftX *= 0.5;
                driftZ *= 0.5;
                flip *= 0.8f;
                if (++groundTicks > restTicks) age = Math.max(age, lifetime - 30);
            }
            xd = driftX;
            zd = driftZ;
        }

        move(xd, yd, zd);
        float shade = 0.72f + 0.28f * Math.abs(Mth.cos(flip));
        setColor(baseR * shade, baseG * shade, baseB * shade);
        if (lifetime - age < 30) alpha = (lifetime - age) / 30f;
    }

    /** Drifts with the current and wind, bobbing on the surface, turning slowly. */
    private void floatOnWater(BlockPos here, FluidState fluid) {
        if (!fluid.is(FluidTags.WATER)) {
            BlockPos below = here.below();
            FluidState f2 = level.getFluidState(below);
            if (!f2.is(FluidTags.WATER)) { // drifted ashore
                floating = false;
                return;
            }
            here = below;
            fluid = f2;
        }
        double surface = here.getY() + fluid.getHeight(level, here) + 0.01 + Mth.sin(age * 0.1f + phase) * 0.01;
        Vec3 flow = fluid.getFlow(level, here);
        driftX += (flow.x * 0.05 + ClientWind.x * 0.03 - driftX) * 0.05;
        driftZ += (flow.z * 0.05 + ClientWind.z * 0.03 - driftZ) * 0.05;
        xd = driftX;
        zd = driftZ;
        yd = (surface - y) * 0.3;
        roll += spin * 0.05f;
        flip = 0;
        if (age < lifetime - 100 && random.nextFloat() < 0.002f) age = lifetime - 100; // waterlogged, sinks
    }

    @Override
    public SingleQuadParticle.Layer getLayer() { return SingleQuadParticle.Layer.TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xd, double yd, double zd, net.minecraft.util.RandomSource random) {
            return new FallingLeafParticle(level, x, y, z, xd, yd, zd, sprites);
        }
    }
}
