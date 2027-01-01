package com.basenexus.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public class PdaBlueprintItem extends Item {
    public PdaBlueprintItem() {
        super(new Properties().stacksTo(16));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.pda_bp.desc").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.basenexus.pda_bp.find").withStyle(ChatFormatting.GOLD));
    }
}
