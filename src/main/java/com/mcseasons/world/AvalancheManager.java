package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.config.SeasonsConfig.DestructionMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * An avalanche is a moving front of snow with a speed. It speeds up down steep slopes, picks
 * up snow as it goes and runs out across flat ground until friction stops it. Trees brake it
 * (snow piles up behind them) and a forest stops it; it can't go through a trunk. It smashes
 * plants and weak blocks in its way, but hard blocks turn it aside, so stone walls, wedges and
 * snow-shed roofs over paths protect what is behind or under them. Where it stops, it dumps
 * everything it carried.
 */
public final class AvalancheManager {
    private AvalancheManager() {}

    private static final class Avalanche {
        final ServerLevel level;
        int x, z, mass, steps;
        /** Snow-level height it is flowing at (ground or roof under the snow). */
        int y;
        /** Snow surface (layers) where it arrived, before it scooped snow up: what it flows on. */
        int surf;
        float speed = 1f;
        Direction dir;

        Avalanche(ServerLevel level, int x, int z, int mass, Direction dir) {
            this.level = level;
            this.x = x;
            this.z = z;
            this.mass = mass;
            this.dir = dir;
            SnowColumn c = SnowColumn.of(level, x, z);
            this.y = c.baseY();
            this.surf = c.surface();
        }
    }

    private static final List<Avalanche> ACTIVE = new ArrayList<>();
    private static final int MAX_STEPS = 80;

    public static void clear() { ACTIVE.clear(); }

    public static int activeCount() { return ACTIVE.size(); }

    /** Starts an avalanche carrying {@code mass} layers (taken from wherever it broke loose). Returns false if it can't start. */
    public static boolean start(ServerLevel level, int x, int z, int mass, Direction dir) {
        if (!SeasonsConfig.get().avalanches || ACTIVE.size() >= SeasonsConfig.get().maxActiveAvalanches) return false;
        ACTIVE.add(new Avalanche(level, x, z, mass, dir));
        level.playSound(null, new BlockPos(x, SnowColumn.of(level, x, z).baseY(), z),
                SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 6f, 0.3f);
        return true;
    }

