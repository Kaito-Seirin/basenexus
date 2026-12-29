package com.basenexus.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

/**
 * Interactive server-safe field log datapad (ZERO client imports!).
 * Right-click plays back DataComponents.CUSTOM_NAME + DataComponents.LORE lines
 * with a crisp audio chime, working for logs #01..#06 and future entries alike.
 */
public class EncryptedLogDatapadItem extends Item {
    public EncryptedLogDatapadItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            sl.playSound(null, sp.blockPosition(),
                    SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.75F, 1.35F);

            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore == null || lore.lines().isEmpty()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.datapad.empty")
                        .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), false);
            } else {
                Component title = stack.has(DataComponents.CUSTOM_NAME)
                        ? stack.get(DataComponents.CUSTOM_NAME)
                        : stack.getHoverName();
                sp.displayClientMessage(
                        Component.literal("[LOG] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                                .append(title.copy().withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD)),
                        false);
                for (Component line : lore.lines()) {
                    sp.displayClientMessage(line.copy().withStyle(ChatFormatting.GRAY), false);
                }
            }
            sp.getCooldowns().addCooldown(this, 10);
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }
}
