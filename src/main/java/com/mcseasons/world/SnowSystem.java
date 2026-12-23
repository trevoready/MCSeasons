package com.mcseasons.world;

import com.mcseasons.ModParticles;
import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Snow that settles in layers, melts by sunlight (shade keeps it), is stopped by torches,
 * slides when a pile is taller than its neighbour, and loads roofs.
 */
public final class SnowSystem {
    private SnowSystem() {}

    public static void process(ServerLevel level, int x, int z, RandomSource r) {
        SeasonsConfig cfg = SeasonsConfig.get();
        SnowColumn c = SnowColumn.of(level, x, z);
        BlockPos at = new BlockPos(x, c.surfaceBlockY() + (c.depth() > 0 ? 1 : 0), z);
        Biome biome = level.getBiome(at).value();
        boolean cold = biome.coldEnoughToSnow(at);
        boolean torchy = level.getBrightness(LightLayer.BLOCK, at) >= cfg.torchMeltLight
                || level.getBrightness(LightLayer.BLOCK, new BlockPos(x, c.surfaceBlockY(), z)) >= cfg.torchMeltLight;
        float wind = SeasonClock.windStrength();

        if (c.depth() > 0) {
            if (torchy && r.nextFloat() < 0.5f) {
                melt(level, c, 1, r);
                return;
            }
            if (!cold) {
                boolean sun = SunUtil.isSunlit(level, at);
                float chance = sun ? 0.6f : (level.isDay() ? 0.04f : 0.012f);
                if (level.isRaining()) chance += 0.15f;
                if (r.nextFloat() < chance) melt(level, c, sun && r.nextInt(3) == 0 ? 2 : 1, r);
                return;
            }
            if (cfg.windDrifts && wind > 0.45f && r.nextFloat() < (wind - 0.4f) * 0.8f
                    && WindTransport.isExposed(level, x, z, c.surfaceBlockY()) && WindTransport.budget()) {
                if (c.removeLayers(level, 1) > 0) {
                    level.sendParticles(ModParticles.BLOWING_SNOW, x + 0.5, c.surfaceBlockY() + 0.2, z + 0.5, 6, 0.4, 0.05, 0.4, 0);
                    WindTransport.carry(level, x, z, WindTransport.Kind.SNOW, r);
                }
                return;
            }
            if (r.nextInt(3) == 0) trySlide(level, c, r, 0);
        }

        boolean snowing = level.isRaining() && cold && biome.hasPrecipitation() && level.canSeeSky(at);
        if (snowing && !torchy && cfg.snowAccumulation) {
            float chance = 0.3f * cfg.snowRate * (WeatherController.isBlizzard(level) ? 3f : 1f);
            if (r.nextFloat() >= chance) return;
            if (cfg.windDrifts && wind > 0.35f && r.nextFloat() < wind * 0.6f && WindTransport.budget()) {
                WindTransport.carry(level, x, z, WindTransport.Kind.SNOW, r);
                return;
            }
            if (c.depth() < cfg.maxSnowDepthLayers && c.addLayer(level)) {
                SnowColumn after = SnowColumn.of(level, x, z);
                StructureLoad.check(level, after);
                trySlide(level, after, r, 0);
            }
        }
    }

    /** Melt from the top. Every layer becomes water; a melting block in a hollow becomes a pond. */
    static void melt(ServerLevel level, SnowColumn c, int layers, RandomSource r) {
        BlockPos top = new BlockPos(c.x(), c.topSnowY(), c.z());
        BlockState s = level.getBlockState(top);
        SeasonState st = SeasonState.get(level.getServer());
        if (s.is(Blocks.SNOW_BLOCK) && SeasonsConfig.get().waterEnabled() && enclosed(level, top)
                && st.flooded.size() < SeasonsConfig.get().maxFloodBlocks) {
            level.setBlockAndUpdate(top, Blocks.WATER.defaultBlockState());
            st.flooded.add(top.asLong());
            WeatherController.addMeltwater(level.getServer(), 8);
            return;
        }
        int removed = c.removeLayers(level, layers);
        WeatherController.addMeltwater(level.getServer(), removed);
        if (removed >= c.depth()) {
            // Ground is bare again: buried grass can grow back.
            BlockState sup = level.getBlockState(c.support());
            BlockPos above = c.support().above();
            if (sup.is(Blocks.GRASS_BLOCK) && level.getBlockState(above).isAir() && r.nextFloat() < 0.2f) {
                level.setBlockAndUpdate(above, Blocks.SHORT_GRASS.defaultBlockState());
            }
        }
    }