    public static void tick(long gameTime) {
        if (gameTime % 2 != 0) return;
        Iterator<Avalanche> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Avalanche a = it.next();
            if (!step(a)) {
                deposit(a);
                it.remove();
            }
        }
    }

    /** Returns false when the avalanche comes to rest. */
    private static boolean step(Avalanche a) {
        ServerLevel level = a.level;
        if (++a.steps > MAX_STEPS || !level.hasChunk(a.x >> 4, a.z >> 4)) return false;
        SnowColumn cur = columnBelow(level, a.x, a.z, a.y + 2);
        int probeY = cur.baseY() + 3; // the snow flows at its own level: anything built higher is in the way

        Direction[] options = {a.dir, a.dir.getClockWise(), a.dir.getCounterClockWise()};
        Direction bestDir = null;
        SnowColumn best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Direction d : options) {
            int nx = a.x + d.getStepX(), nz = a.z + d.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            SnowColumn n = columnBelow(level, nx, nz, probeY);
            if (n.surface() >= a.surf - 1 && d == a.dir) {
                // Something stands in the way at snow level: a wall, a house, a tree.
                if (smashThrough(level, a, nx, nz, cur.baseY())) n = columnBelow(level, nx, nz, probeY);
            }
            int drop = a.surf - n.surface();
            boolean downhill = drop > 1;
            boolean runout = drop >= 0 && a.speed > 0.35f; // a fast avalanche runs on across flat ground
            if (!downhill && !runout) continue;
            if (trunkAt(level, n)) continue; // can't go through a tree; may squeeze past it
            int score = drop * 4 + (d == a.dir ? 3 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = n;
                bestDir = d;
            }
        }
        if (best == null) return false; // nowhere lower to go, or boxed in by hard walls: it piles up here

        int drop = a.surf - best.surface();
        // Gravity down the slope against friction and drag: about 3.4 on a 1-in-2 slope, so a
        // big slide runs out 20-odd blocks across the flat at the bottom.
        a.speed = Math.min(5f, a.speed * 0.95f + drop / 8f * 0.4f - 0.03f);
        if (bestDir != a.dir) a.speed *= 0.8f; // deflected by a wall or ridge

        // Trees beside the path brake it, and snow piles up behind them.
        int trees = treesBeside(level, best, bestDir);
        if (trees > 0) {
            for (int i = 0; i < trees; i++) a.speed *= 0.55f;
            int dump = Math.min(a.mass, Math.max(1, a.mass * trees / 5));
            a.mass -= SnowSystem.spill(level, cur.x(), cur.z(), dump, bestDir, level.random);
        }
        if (a.speed < 0.15f || a.mass <= 0) return false;

        a.x = best.x();
        a.z = best.z();
        a.dir = bestDir;
        a.y = best.baseY();
        a.surf = best.surface();
        a.mass += best.removeLayers(level, 2); // entrains snow as it goes
        if (a.steps % 3 == 0 && a.mass > 2) { // leaves a trail behind
            a.mass -= SnowColumn.addLayers(level, cur.x(), cur.z(), 1);
        }
        impact(level, a, columnBelow(level, a.x, a.z, a.y + 2));
        return true;
    }

    /** Like {@link SnowColumn#of} but looking down from {@code startY}, ignoring anything higher (roofs of snow sheds stay "below"). */
    static SnowColumn columnBelow(ServerLevel level, int x, int z, int startY) {
        int y = Math.min(startY, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1);
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        BlockState s = level.getBlockState(m);
        while (y > minY && !SnowColumn.isSnow(s) && SnowColumn.passable(s)) {
            m.setY(--y);
            s = level.getBlockState(m);
        }
        int depth = 0, top = -1;
        if (SnowColumn.isSnow(s)) {
            top = y;
            while (y > minY && SnowColumn.isSnow(s)) {
                depth += SnowColumn.layersOf(s);
                m.setY(--y);
                s = level.getBlockState(m);
            }
        }
        return new SnowColumn(x, z, top, depth, new BlockPos(x, y, z), y + 1);
    }

    /**
     * The avalanche hits whatever stands at snow level in front of it. Plants always go; glass and
     * leaves go unless destruction is off; with FULL_COLLAPSE a big, fast avalanche flattens wood,
     * wool and other soft building blocks. Hard blocks (stone, bricks, deepslate, concrete, iron:
     * blast resistance 6 and up) never break: walls and snow sheds built from them turn it aside.
     * Returns true if it cleared the way.
     */
    private static boolean smashThrough(ServerLevel level, Avalanche a, int x, int z, int baseY) {
        DestructionMode mode = SeasonsConfig.get().snowDestruction;
        float force = a.mass * a.speed;
        boolean cleared = true;
        for (int y = 0; y < 3; y++) {
            BlockPos p = new BlockPos(x, baseY + y, z);
            BlockState s = level.getBlockState(p);
            if (SnowColumn.passable(s) || SnowColumn.isSnow(s) || !s.getFluidState().isEmpty()) continue;
            if (s.is(BlockTags.LOGS)) { cleared = false; continue; } // trees are handled separately
            if (canSmash(level, p, s, mode, force)) {
                level.destroyBlock(p, true);
                a.speed -= 0.04f * Math.max(0.5f, s.getBlock().getExplosionResistance());
            } else {
                cleared = false;
            }
        }
        return cleared;
    }

    private static boolean canSmash(ServerLevel level, BlockPos p, BlockState s, DestructionMode mode, float force) {
        if (level.getBlockEntity(p) != null || s.getDestroySpeed(level, p) < 0) return false;
        if (s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES)) return true;
        if (mode == DestructionMode.OFF) return false;
        float resistance = s.getBlock().getExplosionResistance();
        if (resistance >= HARD_RESISTANCE) return false;
        if (s.is(SeasonTags.SNOW_FRAGILE)) return true;
        return mode == DestructionMode.FULL_COLLAPSE && force > 6f + resistance * 8f;
    }

    /** Blast resistance from which blocks shrug off avalanches (stone, cobblestone, bricks, deepslate, iron). */
    private static final float HARD_RESISTANCE = 6f;

    private static boolean trunkAt(ServerLevel level, SnowColumn c) {
        for (int y = 0; y < 3; y++) {
            if (level.getBlockState(new BlockPos(c.x(), c.baseY() + y, c.z())).is(BlockTags.LOGS)) return true;
        }
        return false;
    }

    /** Tree trunks in the two columns either side of the path. */
    private static int treesBeside(ServerLevel level, SnowColumn c, Direction dir) {
        int n = 0;
        for (Direction side : new Direction[]{dir.getClockWise(), dir.getCounterClockWise()}) {
            for (int y = 0; y < 3; y++) {
                if (level.getBlockState(new BlockPos(c.x() + side.getStepX(), c.baseY() + y, c.z() + side.getStepZ())).is(BlockTags.LOGS)) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static void impact(ServerLevel level, Avalanche a, SnowColumn c) {
        int base = c.baseY();
        double cx = c.x() + 0.5, cz = c.z() + 0.5;
        DestructionMode mode = SeasonsConfig.get().snowDestruction;
        float force = a.mass * a.speed;

        for (int y = 0; y < 3; y++) {
            BlockPos p = new BlockPos(c.x(), base + y, c.z());
            BlockState s = level.getBlockState(p);
            if (s.isAir() || SnowColumn.isSnow(s) || !s.getFluidState().isEmpty()) continue;
            if (canSmash(level, p, s, mode, force)) level.destroyBlock(p, true);
        }

        // Only what is out in the open at snow level gets hit: under a snow shed roof you're safe.
        float dmg = Math.min(12f, 2f + a.mass * a.speed / 6f);
        double push = Math.min(1.6, 0.3 + a.mass * a.speed * 0.04);
        AABB box = new AABB(c.x() - 1, base, c.z() - 1, c.x() + 2, base + 3, c.z() + 2);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            e.hurt(level.damageSources().fallingBlock(null), dmg);
            e.push(a.dir.getStepX() * push, 0.35, a.dir.getStepZ() * push);
            e.hurtMarked = true;
        }

        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState()),
                cx, base + 0.8, cz, 25 + Math.min(60, a.mass), 1.2, 0.8, 1.2, 0.2);
        level.sendParticles(ParticleTypes.SNOWFLAKE, cx, base + 1.5, cz, 15, 1.5, 1.0, 1.5, 0.05);
        if (a.steps % 4 == 0) {
            level.playSound(null, new BlockPos(c.x(), base, c.z()), SoundEvents.POWDER_SNOW_BREAK, SoundSource.BLOCKS, 3f, 0.4f);
        }
    }

    /** Dump the carried snow where it stopped: it runs out into a cone at the snow's angle of repose. */
    private static void deposit(Avalanche a) {
        ServerLevel level = a.level;
        SnowSystem.spill(level, a.x, a.z, a.mass, a.dir, level.random);
        level.playSound(null, new BlockPos(a.x, SnowColumn.of(level, a.x, a.z).baseY(), a.z),
                SoundEvents.SNOW_PLACE, SoundSource.BLOCKS, 4f, 0.5f);
    }
}
