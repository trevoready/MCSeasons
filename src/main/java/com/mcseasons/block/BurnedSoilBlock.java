package com.mcseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ash-covered ground left behind by wildfire. It sprouts saplings on its own, saplings on it
 * grow several times faster (see SaplingBlockMixin), and it slowly turns back into grass.
 */
public class BurnedSoilBlock extends Block {
    public static final MapCodec<BurnedSoilBlock> CODEC = simpleCodec(BurnedSoilBlock::new);

    public BurnedSoilBlock(Properties props) { super(props); }

    @Override
    protected MapCodec<BurnedSoilBlock> codec() { return CODEC; }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos up = pos.above();
        if (!level.getBlockState(up).isAir() || level.getMaxLocalRawBrightness(up) < 9) return;
        int roll = random.nextInt(60);
        if (roll == 0) {
            float temp = level.getBiome(pos).value().getBaseTemperature();
            Block sapling = temp < 0.3f ? Blocks.SPRUCE_SAPLING
                    : (random.nextInt(3) == 0 ? Blocks.BIRCH_SAPLING : Blocks.OAK_SAPLING);
            level.setBlockAndUpdate(up, sapling.defaultBlockState());
        } else if (roll <= 2) {
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
        }
    }
}
