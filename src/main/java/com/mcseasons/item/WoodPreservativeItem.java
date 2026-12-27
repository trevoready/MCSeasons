package com.mcseasons.item;

import com.mcseasons.SeasonTags;
import com.mcseasons.season.SeasonState;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Creosote-style wood preservative. Crafted into treated planks, or brushed straight onto wood
 * that's already built: one bottle soaks up to {@value #BLOCKS_PER_BOTTLE} connected wooden
 * blocks (any wood, stairs, fences, doors...), which then never rot. It can't save wood that
 * has already turned to rotten wood, but it stops rot that has started.
 */
public class WoodPreservativeItem extends Item {
    public static final int BLOCKS_PER_BOTTLE = 24;

    public WoodPreservativeItem(Properties props) { super(props); }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        BlockPos start = ctx.getClickedPos();
        var clicked = ctx.getLevel().getBlockState(start);
        if (!clicked.is(SeasonTags.ROTS) || clicked.is(SeasonTags.TREATED)) return InteractionResult.PASS;
        // Wood only rots in the overworld (where the seasons run): elsewhere there is nothing to treat.
        if (ctx.getLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        SeasonState st = SeasonState.get(level.getServer());
        if (st.treated.contains(start.asLong())) {
            if (ctx.getPlayer() != null) ctx.getPlayer().sendOverlayMessage(Component.translatable("item.mcseasons.wood_preservative.already"));
            return InteractionResult.FAIL;
        }
        // Soak the clicked block and the untreated wood joined to it, nearest first.
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        q.add(start);
        seen.add(start.asLong());
        int done = 0;
        while (!q.isEmpty() && done < BLOCKS_PER_BOTTLE) {
            BlockPos p = q.poll();
            st.treated.add(p.asLong());
            st.rot.remove(p.asLong());
            done++;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DYED_TERRACOTTA.brown().defaultBlockState()),
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.35, 0.35, 0.35, 0);
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (seen.add(n.asLong()) && !st.treated.contains(n.asLong()) && level.getBlockState(n).is(SeasonTags.ROTS)
                        && !level.getBlockState(n).is(SeasonTags.TREATED)) q.add(n);
            }
        }
        st.setDirty();
        level.playSound(null, start, com.mcseasons.ModSounds.HONEY_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 0.8f);
        Player player = ctx.getPlayer();
        if (player != null) {
            player.setItemInHand(ctx.getHand(), ItemUtils.createFilledResult(ctx.getItemInHand(), player, new ItemStack(Items.GLASS_BOTTLE)));
            player.sendOverlayMessage(Component.translatable("item.mcseasons.wood_preservative.treated", done));
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> lines, TooltipFlag flag) {
        lines.accept(Component.translatable("item.mcseasons.wood_preservative.tooltip").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
