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
        boolean cold = biome.coldEnoughToSnow(at, level.getSeaLevel());
        // In spring the thaw climbs the mountain: above the snowline it's still winter.
        float altitudeMelt = SeasonClock.meltFactor(at.getY());
        boolean frozen = cold;
        float heat = Heat.at(level, c);
        // Heat coming up through the roof or the ground: a warm room below, a copper path, lava.
        float warmBelow = Thermal.warmthBelow(level, c, at);
        boolean torchy = heat >= 0.25f || warmBelow > 0f; // close enough to heat that snow won't settle
        float wind = SeasonClock.windStrength();

        if (c.depth() > 0 && SnowColumn.passable(level.getBlockState(c.support()))) {
            // Snow left hanging over a gap (something below it was taken away): it drops down.
            int n = c.removeLayers(level, c.depth());
            SnowColumn.addLayers(level, x, z, n);
            return;
        }
        if (c.depth() == 0) {
            Rubble.emerge(level, x, z); // avalanche debris left behind as the snow melted
            SeasonState st = SeasonState.get(level.getServer());
            if (st.packed.remove(BlockPos.asLong(x, 0, z)) != st.packed.defaultReturnValue()) st.setDirty(); // dug or blown away
        }
        if (r.nextInt(3) == 0) Icicles.columnTick(level, c, r, frozen); // icicles under this ledge grow or melt
        if (c.depth() > 0) {
            if (heat > 0f && r.nextFloat() < heat * 1.2f) {
                // The closer to the heat, the faster it goes. Snow melted right by a fire steams
                // off and soaks in rather than running off, so it doesn't flood out the torch.
                c.removeLayers(level, Math.max(1, Math.round(heat * 4f)));
                return;
            }
            if (warmBelow > 0f && r.nextFloat() < Math.min(0.9f, warmBelow / 6f)) {
                // Melts from underneath: a heated house sheds its roof snow as meltwater.
                melt(level, c, 1, r);
                return;
            }
            // Degree-day melt: the further above freezing, the faster. Sunshine adds its own heat,
            // enough to soften snow on a bright day just below freezing; rain on snow speeds it up.
            float excess = com.mcseasons.season.Climate.now(biome, at) - com.mcseasons.season.Climate.FREEZE;
            boolean sun = excess > -0.08f && SunUtil.isSunlit(level, at);
            // Above freezing it melts at any height: the air is what decides, and it is already
            // colder up a mountain, so the peaks keep their snow longer on their own. The spring
            // snowline only holds back melting by sunshine alone in below-freezing air.
            float warm = Math.max(0f, excess) / 0.3f * (level.isRaining() ? 1.5f : 1f);
            float energy = warm + (sun ? 0.8f * (excess > 0f ? 1f : altitudeMelt) : 0f);
            if (energy > 0f) {
                float chance = Math.min(0.95f, 0.25f * energy);
                if (r.nextFloat() < chance) melt(level, c, chance > 0.6f && r.nextInt(2) == 0 ? 2 : 1, r);
                if (excess > 0f) return;
            }
            if (cfg.snowSettling && c.depth() > 8) {
                // Deep snow packs down under its own weight: the deeper, the faster it settles,
                // so the pack levels off at a couple of blocks instead of growing without end.
                // The air goes, the water stays: it comes out when the pack melts.
                float k = (c.depth() - 8) / 20f;
                if (r.nextFloat() < k * k) {
                    if (c.removeLayers(level, 1) > 0) {
                        SeasonState st = SeasonState.get(level.getServer());
                        st.packed.addTo(BlockPos.asLong(x, 0, z), 1f);
                        st.setDirty();
                    }
                    return;
                }
            }
            if (cfg.windDrifts && SnowDrift.scour(level, c, r)) return;
            if (r.nextInt(3) == 0) trySlide(level, c, r, 0);
        }

        boolean snowing = level.isRaining() && cold && biome.hasPrecipitation() && level.canSeeSky(at);
        if (snowing && !torchy && cfg.snowAccumulation) {
            float chance = 0.3f * cfg.snowRate * (WeatherController.isBlizzard(level) ? 3f : 1f);
            if (r.nextFloat() >= chance) return;
            if (cfg.windDrifts && wind > 0.1f && WindTransport.budget()) {
                SnowDrift.snowfall(level, x, z, r); // comes down at a slant and drifts
                return;
            }
            if (c.depth() < cfg.maxSnowDepthLayers && c.addLayer(level)) {
                SnowColumn after = SnowColumn.of(level, x, z);
                StructureLoad.check(level, after);
                trySlide(level, after, r, 0);
            }
        }
    }

    /** A storm's extra pass over a column: only the wind's work (stripping and drifting). */
    public static void windOnly(ServerLevel level, int x, int z, RandomSource r) {
        if (!level.hasChunk(x >> 4, z >> 4)) return;
        SnowColumn c = SnowColumn.of(level, x, z);
        if (c.depth() > 0) SnowDrift.scour(level, c, r);
    }

    /** Melt from the top. Every layer becomes meltwater that runs off downhill (see Runoff). */
    static void melt(ServerLevel level, SnowColumn c, int layers, RandomSource r) {
        BlockPos top = new BlockPos(c.x(), c.topSnowY(), c.z());
        BlockState s = level.getBlockState(top);
        SeasonState st = SeasonState.get(level.getServer());
        // With runoff on, meltwater finds hollows by itself (Runoff); this shortcut is for runoff off.
        if (!SeasonsConfig.get().meltRunoff && s.is(Blocks.SNOW_BLOCK) && SeasonsConfig.get().waterEnabled() && enclosed(level, top)
                && st.flooded.size() < SeasonsConfig.get().maxFloodBlocks) {
            level.setBlockAndUpdate(top, Blocks.WATER.defaultBlockState());
            st.flooded.add(top.asLong());
            WeatherController.addMeltwater(level.getServer(), 8);
            return;
        }
        int removed = c.removeLayers(level, layers);
        // Packed snow holds more water per layer: its share of the squeezed-out layers melts too.
        long col = BlockPos.asLong(c.x(), 0, c.z());
        float extra = st.packed.get(col);
        int bonus = 0;
        if (extra > 0f && removed > 0) {
            float share = removed >= c.depth() ? extra : extra * removed / c.depth();
            bonus = (int) share + (r.nextFloat() < share - (int) share ? 1 : 0);
            if (removed >= c.depth() || extra - share < 0.5f) st.packed.remove(col);
            else st.packed.put(col, extra - share);
            st.setDirty();
        }
        Runoff.add(level, c.x(), c.z(), removed + bonus); // the meltwater runs off downhill
        if (removed >= c.depth()) {
            Rubble.emerge(level, c.x(), c.z());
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
     * Snow slides where the slope is steeper than its angle of repose (see {@link #repose}): 45
     * degrees for cold powder, about 30 for wet snow. Over an edge, flat roofs and ledges hold a
     * cornice; steep (stair) roofs dump everything. Returns how many layers moved.
     */
    public static int trySlide(ServerLevel level, SnowColumn c, RandomSource r, int depth) {
        if (c.depth() <= 0 || depth > 3) return 0;
        SeasonsConfig cfg = SeasonsConfig.get();
        BlockState support = level.getBlockState(c.support());
        boolean steep = support.getBlock() instanceof StairBlock;

        Direction best = null;
        SnowColumn bestN = null;
        int bestAmt = 0;
        int start = r.nextInt(4);
        SnowColumn[] around = new SnowColumn[4];
        int openSides = 0;
        for (int i = 0; i < 4; i++) {
            Direction d = Direction.from2DDataValue(i);
            int nx = c.x() + d.getStepX(), nz = c.z() + d.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            around[i] = SnowColumn.of(level, nx, nz);
            if (c.baseY() - around[i].baseY() > 0) openSides++;
        }
        // A ledge or roof edge holds a cornice, but a post, a wall top or a ridge end with
        // drops on several sides can only keep a thin cap: the rest falls off.
        int repose = repose(level, c);
        int hold = openSides >= 3 ? Math.min(2, cfg.corniceLayers) : openSides == 2 ? Math.min(4, cfg.corniceLayers) : cfg.corniceLayers;
        for (int i = 0; i < 4; i++) {
            Direction d = Direction.from2DDataValue((start + i) & 3);
            SnowColumn n = around[(start + i) & 3];
            if (n == null) continue;
            int diff = c.surface() - n.surface();
            int drop = c.baseY() - n.baseY();
            // Snow only moves where the slope is steeper than it can stand at. A stair roof is
            // slick and pitched: it sheds anything more than a light dusting.
            int limit = steep ? 2 : repose;
            if (diff <= limit) continue;
            int amt = 0;
            if (drop <= 0) {
                amt = (diff - limit + 1) / 2; // just enough to bring the slope back to the angle of repose
            } else if (steep) {
                amt = c.depth();
            } else if (c.depth() > hold) {
                amt = c.depth() - hold;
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
        int drop = c.baseY() - bestN.baseY();
        boolean avalanche = drop > 0 && !steep && removed >= cfg.avalancheTriggerLayers
                && support.is(SeasonTags.AVALANCHE_TERRAIN) && cfg.avalanches;
        if (avalanche && AvalancheManager.start(level, bestN.x(), bestN.z(), removed, best)) {
            return removed; // the avalanche carries the snow and dumps it where it stops
        }
        if (drop >= 2) {
            // Falling off a ledge: the snow runs down the pile below instead of stacking on one column.
            int landed = spill(level, bestN.x(), bestN.z(), removed, best, r);
            if (landed < removed) SnowColumn.addLayers(level, c.x(), c.z(), removed - landed);
            if (landed > 0 && steep) level.playSound(null, bestN.support(), com.mcseasons.ModSounds.SNOW_BREAK, SoundSource.BLOCKS, 1.2f, 0.7f);
            return landed;
        }
        int landed = SnowColumn.addLayers(level, bestN.x(), bestN.z(), removed);
        if (landed < removed) {
            // Couldn't land (fence, water...): put the rest back.
            SnowColumn.addLayers(level, c.x(), c.z(), removed - landed);
        }
        if (drop > 0 && landed > 0 && steep) {
            level.playSound(null, bestN.support(), com.mcseasons.ModSounds.SNOW_BREAK, SoundSource.BLOCKS, 1.2f, 0.7f);
        }
        // Small cascades: the pile we landed on may now be too tall as well.
        SnowColumn after = SnowColumn.of(level, bestN.x(), bestN.z());
        StructureLoad.check(level, after);
        if (depth < 3) landed += trySlide(level, after, r, depth + 1);
        return landed;
    }

    /**
     * Snow pouring off a ledge or cliff. Each couple of layers runs down the pile at the foot,
     * always to the lowest neighbour, until the slope is gentle enough to hold it
     * (the angle of repose, see {@link #repose}), so the foot of a cliff builds a cone. It keeps
     * a little momentum in the direction it fell. Returns how many layers landed.
     */
    /**
     * Angle of repose, in layers of height per block: cold powder holds 45 degrees
     * ({@code slideDifferenceLayers}), wet snow near melting slumps to about 30
     * ({@code wetSlideDifferenceLayers}).
     */
    static int repose(ServerLevel level, SnowColumn c) {
        SeasonsConfig cfg = SeasonsConfig.get();
        float wet = SnowDrift.wetness(level, new BlockPos(c.x(), c.surfaceBlockY(), c.z()));
        int dry = Math.max(1, cfg.slideDifferenceLayers);
        int soggy = Math.max(1, cfg.wetSlideDifferenceLayers);
        return Math.max(1, Math.round(dry + (soggy - dry) * wet));
    }

    static int spill(ServerLevel level, int x, int z, int layers, Direction dir, RandomSource r) {
        int repose = repose(level, SnowColumn.of(level, x, z));
        int cap = SeasonsConfig.get().maxSnowDepthLayers * 2;
        int landed = 0;
        while (layers > 0) {
            // Big dumps run down in bigger parcels (up to a block): fewer walks, same cone, and the
            // slide rule trims any lump left on top.
            int parcel = Math.min(layers, Math.max(2, Math.min(8, layers / 16)));
            layers -= parcel;
            SnowColumn cur = SnowColumn.of(level, x, z);
            for (int step = 0; step < 24; step++) {
                SnowColumn next = null;
                int bestScore = Integer.MIN_VALUE;
                int start = r.nextInt(4);
                for (int i = 0; i < 4; i++) {
                    Direction d = Direction.from2DDataValue((start + i) & 3);
                    int nx = cur.x() + d.getStepX(), nz = cur.z() + d.getStepZ();
                    if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
                    SnowColumn n = SnowColumn.of(level, nx, nz);
                    int diff = cur.surface() - n.surface();
                    boolean tooSteep = diff > repose || (diff >= 1 && cur.depth() >= cap);
                    if (!tooSteep) continue;
                    int score = diff + (d == dir ? 1 : 0);
                    if (score > bestScore) {
                        bestScore = score;
                        next = n;
                    }
                }
                if (next == null) break;
                cur = next;
            }
            int got = SnowColumn.addLayers(level, cur.x(), cur.z(), parcel);
            if (got > 0) StructureLoad.check(level, SnowColumn.of(level, cur.x(), cur.z()));
            landed += got;
            if (got < parcel) break; // couldn't land (water, fence...): the caller puts the rest back
        }
        return landed;
    }
}
