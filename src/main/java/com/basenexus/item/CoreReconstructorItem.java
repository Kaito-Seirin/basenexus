package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Реконструктор Ядра: запускает Нанит-волну реконструкции (очищает лаву/огонь в R=6,
 * строит платформу 5x5 из камня и железа) и восстанавливает УНИЧТОЖЕННОЕ (DESTROYED) Ядро
 * в рабочее состояние OPERATIONAL (T0, 25% HP, 15% щита, с сохранением памяти ИИ).
 */
public class CoreReconstructorItem extends Item {
    public CoreReconstructorItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BaseCoreBlockEntity core = CoreRepairKitItem.resolveCore(level, ctx.getClickedPos());
        if (core == null) return InteractionResult.PASS;

        if (!level.isClientSide) {
            if (core.reconstructByPlayer(player)) {
                if (!player.isCreative()) {
                    ctx.getItemInHand().shrink(1);
                }
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("ПКМ по УНИЧТОЖЕННОМУ Ядру (DESTROYED):").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.literal("Нанит-волна: убирает лаву/огонь (R=6) и строит платформу 5x5").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.literal("Восстанавливает Ядро на T0 (OPERATIONAL, 25% HP, память сохранена)").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Одноразовый предмет реконструкции").withStyle(ChatFormatting.GRAY));
    }
}
