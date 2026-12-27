package com.basenexus.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Expands a T0 Create Kinetic Input (1x1x1) into the MK2 multiblock (3x2x1).
 * Interaction is handled by CreateKineticInputBlock.useItemOn to keep this item
 * free of direct Create imports.
 */
public class KineticInputUpgraderItem extends Item {
    public KineticInputUpgraderItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.kinetic_expander_card.line1").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.basenexus.kinetic_expander_card.line2").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.basenexus.kinetic_expander_card.line3").withStyle(ChatFormatting.DARK_GRAY));
    }
}
