package com.mcseasons.block;

import com.mcseasons.SeasonsMod;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

public final class ModBlocks {
    private ModBlocks() {}

    public static final Block LEAF_PILE = register("leaf_pile", p -> new LeafPileBlock(p), BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_ORANGE)
            .strength(0.1f)
            .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.AZALEA_LEAVES)
            .noOcclusion()
            .ignitedByLava()
            .isViewBlocking((s, l, pos, box) -> false)
            .isSuffocating((s, l, pos) -> false)
            .pushReaction(PushReaction.POPPED)
            .randomTicks());

    public static final Block THIN_ICE = register("thin_ice", p -> new ThinIceBlock(p), BlockBehaviour.Properties.ofFullCopy(Blocks.ICE)
            .strength(0.2f));

    public static final Block BURNED_SOIL = register("burned_soil", p -> new BurnedSoilBlock(p), BlockBehaviour.Properties.ofFullCopy(Blocks.COARSE_DIRT)
            .mapColor(MapColor.COLOR_BLACK)
            .randomTicks());

    public static final Block ICICLE = register("icicle", p -> new IcicleBlock(p), BlockBehaviour.Properties.of()
            .mapColor(MapColor.ICE)
            .strength(0.2f)
            .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.GLASS)
            .noOcclusion()
            .noCollision()
            .dynamicShape()
            .offsetType(BlockBehaviour.OffsetType.XZ)
            .isViewBlocking((s, l, pos, box) -> false)
            .isSuffocating((s, l, pos) -> false)
            .pushReaction(PushReaction.POPPED)
            .randomTicks());

    /** What soaked wood turns into before it crumbles away. Weak, soft and crumbly. */
    public static final Block ROTTEN_WOOD = register("rotten_wood", p -> new Block(p), BlockBehaviour.Properties.of()
            .mapColor(MapColor.TERRACOTTA_BROWN)
            .strength(0.6f)
            .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.ROOTED_DIRT)
            .ignitedByLava());

    /** Pressure-treated lumber: soaked in preservative, it never rots. Greenish-brown like the real thing. */
    public static final Block TREATED_PLANKS = register("treated_planks", p -> new Block(p), BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PLANKS)
            .mapColor(MapColor.TERRACOTTA_GREEN));
    public static final Block TREATED_STAIRS = register("treated_stairs", p -> new net.minecraft.world.level.block.StairBlock(TREATED_PLANKS.defaultBlockState(), p), BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS));
    public static final Block TREATED_SLAB = register("treated_slab", p -> new net.minecraft.world.level.block.SlabBlock(p), BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS));
    public static final Block TREATED_FENCE = register("treated_fence", p -> new net.minecraft.world.level.block.FenceBlock(p), BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS));
    public static final Block TREATED_DOOR = register("treated_door", p -> new net.minecraft.world.level.block.DoorBlock(net.minecraft.world.level.block.state.properties.BlockSetType.DEFAULT_WOOD, p), BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_DOOR).mapColor(MapColor.TERRACOTTA_GREEN));
    public static final Block TREATED_TRAPDOOR = register("treated_trapdoor", p -> new net.minecraft.world.level.block.TrapDoorBlock(net.minecraft.world.level.block.state.properties.BlockSetType.DEFAULT_WOOD, p), BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_TRAPDOOR).mapColor(MapColor.TERRACOTTA_GREEN));
    public static final Block TREATED_FENCE_GATE = register("treated_fence_gate", p -> new net.minecraft.world.level.block.FenceGateBlock(net.minecraft.world.level.block.state.properties.WoodType.OAK, p), BlockBehaviour.Properties.ofFullCopy(TREATED_PLANKS));

    public static final Item LEAF_PILE_ITEM = item("leaf_pile", LEAF_PILE);
    public static final Item THIN_ICE_ITEM = item("thin_ice", THIN_ICE);
    public static final Item BURNED_SOIL_ITEM = item("burned_soil", BURNED_SOIL);
    public static final Item ICICLE_ITEM = item("icicle", ICICLE);
    public static final Item ROTTEN_WOOD_ITEM = item("rotten_wood", ROTTEN_WOOD);
    public static final Item TREATED_PLANKS_ITEM = item("treated_planks", TREATED_PLANKS);
    public static final Item TREATED_STAIRS_ITEM = item("treated_stairs", TREATED_STAIRS);
    public static final Item TREATED_SLAB_ITEM = item("treated_slab", TREATED_SLAB);
    public static final Item TREATED_FENCE_ITEM = item("treated_fence", TREATED_FENCE);
    public static final Item TREATED_DOOR_ITEM = Registry.register(BuiltInRegistries.ITEM, id("treated_door"),
            new net.minecraft.world.item.DoubleHighBlockItem(TREATED_DOOR, itemProps("treated_door")));
    public static final Item TREATED_TRAPDOOR_ITEM = item("treated_trapdoor", TREATED_TRAPDOOR);
    public static final Item TREATED_FENCE_GATE_ITEM = item("treated_fence_gate", TREATED_FENCE_GATE);

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(SeasonsMod.MOD_ID, name);
    }

    /** Blocks need their id in their properties before they are built. */
    private static Block register(String name, java.util.function.Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties props) {
        Block block = factory.apply(props.setId(ResourceKey.create(Registries.BLOCK, id(name))));
        return Registry.register(BuiltInRegistries.BLOCK, id(name), block);
    }

    private static Item.Properties itemProps(String name) {
        return new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id(name))).useBlockDescriptionPrefix();
    }

    private static Item item(String name, Block block) {
        return Registry.register(BuiltInRegistries.ITEM, id(name), new BlockItem(block, itemProps(name)));
    }

    public static void init() {
        FlammableBlockRegistry.getDefaultInstance().add(LEAF_PILE, 60, 100);
        FlammableBlockRegistry.getDefaultInstance().add(ROTTEN_WOOD, 5, 20);
        // Treated lumber still burns, but catches less readily than raw wood.
        for (Block b : new Block[]{TREATED_PLANKS, TREATED_STAIRS, TREATED_SLAB, TREATED_FENCE, TREATED_FENCE_GATE}) {
            FlammableBlockRegistry.getDefaultInstance().add(b, 3, 10);
        }
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.BUILDING_BLOCKS).register(e -> {
            e.accept(TREATED_PLANKS_ITEM);
            e.accept(TREATED_STAIRS_ITEM);
            e.accept(TREATED_SLAB_ITEM);
            e.accept(TREATED_FENCE_ITEM);
            e.accept(TREATED_FENCE_GATE_ITEM);
            e.accept(TREATED_DOOR_ITEM);
            e.accept(TREATED_TRAPDOOR_ITEM);
        });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.NATURAL_BLOCKS).register(e -> {
            e.accept(LEAF_PILE_ITEM);
            e.accept(THIN_ICE_ITEM);
            e.accept(BURNED_SOIL_ITEM);
            e.accept(ICICLE_ITEM);
            e.accept(ROTTEN_WOOD_ITEM);
        });
    }
}
