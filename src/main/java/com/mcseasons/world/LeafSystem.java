package com.mcseasons.world;

import com.mcseasons.ModParticles;
import com.mcseasons.block.LeafColor;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.block.SeasonProps;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.weather.WindField;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * The leaf engine. A shed leaf goes through three stages, like a real one:
 * <ol>
 * <li><b>Flight</b>: it falls at about 1.2 blocks/s while the wind carries it, so leaves
 * from tall trees and strong gusts go further. A wall in the way stops it at its foot; the
 * calm air behind a wall drops it early.</li>
 * <li><b>Tumbling</b>: on the ground, dry leaves skitter downwind in gusts and stop in lulls,
 * against curbs and walls, in corners and hollows, and in the lee of buildings (out to about
 * three times the wall's height). Wet leaves stick where they land.</li>
 * <li><b>Settling</b>: piles slump if they get steeper than half a block per block. Leaves
 * that land on water float with the current and wind until they wash up on a shore.</li>
 * </ol>
 * Wind is gusty ({@link WindField}), so trees shed and piles lift in waves.
 */
public final class LeafSystem {
    private LeafSystem() {}

    /** Leaves fall about 1.2 blocks per second. */
    private static final double FALL_SPEED = 0.06;
    /** Ground-level push needed to move a dry leaf. */
    private static final float TUMBLE_THRESHOLD = 0.12f;
    private static final int STACK_LIMIT_BLOCKS = 2;

    private static long lastWetTick = Long.MIN_VALUE / 2;

    public static void process(ServerLevel level, int x, int z, RandomSource r) {
        long time = level.getGameTime();
        wet(level);
        float s = SeasonClock.windStrength();
        float gust = WindField.gust(x, z, time, SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);

        // 1. Shedding from the canopy.
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockState top = level.getBlockState(new BlockPos(x, topY, z));
        if (LeafSpecies.isLeaves(top) && !(top.hasProperty(LeavesBlock.PERSISTENT) && top.getValue(LeavesBlock.PERSISTENT))) {
            LeafSpecies species = LeafSpecies.of(top);
            if (species.goesBare()) {
                canopy(level, x, topY, z, species, r, stormStrip(s * gust));
                if (SeasonProps.isBare(level.getBlockState(new BlockPos(x, topY, z)))) return;
            }
            float storm = WindField.stormFactor(s * gust, 0.5f);
            float rate = species.shedRate(topY) * SeasonsConfig.get().leafRate * (0.4f + s * gust * 1.4f) * storm;
            if (r.nextFloat() < rate) {
                level.sendParticles(ModParticles.FALLING_LEAF, x + 0.5, topY - 0.3, z + 0.5, 2 + r.nextInt(3), 0.4, 0.2, 0.4, 0);
                // Evergreens drop a trickle of old leaves; deciduous litter comes from going bare (below).
                boolean petals = species == LeafSpecies.CHERRY && SeasonClock.season() == com.mcseasons.season.Season.SPRING;
                if (!species.goesBare() || petals) {
                    // A gale tears off far more than a breeze, green ones too.
                    int n = r.nextFloat() < Math.min(1f, 0.3f * storm) ? 1 + (int) Math.min(3f, (storm - 1f) * 0.5f) : 0;
                    for (int i = 0; i < n && WindTransport.budget(); i++) {
                        release(level, x, topY - r.nextInt(2), z, species.colorNow(topY), r);
                    }
                }
            }
            return;
        }

        // 2. Gusts scour piles that aren't sheltered. Wet leaves stick, but a gale still moves them.
        if (s < 0.05f) return;
        float thr = tumbleThreshold(level);
        int g = groundY(level, x, z);
        BlockPos pilePos = topPile(level, x, g, z);
        if (pilePos == null) return;
        float push = groundPush(level, x, z, g, s, gust);
        if (push <= thr + 0.02f || r.nextFloat() > (push - thr) * 3f) return;
        if (trapped(level, x, z, g)) return;
        int n = Math.min(5, Math.max(push > 0.4f ? 2 : 1, (int) WindField.stormFactor(push, thr + 0.1f)));
        for (int i = 0; i < n && WindTransport.budget(); i++) {
            BlockState pile = level.getBlockState(pilePos);
            if (!pile.is(ModBlocks.LEAF_PILE)) break;
            LeafColor color = pile.getValue(LeafPileBlock.COLOR);
            LeafPileBlock.removeLayer(level, pilePos, pile);
            level.sendParticles(ModParticles.FALLING_LEAF, x + 0.5, pilePos.getY() + 0.4, z + 0.5, 3, 0.4, 0.1, 0.4, 0.02);
            tumble(level, x, z, color, r, 4 + (int) (push * 20), true);
        }
    }

    /**
     * Brings the leaf blocks of a crown column in line with the season: each block has its own
     * fixed threshold, so the canopy thins block by block and the same blocks come back first.
     * Each block that drops its leaves can leave one layer of litter: a tree's litter is limited
     * by its leaves, not by how long autumn lasts.
     */
    private static void canopy(ServerLevel level, int x, int topY, int z, LeafSpecies species, RandomSource r, float strip) {
        boolean autumn = SeasonClock.season() == com.mcseasons.season.Season.AUTUMN;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int gap = 0;
        for (int y = topY; y > topY - 12 && gap < 3; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!s.hasProperty(SeasonProps.BARE) || LeafSpecies.of(s) != species) {
                if (s.is(BlockTags.LOGS) || s.isAir()) { gap++; continue; } // through the branches
                break;
            }
            gap = 0;
            if (s.getValue(LeavesBlock.PERSISTENT)) continue; // hedges and builds keep theirs
            float threshold = (Mth.getSeed(x, y, z) >>> 40 & 0xFFFF) / 65536f;
            // Cherries flower in early spring, on the branch, before anything else is green.
            boolean blooming = species == LeafSpecies.CHERRY && SeasonClock.season() == com.mcseasons.season.Season.SPRING;
            boolean bare = !blooming && threshold < SeasonClock.shedFraction(y) + strip;
            if (bare == s.getValue(SeasonProps.BARE)) continue;
            if (!bare && autumn) continue; // a storm stripped it: the leaves don't grow back until spring
            level.setBlock(m, s.setValue(SeasonProps.BARE, bare), Block.UPDATE_CLIENTS);
            if (bare) {
                level.sendParticles(ModParticles.FALLING_LEAF, x + 0.5, y - 0.3, z + 0.5, 3, 0.4, 0.2, 0.4, 0);
                if (r.nextFloat() < 0.5f * SeasonsConfig.get().leafRate && WindTransport.budget()) {
                    release(level, x, y, z, species.colorNow(y), r);
                }
            }
        }
    }

    /**
     * How far a storm in autumn strips a canopy ahead of the season: the share of leaf blocks it
     * brings down early. Nothing in a breeze, up to about a third of the turning leaves in a gale.
     */
    private static float stormStrip(float push) {
        if (SeasonClock.season() != com.mcseasons.season.Season.AUTUMN) return 0f;
        return 0.35f * Mth.clamp((push - 0.55f) * SeasonsConfig.get().stormWind, 0f, 1f);
    }

    /** Push needed to move a leaf on the ground: wet leaves stick, so only a gale moves them. */
    private static float tumbleThreshold(ServerLevel level) {
        return wet(level) ? TUMBLE_THRESHOLD * 2.5f : TUMBLE_THRESHOLD;
    }

    /** Whether leaves are wet: during rain and for two minutes after. Wet leaves stick. */
    public static boolean wet(ServerLevel level) {
        long now = level.getGameTime();
        // A different world (or /time set back) can put us before the last wet tick: forget it.
        if (now < lastWetTick) lastWetTick = Long.MIN_VALUE / 2;
        if (level.isRaining()) lastWetTick = now;
        return now - lastWetTick < 2400;
    }

    public static void clear() {
        lastWetTick = Long.MIN_VALUE / 2;
    }

    // ------------------------------------------------------------------ flight

    /** A leaf lets go at height y above column x/z. */
    static void release(ServerLevel level, int x, int y, int z, LeafColor color, RandomSource r) {
        float s = SeasonClock.windStrength();
        int g = groundY(level, x, z);
        double h = Math.max(0.5, y - g + 0.5);
        if (s < 0.05f) { // calm: flutters down under the crown
            settle(level, x + r.nextInt(3) - 1, z + r.nextInt(3) - 1, color, r);
            return;
        }
        float gust = WindField.gust(x, z, level.getGameTime(), SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
        double speed = s * gust * WindField.heightFactor(h) * 0.5; // blocks per tick
        double fall = wet(level) ? FALL_SPEED * 2 : FALL_SPEED;
        double dist = Math.min(40, speed * h / fall * (0.7 + r.nextFloat() * 0.6));
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + r.nextGaussian() * 0.25;
        double dx = Math.cos(ang), dz = Math.sin(ang);

        double fx = x + 0.5, fz = z + 0.5;
        int px = x, pz = z;
        for (double d = 0.7; d < dist; d += 0.7) {
            fx += dx * 0.7;
            fz += dz * 0.7;
            int cx = Mth.floor(fx), cz = Mth.floor(fz);
            if (cx == px && cz == pz) continue;
            if (!level.hasChunk(cx >> 4, cz >> 4)) return; // blown out of the loaded world
            double fy = y - h * d / dist;
            int cg = groundY(level, cx, cz);
            if (cg > fy) { // flew into a wall or hillside: drops at its foot
                settle(level, px, pz, color, r);
                return;
            }
            if (r.nextFloat() < 0.3f && LeafSpecies.isLeaves(level.getBlockState(new BlockPos(cx, Mth.floor(fy), cz)))) {
                return; // caught in another tree's branches
            }
            if (fy - cg < 6 && r.nextFloat() < 0.4f) {
                int lee = leeTop(level, cx, cz, dx, dz, cg);
                if (lee > cg && fy < lee + 1.5) { // skimming over a wall: the eddy behind it pulls the leaf down
                    settle(level, cx, cz, color, r);
                    return;
                }
            }
            px = cx;
            pz = cz;
        }
        float push = s * gust * WindField.heightFactor(0);
        tumble(level, px, pz, color, r, 2 + (int) (push * 16), false);
    }

    // ------------------------------------------------------------------ tumbling

    /** A leaf on the ground skitters downwind until something stops it, then settles. */
    static void tumble(ServerLevel level, int x, int z, LeafColor color, RandomSource r, int maxSteps, boolean leaveStart) {
        float s = SeasonClock.windStrength();
        float thr = tumbleThreshold(level);
        if (s < 0.05f) maxSteps = leaveStart ? 1 : 0;
        double ang = Mth.atan2(SeasonClock.windZ, SeasonClock.windX) + r.nextGaussian() * 0.3;
        double dx = Math.cos(ang), dz = Math.sin(ang);
        double fx = x + 0.5, fz = z + 0.5;
        int cx = x, cz = z;
        long time = level.getGameTime();
        for (int i = 0; i < maxSteps * 2; i++) {
            int g = groundY(level, cx, cz);
            if (isWater(level, cx, g - 1, cz)) {
                floatAway(level, cx, g - 1, cz, color, r);
                return;
            }
            boolean moved = cx != x || cz != z;
            if (moved || !leaveStart) {
                if (trapped(level, cx, cz, g)) break;
                float gust = WindField.gust(cx, cz, time, SeasonClock.windX, SeasonClock.windZ, SeasonClock.storm);
                if (groundPush(level, cx, cz, g, s, gust) < thr) break; // a lull, or calm air in the lee
            }
            fx += dx * 0.7;
            fz += dz * 0.7;
            int nx = Mth.floor(fx), nz = Mth.floor(fz);
            if (nx == cx && nz == cz) continue;
            if (!level.hasChunk(nx >> 4, nz >> 4)) break;
            int rise = surfaceLayers(level, nx, nz) - surfaceLayers(level, cx, cz);
            if (rise >= 8) {
                // A curb, fence or wall: leaves pile against it, unless a strong gust hops them over a low step.
                boolean hop = rise <= 8 && s > 0.7f && r.nextFloat() < 0.25f;
                if (!hop) break;
            } else if (rise >= 4 && r.nextFloat() < 0.6f) {
                break; // a half-block lip catches some
            }
            cx = nx;
            cz = nz;
        }
        settle(level, cx, cz, color, r);
    }

    /** How hard the wind pushes on a leaf lying at ground level, after shelter. */
    private static float groundPush(ServerLevel level, int x, int z, int g, float s, float gust) {
        float push = s * gust * WindField.heightFactor(0);
        if (s > 0.05f && leeTop(level, x, z, SeasonClock.windX / s, SeasonClock.windZ / s, g) > g) push *= 0.25f;
        return push;
    }

    // ------------------------------------------------------------------ settling

    /** Lays a leaf down at x/z: on water it floats, on snow it's buried, steep piles slump. */
    static void settle(ServerLevel level, int x, int z, LeafColor color, RandomSource r) {
        for (int attempt = 0; attempt < 4; attempt++) {
            if (!level.hasChunk(x >> 4, z >> 4)) return;
            int g = groundY(level, x, z);
            if (isWater(level, x, g - 1, z)) {
                floatAway(level, x, g - 1, z, color, r);
                return;
            }
            // Angle of repose: a pile steeper than half a block per block slumps to its lowest neighbour.
            int here = surfaceLayers(level, x, z);
            int bestX = x, bestZ = z, best = here - 4;
            for (int i = 0; i < 4; i++) {
                int nx = x + (i == 0 ? 1 : i == 1 ? -1 : 0), nz = z + (i == 2 ? 1 : i == 3 ? -1 : 0);
                if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
                int sl = surfaceLayers(level, nx, nz);
                if (sl <= best) {
                    best = sl;
                    bestX = nx;
                    bestZ = nz;
                }
            }
            if (bestX != x || bestZ != z) {
                x = bestX;
                z = bestZ;
                continue;
            }
            if (addLayer(level, x, g, z, color)) {
                level.sendParticles(ModParticles.FALLING_LEAF, x + 0.5, g + 0.3, z + 0.5, 1, 0.3, 0.1, 0.3, 0);
            }
            return;
        }
    }

    /** Adds one layer of leaves to the column whose ground is at g. */
    private static boolean addLayer(ServerLevel level, int x, int g, int z, LeafColor color) {
        BlockPos pos = topPile(level, x, g, z);
        if (pos != null) {
            BlockState pile = level.getBlockState(pos);
            int layers = pile.getValue(LeafPileBlock.LAYERS);
            if (layers < 8) {
                level.setBlock(pos, pile.setValue(LeafPileBlock.LAYERS, layers + 1).setValue(LeafPileBlock.COLOR, color), Block.UPDATE_ALL);
                return true;
            }
            pos = pos.above();
            if (pos.getY() - g >= STACK_LIMIT_BLOCKS) return false;
        } else {
            pos = new BlockPos(x, g, z);
        }
        BlockState at = level.getBlockState(pos);
        // Running or shallow water shown as parts, or any water: a leaf on it is carried off, not piled.
        if (com.microparts.MicroBlocks.is(at) || !at.getFluidState().isEmpty()) return false;
        if (SnowColumn.isSnow(at) || LeafSpecies.isLeaves(at) || !SnowColumn.passable(at)) return false; // buried in snow, caught in a tree
        BlockState pile = ModBlocks.LEAF_PILE.defaultBlockState().setValue(LeafPileBlock.COLOR, color);
        if (!pile.canSurvive(level, pos)) return false;
        level.setBlock(pos, pile, Block.UPDATE_ALL);
        return true;
    }

    /** Kicked out of a pile by someone sprinting through it: lands one block on. */
    public static boolean scatterInto(ServerLevel level, BlockPos to, LeafColor color) {
        if (!level.hasChunk(to.getX() >> 4, to.getZ() >> 4)) return false;
        int g = groundY(level, to.getX(), to.getZ());
        if (Math.abs(g - to.getY()) > 1 || isWater(level, to.getX(), g - 1, to.getZ())) return false;
        return addLayer(level, to.getX(), g, to.getZ(), color);
    }

    // ------------------------------------------------------------------ water

    /**
     * A leaf on water drifts with the current and the wind until it washes up on a low
     * shore. On still lakes that's the downwind bank. If it never reaches one, it sinks.
     */
    private static void floatAway(ServerLevel level, int x, int wy, int z, LeafColor color, RandomSource r) {
        double fx = x + 0.5, fz = z + 0.5;
        int cx = x, cz = z;
        double jitter = 0;
        for (int i = 0; i < 64; i++) {
            BlockPos p = new BlockPos(cx, wy, cz);
            FluidState f = level.getFluidState(p);
            Vec3 flow = f.is(FluidTags.WATER) ? f.getFlow(level, p) : Vec3.ZERO;
            double vx = flow.x * 0.8 + SeasonClock.windX * 0.8;
            double vz = flow.z * 0.8 + SeasonClock.windZ * 0.8;
            double len = Math.sqrt(vx * vx + vz * vz);
            double ang = len < 0.05 ? r.nextFloat() * Mth.TWO_PI : Mth.atan2(vz, vx) + jitter + r.nextGaussian() * 0.35;
            double ox = fx, oz = fz;
            fx += Math.cos(ang) * 0.7;
            fz += Math.sin(ang) * 0.7;
            int nx = Mth.floor(fx), nz = Mth.floor(fz);
            if (nx == cx && nz == cz) continue;
            if (!level.hasChunk(nx >> 4, nz >> 4)) return;
            BlockPos np = new BlockPos(nx, wy, nz);
            if (level.getFluidState(np).is(FluidTags.WATER) && !level.getBlockState(np.above()).blocksMotion()) {
                cx = nx;
                cz = nz;
                continue;
            }
            int ng = groundY(level, nx, nz);
            if (ng <= wy + 2 && !isWater(level, nx, ng - 1, nz)) {
                addLayer(level, nx, ng, nz, color); // washed up on the shore
                return;
            }
            // Steep bank or ice: bounce off and try along it.
            fx = ox;
            fz = oz;
            jitter += (r.nextBoolean() ? 1 : -1) * 0.8;
        }
    }

    private static boolean isWater(ServerLevel level, int x, int y, int z) {
        return level.getFluidState(new BlockPos(x, y, z)).is(FluidTags.WATER);
    }

    // ------------------------------------------------------------------ terrain

    static int groundY(ServerLevel level, int x, int z) {
        return Terrain.groundY(level, x, z);
    }

    /** The topmost leaf pile stacked on the ground at g, or null. */
    private static BlockPos topPile(ServerLevel level, int x, int g, int z) {
        BlockPos pos = new BlockPos(x, g, z);
        if (!level.getBlockState(pos).is(ModBlocks.LEAF_PILE)) return null;
        while (level.getBlockState(pos.above()).is(ModBlocks.LEAF_PILE)) pos = pos.above();
        return pos;
    }

    /** Ground plus leaf piles, in layers (8 per block). */
    private static int surfaceLayers(ServerLevel level, int x, int z) {
        int g = groundY(level, x, z);
        int layers = g * 8;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, g, z);
        for (int i = 0; i < STACK_LIMIT_BLOCKS; i++) {
            BlockState s = level.getBlockState(m);
            if (!s.is(ModBlocks.LEAF_PILE)) break;
            layers += s.getValue(LeafPileBlock.LAYERS);
            m.move(0, 1, 0);
        }
        return layers;
    }

    /**
     * Top of the shelter over a column: the calm air behind a wall reaches about three times
     * the wall's height downwind. Like snow drifts, only wall-like obstacles (wide across the
     * wind) count, and a step of one block isn't enough. Returns a y no higher than g if
     * the column is exposed.
     */
    static int leeTop(ServerLevel level, int x, int z, double dx, double dz, int g) {
        return Terrain.scanUpwind(level, x, z, dx, dz, g, 2, 3, 8, (top, k) -> top);
    }

    /** Corners and hollows hold leaves whatever the wind does. */
    private static boolean trapped(ServerLevel level, int x, int z, int g) {
        boolean wallX = groundY(level, x + 1, z) > g || groundY(level, x - 1, z) > g;
        boolean wallZ = groundY(level, x, z + 1) > g || groundY(level, x, z - 1) > g;
        if (wallX && wallZ) return true; // inside corner
        int here = surfaceLayers(level, x, z);
        return surfaceLayers(level, x + 1, z) >= here + 4 && surfaceLayers(level, x - 1, z) >= here + 4
                && surfaceLayers(level, x, z + 1) >= here + 4 && surfaceLayers(level, x, z - 1) >= here + 4;
    }
}
