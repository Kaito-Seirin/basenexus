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
        tooltip.add(Component.literal("Чертёж для создания КПК (Nexus PDA)").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Невозможно скрафтить — ищите в разрушенных бункерах связи.").withStyle(ChatFormatting.GOLD));
    }
}
