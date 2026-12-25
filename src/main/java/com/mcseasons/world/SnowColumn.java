package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.block.LeafPileBlock;
import com.mcseasons.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Snapshot of one x/z column: how much snow sits on top and what holds it up.
 * Heights are measured in layers (8 per block) so piles can be compared exactly.
 */
public record SnowColumn(int x, int z, int topSnowY, int depth, BlockPos support, int baseY) {

    /** Most snow that builds up on the ground under a tree crown. */
    static final int CANOPY_GROUND_MAX = 8;

    /** Absolute snow surface height in layers. */
    public int surface() { return baseY * 8 + depth; }

    /** Block y where the next layer would go. */
    public int surfaceBlockY() { return topSnowY >= 0 ? topSnowY : baseY; }

    public static int layersOf(BlockState s) {
        if (s.is(Blocks.SNOW)) return s.getValue(SnowLayerBlock.LAYERS);
        if (s.is(Blocks.SNOW_BLOCK)) return 8;
        return 0;
    }

    public static boolean isSnow(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK);
    }

    /** Plants and air: things snow falls through or buries. */
    static boolean passable(BlockState s) {
        if (s.isAir()) return true;
        if (!s.getFluidState().isEmpty()) return false;
        return s.canBeReplaced() || s.is(SeasonTags.SNOW_BURIES) || s.is(SeasonTags.SNOW_COVERS);
    }

    public static SnowColumn of(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        BlockState s = level.getBlockState(m);
        while (y > minY && !isSnow(s) && passable(s)) {
            m.setY(--y);
            s = level.getBlockState(m);
        }
        int depth = 0;
        int top = -1;
        if (isSnow(s)) {
            top = y;
            while (y > minY && isSnow(s)) {
                depth += layersOf(s);
                m.setY(--y);
                s = level.getBlockState(m);
            }
        }
        return new SnowColumn(x, z, top, depth, new BlockPos(x, y, z), y + 1);
    }

    /** The snow column on the ground under a tree crown, looking down from {@code startY}; null if a trunk is in the way. */
    static SnowColumn beneathCanopy(ServerLevel level, int x, int z, int startY) {
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, startY, z);
        int y = startY;
        BlockState s = level.getBlockState(m);
        while (y > minY && !isSnow(s) && (passable(s) || s.is(BlockTags.LEAVES))) {
            m.setY(--y);
            s = level.getBlockState(m);
        }
        if (s.is(BlockTags.LOGS)) return null;
        int depth = 0, top = -1;
        if (isSnow(s)) {
            top = y;
            while (y > minY && isSnow(s)) {
                depth += layersOf(s);
                m.setY(--y);
                s = level.getBlockState(m);
            }
        }
        return new SnowColumn(x, z, top, depth, new BlockPos(x, y, z), y + 1);
    }

    /** Top of the solid obstacle in a column, ignoring leaves and any snow lying on it. */
    public static int obstacleTop(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (y > minY && isSnow(level.getBlockState(m))) m.setY(--y);
        return y + 1;
    }

    /** Adds one snow layer on top. Returns false if snow can't sit here. */
    public boolean addLayer(ServerLevel level) {
        BlockState under = level.getBlockState(support);
        if (under.is(BlockTags.LEAVES) && depth >= com.mcseasons.config.SeasonsConfig.get().canopySnowLayers) {
            // A tree crown holds only a little. Much of what it catches evaporates off the
            // branches; the rest drops through to the ground, which stays shallow under trees.
            if (level.random.nextFloat() < 0.6f) return true;
            SnowColumn ground = beneathCanopy(level, x, z, support.getY() - 1);
            return ground != null && ground.depth() < CANOPY_GROUND_MAX && ground.addLayer(level);
        }
        if (topSnowY < 0 && !under.getFluidState().isEmpty()) return true; // lands in water and melts
        if (Heat.at(level, this) >= 0.5f) return true; // slumps or drifts in next to a fire and melts
        if (topSnowY >= 0) {
            BlockPos top = new BlockPos(x, topSnowY, z);
            BlockState s = level.getBlockState(top);
            if (s.is(Blocks.SNOW) && s.getValue(SnowLayerBlock.LAYERS) < 8) {
                level.setBlock(top, s.setValue(SnowLayerBlock.LAYERS, s.getValue(SnowLayerBlock.LAYERS) + 1), Block.UPDATE_CLIENTS);
                return true;
            }
            BlockPos above = top.above();
            if (!passable(level.getBlockState(above))) return false;
            if (s.is(Blocks.SNOW)) level.setBlock(top, Blocks.SNOW_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(above, Blocks.SNOW.defaultBlockState(), Block.UPDATE_ALL);
            return true;
        }
        BlockState sup = level.getBlockState(support);
        if (sup.is(ModBlocks.LEAF_PILE)) { // leaves get buried
            int layers = Math.min(8, sup.getValue(LeafPileBlock.LAYERS) + 1);
            level.setBlock(support, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers), Block.UPDATE_ALL);
            return true;
        }
        BlockPos pos = new BlockPos(x, baseY, z);
        if (!passable(level.getBlockState(pos))) return false;
        BlockState snow = Blocks.SNOW.defaultBlockState();
        if (!snow.canSurvive(level, pos)) return false;
        BlockState was = level.getBlockState(pos);
        if (was.is(SeasonTags.SNOW_COVERS)) Rubble.coverPlant(level, x, z, was);
        level.setBlock(pos, snow, Block.UPDATE_ALL);
        return true;
    }

    /** Removes up to n layers from the top. Returns how many were removed. */
    public int removeLayers(ServerLevel level, int n) {
        int removed = 0;
        int y = topSnowY;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (n > 0 && y >= 0 && y > support.getY()) {
            m.setY(y);
            BlockState s = level.getBlockState(m);
            int k = layersOf(s);
            if (k == 0) break;
            if (k <= n) {
                level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                n -= k;
                removed += k;
            } else {
                level.setBlock(m, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, k - n), Block.UPDATE_CLIENTS);
                removed += n;
                n = 0;
            }
            y--;
        }
        return removed;
    }

    /**
     * The snow stacked from {@code fromY} upward lost what held it: it drops down the column
     * and lands as snow on whatever is below (falling-block entities would turn snow that lands
     * on a partial layer into dropped items). Anyone underneath gets buried in it. Returns the
     * layers that fell.
     */
    public static int dropStack(ServerLevel level, int x, int fromY, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, fromY, z);
        int layers = 0;
        int top = Math.min(level.getMaxBuildHeight() - 1, fromY + 64);
        while (m.getY() <= top) {
            int k = layersOf(level.getBlockState(m));
            if (k == 0) break;
            layers += k;
            level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            m.move(0, 1, 0);
        }
        if (layers == 0) return 0;
        int floor = AvalancheManager.columnBelow(level, x, z, fromY - 1).baseY();
        // Look down from the top of the gap it left: never onto a roof or ledge above it.
        int landed = addLayersBelow(level, x, z, m.getY() - 1, layers);
        var box = new net.minecraft.world.phys.AABB(x, floor, z, x + 1, fromY, z + 1);
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box)) {
            e.hurt(level.damageSources().fallingBlock(null), Math.min(6f, 0.5f + layers / 8f));
        }
        return landed;
    }

    /** Adds n layers to the column at x/z looking down from startY, ignoring anything above (a tunnel floor, a room). */
    static int addLayersBelow(ServerLevel level, int x, int z, int startY, int n) {
        int added = 0;
        for (int i = 0; i < n; i++) {
            if (!AvalancheManager.columnBelow(level, x, z, startY).addLayer(level)) break;
            added++;
        }
        return added;
    }

    /** Adds n layers to the column at x/z (re-reading it each time). Returns how many landed. */
    public static int addLayers(ServerLevel level, int x, int z, int n) {
        int added = 0;
        for (int i = 0; i < n; i++) {
            if (!of(level, x, z).addLayer(level)) break;
            added++;
        }
        return added;
    }
}
