package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.client.RtsBuilderCameraHandler;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/**
 * Пульт активации режима строителя RTS с видом сверху (как в Reign of Nether RTS).
 * ПКМ — переключить камеру RTS.
 * Shift + ПКМ по Ядру — привязать пульт к Ядру для очереди дронов-строителей.
 */
public class RtsBuilderToolItem extends Item {
    public RtsBuilderToolItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (player != null && player.isShiftKeyDown()) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof BaseCoreBlockEntity core) {
                if (!level.isClientSide) {
                    player.displayClientMessage(Component.literal(
                            "§b[RTS-Пульт] §aПривязан к Ядру §f(" + pos.toShortString()
                                    + ") | В очереди дронов: §e" + core.getDroneBuildQueue().size()
                    ), true);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return super.useOn(ctx);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            RtsBuilderCameraHandler.toggle(Minecraft.getInstance());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("ПКМ — режим вида сверху (RTS Builder)").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Shift + ПКМ по Ядру — привязка к дронам").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("Q/E — поворот, колёсико — зум, ESC — выход").withStyle(ChatFormatting.DARK_GRAY));
    }
}
