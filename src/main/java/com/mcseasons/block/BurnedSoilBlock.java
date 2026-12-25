package com.mcseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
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

    /** A sapling or trunk within 3 blocks: there's no room for another tree. */
    private static boolean crowded(ServerLevel level, BlockPos at) {
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, 2, 3))) {
            BlockState s = level.getBlockState(p);
            if (s.is(BlockTags.SAPLINGS) || s.is(BlockTags.LOGS)) return true;
        }
        return false;
    }

    /** The tree that comes back first after a fire here: the biome's own, birch in temperate woods. */
    private static Block pioneer(ServerLevel level, BlockPos pos, RandomSource random) {
        Holder<Biome> b = level.getBiome(pos);
        if (b.is(BiomeTags.IS_SAVANNA)) return Blocks.ACACIA_SAPLING;
        if (b.is(BiomeTags.IS_JUNGLE)) return Blocks.JUNGLE_SAPLING;
        if (b.is(Biomes.CHERRY_GROVE)) return Blocks.CHERRY_SAPLING;
        if (b.is(BiomeTags.IS_TAIGA) || b.value().getBaseTemperature() < 0.3f) return Blocks.SPRUCE_SAPLING;
        if (b.is(Biomes.BIRCH_FOREST) || b.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) return Blocks.BIRCH_SAPLING;
        return random.nextInt(2) == 0 ? Blocks.BIRCH_SAPLING : Blocks.OAK_SAPLING;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos up = pos.above();
        if (!level.getBlockState(up).isAir() || level.getMaxLocalRawBrightness(up) < 9) return;
        int roll = random.nextInt(60);
        if (roll == 0) {
            if (crowded(level, up)) return; // seedlings in another's shade don't make it
            level.setBlockAndUpdate(up, pioneer(level, pos, random).defaultBlockState());
        } else if (roll <= 2) {
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
        }
    }
}