    private static boolean enclosed(ServerLevel level, BlockPos pos) {
        BlockState below = level.getBlockState(pos.below());
        if (!(below.isSolid() || below.is(Blocks.WATER))) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = level.getBlockState(pos.relative(d));
            if (n.isAir() || n.canBeReplaced() && !n.is(Blocks.WATER) && !SnowColumn.isSnow(n)) return false;
        }
        return true;
    }

    /**
     * Avalanche rule: a pile {@code slideDifferenceLayers} taller than its neighbour slides onto it.
     * Over an edge, flat roofs and ledges hold a cornice; steep (stair) roofs dump everything.
     */
    /** Returns how many layers moved. */
    public static int trySlide(ServerLevel level, SnowColumn c, RandomSource r, int depth) {
        if (c.depth() <= 0 || depth > 3) return 0;
        SeasonsConfig cfg = SeasonsConfig.get();
        BlockState support = level.getBlockState(c.support());
        boolean steep = support.getBlock() instanceof StairBlock;

        Direction best = null;
        SnowColumn bestN = null;
        int bestAmt = 0;
        int start = r.nextInt(4);
        for (int i = 0; i < 4; i++) {
            Direction d = Direction.from2DDataValue((start + i) & 3);
            int nx = c.x() + d.getStepX(), nz = c.z() + d.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            SnowColumn n = SnowColumn.of(level, nx, nz);
            int diff = c.surface() - n.surface();
            int drop = c.baseY() - n.baseY();
            // Snow only ever moves downhill: the neighbour's surface must be lower.
            if (diff < cfg.slideDifferenceLayers) continue;
            int amt = 0;
            if (drop <= 0) {
                amt = diff / 2;
            } else if (steep) {
                amt = c.depth();
            } else if (c.depth() > cfg.corniceLayers) {
                amt = c.depth() - cfg.corniceLayers;
            }
            // Never move more than half the difference, or the piles would just swap heights.
            amt = Math.min(amt, Math.max(1, diff / 2));
            amt = Math.min(amt, Math.min(c.depth(), 8));
            if (amt > bestAmt) {
                bestAmt = amt;
                best = d;
                bestN = n;
            }
        }
        if (best == null) return 0;

        int removed = c.removeLayers(level, bestAmt);
        if (removed <= 0) return 0;
        int landed = SnowColumn.addLayers(level, bestN.x(), bestN.z(), removed);
        if (landed < removed) {
            // Couldn't land (fence, water...): put the rest back.
            SnowColumn.addLayers(level, c.x(), c.z(), removed - landed);
        }
        int drop = c.baseY() - bestN.baseY();
        if (drop > 0 && landed > 0) {
            if (steep) {
                level.playSound(null, bestN.support(), SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 1.2f, 0.7f);
            } else if (landed >= cfg.avalancheTriggerLayers && support.is(SeasonTags.AVALANCHE_TERRAIN) && cfg.avalanches) {
                AvalancheManager.start(level, bestN.x(), bestN.z(), landed, best);
                return landed;
            }
        }
        // Small cascades: the pile we landed on may now be too tall as well.
        SnowColumn after = SnowColumn.of(level, bestN.x(), bestN.z());
        StructureLoad.check(level, after);
        if (depth < 3) landed += trySlide(level, after, r, depth + 1);
        return landed;
    }
}
