package com.mcseasons.item;

import com.mcseasons.SeasonsMod;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wood treatment: tap a living tree with a glass bottle for resin (sap), cook it up with coal
 * into wood preservative (creosote), then soak planks in it at the crafting table, or brush it
 * onto wood already built. Treated wood never rots.
 */
public final class ModItems {
    private ModItems() {}

    public static final Item TREE_SAP = register("tree_sap", p -> new Item(p), new Item.Properties().stacksTo(16));
    public static final Item WOOD_PRESERVATIVE = register("wood_preservative", p -> new WoodPreservativeItem(p), new Item.Properties().stacksTo(16).craftRemainder(Items.GLASS_BOTTLE));

    private static Item register(String name, java.util.function.Function<Item.Properties, Item> factory, Item.Properties props) {
        Identifier id = Identifier.fromNamespaceAndPath(SeasonsMod.MOD_ID, name);
        return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(props.setId(ResourceKey.create(Registries.ITEM, id))));
    }

    public static void init() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.INGREDIENTS).register(e -> {
            e.accept(TREE_SAP);
            e.accept(WOOD_PRESERVATIVE);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            ItemStack held = player.getItemInHand(hand);
            if (!held.is(Items.GLASS_BOTTLE) || player.isSpectator()) return InteractionResult.PASS;
            BlockState s = level.getBlockState(hit.getBlockPos());
            if (!tappable(s) || !com.mcseasons.world.WoodRot.livingTree(level, hit.getBlockPos())) return InteractionResult.PASS;
            if (!level.isClientSide()) {
                // Conifers run with resin; broadleaf trees only give a little at a time.
                boolean resinous = s.is(net.minecraft.tags.BlockItemTags.SPRUCE_LOGS.block()) || s.is(BlockTags.JUNGLE_LOGS) || s.is(Blocks.CHERRY_LOG);
                if (resinous || level.getRandom().nextInt(3) == 0) {
                    player.setItemInHand(hand, ItemUtils.createFilledResult(held, player, new ItemStack(TREE_SAP)));
                    level.playSound(null, hit.getBlockPos(), SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1f, 0.7f);
                } else {
                    level.playSound(null, hit.getBlockPos(), SoundEvents.BEEHIVE_DRIP, SoundSource.BLOCKS, 1f, 1f);
                }
            }
            return InteractionResult.SUCCESS;
        });
    }

    /** Bark-covered logs of trees that burn (not stripped, not nether stems). */
    private static boolean tappable(BlockState s) {
        if (!s.is(net.minecraft.tags.BlockItemTags.LOGS_THAT_BURN.block())) return false;
        String path = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        return !path.startsWith("stripped_");
    }
}
