package com.mcseasons.world;

import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Autumn leaf fall. Leaves ride the wind and pile up in the lee of walls. */
public final class LeafSystem {
    private LeafSystem() {}

    public static void process(ServerLevel level, int x, int z, RandomSource r) {
        float wind = SeasonClock.windStrength();
        Season season = SeasonClock.season();
        float drop = 0f;
        if (season == Season.AUTUMN) {
            drop = 0.02f + 0.3f * Mth.sin((float) (Math.PI * SeasonClock.seasonProgress()));
        } else if (SeasonClock.storm > 0.6f) {
            drop = 0.01f * SeasonClock.storm; // big storms rip leaves off any time of year
        }
        drop *= SeasonsConfig.get().leafRate * (0.6f + wind);

        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockPos topPos = new BlockPos(x, topY, z);
        BlockState top = level.getBlockState(topPos);
        if (top.getBlock() instanceof LeavesBlock && !top.getValue(LeavesBlock.PERSISTENT) && r.nextFloat() < drop) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, top),
                    x + 0.5, topY - 0.2, z + 0.5, 4, 0.4, 0.2, 0.4, 0.05);
            if (!WindTransport.budget()) return;
            if (!WindTransport.carry(level, x, z, WindTransport.Kind.LEAVES, r)) {
                // Calm air: leaves fall straight down under the tree.
                WindTransport.addLeafLayer(level, SnowColumn.of(level, x, z));
            }
            return;
        }

        // Existing piles in the open get blown along until they find shelter.
        if (wind > 0.3f && r.nextFloat() < (wind - 0.25f)) {
            SnowColumn c = SnowColumn.of(level, x, z);
            BlockState sup = level.getBlockState(c.support());
            if (c.depth() == 0 && sup.is(ModBlocks.LEAF_PILE)
                    && WindTransport.isExposed(level, x, z, c.support().getY()) && WindTransport.budget()) {
                int layers = sup.getValue(LeafPileBlock.LAYERS);
                if (layers <= 1) level.removeBlock(c.support(), false);
                else level.setBlock(c.support(), sup.setValue(LeafPileBlock.LAYERS, layers - 1), Block.UPDATE_ALL);
                WindTransport.carry(level, x, z, WindTransport.Kind.LEAVES, r);
            }
        }
    }
}
