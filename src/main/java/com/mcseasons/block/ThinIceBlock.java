package com.mcseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Fresh ice that forms from the shore inward. It thickens over cold nights (AGE 0-3), faster
 * the harder the frost, and becomes vanilla ice: a boat highway after a few nights of normal
 * winter cold, a day or two in a deep freeze. Sprinting on young ice cracks it.
 */
public class ThinIceBlock extends IceBlock {
    public static final MapCodec<ThinIceBlock> CODEC = simpleCodec(ThinIceBlock::new);
    public static final IntegerProperty AGE = BlockStateProperties.AGE_3;

    public ThinIceBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(AGE, 0));
    }

    @Override
    public MapCodec<ThinIceBlock> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AGE);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean cold = level.getBiome(pos).value().coldEnoughToSnow(pos);
        if (!cold || com.mcseasons.world.Heat.atPoint(level, pos.above()) >= 0.5f) {
            int age = state.getValue(AGE);
            if (age == 0 || random.nextInt(3) == 0) {
                level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
            } else {
                level.setBlockAndUpdate(pos, state.setValue(AGE, age - 1));
            }
            return;
        }
        int age = state.getValue(AGE);
        // Ice grows with the cold below freezing: slowly on a mild winter day, faster on a hard night.
        var biome = level.getBiome(pos).value();
        float frost = com.mcseasons.season.Climate.FREEZE - com.mcseasons.season.Climate.now(biome, pos);
        if (random.nextFloat() < Math.min(0.5f, frost * 0.4f)) {
            if (age < 3) level.setBlockAndUpdate(pos, state.setValue(AGE, age + 1));
            else level.setBlockAndUpdate(pos, Blocks.ICE.defaultBlockState());
        }
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!level.isClientSide && entity.isSprinting()) {
            int age = state.getValue(AGE);
            float breakChance = age <= 1 ? 1f : (age == 2 ? 0.15f : 0.05f);
            if (level.random.nextFloat() < breakChance) crack((ServerLevel) level, pos, state);
        }
        super.stepOn(level, pos, state, entity);
    }

    public static void crack(ServerLevel level, BlockPos pos, BlockState state) {
        level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.0f, 0.6f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 30, 0.5, 0.1, 0.5, 0.1);
        level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
    }
}
