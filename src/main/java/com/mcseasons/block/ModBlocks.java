package com.mcseasons.block;

import com.mcseasons.SeasonsMod;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

public final class ModBlocks {
    private ModBlocks() {}

    public static final Block LEAF_PILE = register("leaf_pile", new LeafPileBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_ORANGE)
            .strength(0.1f)
            .sound(SoundType.AZALEA_LEAVES)
            .noOcclusion()
            .ignitedByLava()
            .isViewBlocking((s, l, p) -> false)
            .isSuffocating((s, l, p) -> false)
            .pushReaction(PushReaction.DESTROY)
            .randomTicks()));

    public static final Block THIN_ICE = register("thin_ice", new ThinIceBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.ICE)
            .strength(0.2f)));

    public static final Block BURNED_SOIL = register("burned_soil", new BurnedSoilBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COARSE_DIRT)
            .mapColor(MapColor.COLOR_BLACK)
            .randomTicks()));

    public static final Block ICICLE = register("icicle", new IcicleBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.ICE)
            .strength(0.2f)
            .sound(SoundType.GLASS)
            .noOcclusion()
            .noCollission()
            .dynamicShape()
            .offsetType(BlockBehaviour.OffsetType.XZ)
            .isViewBlocking((s, l, p) -> false)
            .isSuffocating((s, l, p) -> false)
            .pushReaction(PushReaction.DESTROY)
            .randomTicks()));

    /** What soaked wood turns into before it crumbles away. Weak, soft and crumbly. */
    public static final Block ROTTEN_WOOD = register("rotten_wood", new Block(BlockBehaviour.Properties.of()
            .mapColor(MapColor.TERRACOTTA_BROWN)
            .strength(0.6f)
            .sound(SoundType.ROOTED_DIRT)
            .ignitedByLava()));

    /** Pressure-treated lumber: soaked in preservative, it never rots. Greenish-brown like the real thing. */
    public static final Block TREATED_PLANKS = register("treated_planks", new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PLANKS)
            .mapColor(MapColor.TERRACOTTA_GREEN)));
    public static final Block TREATED_STAIRS = register("treated_stairs",
            new net.minecraft.world.level.block.StairBlock(TREATED_PLANKS.defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS)));
    public static final Block TREATED_SLAB = register("treated_slab",
            new net.minecraft.world.level.block.SlabBlock(BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS)));
    public static final Block TREATED_FENCE = register("treated_fence",
            new net.minecraft.world.level.block.FenceBlock(BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS)));
    public static final Block TREATED_DOOR = register("treated_door", new net.minecraft.world.level.block.DoorBlock(
            net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
            BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_DOOR).mapColor(MapColor.TERRACOTTA_GREEN)));
    public static final Block TREATED_TRAPDOOR = register("treated_trapdoor", new net.minecraft.world.level.block.TrapDoorBlock(
            net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
            BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_TRAPDOOR).mapColor(MapColor.TERRACOTTA_GREEN)));
    public static final Block TREATED_FENCE_GATE = register("treated_fence_gate", new net.minecraft.world.level.block.FenceGateBlock(
            net.minecraft.world.level.block.state.properties.WoodType.OAK, BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS)));

    public static final Item LEAF_PILE_ITEM = item("leaf_pile", LEAF_PILE);
    public static final Item THIN_ICE_ITEM = item("thin_ice", THIN_ICE);
    public static final Item BURNED_SOIL_ITEM = item("burned_soil", BURNED_SOIL);
    public static final Item ICICLE_ITEM = item("icicle", ICICLE);
    public static final Item ROTTEN_WOOD_ITEM = item("rotten_wood", ROTTEN_WOOD);
    public static final Item TREATED_PLANKS_ITEM = item("treated_planks", TREATED_PLANKS);
    public static final Item TREATED_STAIRS_ITEM = item("treated_stairs", TREATED_STAIRS);
    public static final Item TREATED_SLAB_ITEM = item("treated_slab", TREATED_SLAB);
    public static final Item TREATED_FENCE_ITEM = item("treated_fence", TREATED_FENCE);
    public static final Item TREATED_DOOR_ITEM = Registry.register(BuiltInRegistries.ITEM,
            ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "treated_door"),
            new net.minecraft.world.item.DoubleHighBlockItem(TREATED_DOOR, new Item.Properties()));
    public static final Item TREATED_TRAPDOOR_ITEM = item("treated_trapdoor", TREATED_TRAPDOOR);
    public static final Item TREATED_FENCE_GATE_ITEM = item("treated_fence_gate", TREATED_FENCE_GATE);

    private static Block register(String name, Block block) {
        return Registry.register(BuiltInRegistries.BLOCK, ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, name), block);
    }

    private static Item item(String name, Block block) {
        return Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, name),
                new BlockItem(block, new Item.Properties()));
    }

    public static void init() {
        FlammableBlockRegistry.getDefaultInstance().add(LEAF_PILE, 60, 100);
        FlammableBlockRegistry.getDefaultInstance().add(ROTTEN_WOOD, 5, 20);
        // Treated lumber still burns, but catches less readily than raw wood.
        for (Block b : new Block[]{TREATED_PLANKS, TREATED_STAIRS, TREATED_SLAB, TREATED_FENCE, TREATED_FENCE_GATE}) {
            FlammableBlockRegistry.getDefaultInstance().add(b, 3, 10);
        }
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.BUILDING_BLOCKS).register(e -> {
            e.accept(TREATED_PLANKS_ITEM);
            e.accept(TREATED_STAIRS_ITEM);
            e.accept(TREATED_SLAB_ITEM);
            e.accept(TREATED_FENCE_ITEM);
            e.accept(TREATED_FENCE_GATE_ITEM);
            e.accept(TREATED_DOOR_ITEM);
            e.accept(TREATED_TRAPDOOR_ITEM);
        });
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.NATURAL_BLOCKS).register(e -> {
            e.accept(LEAF_PILE_ITEM);
            e.accept(THIN_ICE_ITEM);
            e.accept(BURNED_SOIL_ITEM);
            e.accept(ICICLE_ITEM);
            e.accept(ROTTEN_WOOD_ITEM);
        });
    }
}
