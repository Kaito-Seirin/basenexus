package com.basenexus.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Архивный Дата-пад «Инициатива Нексус» (записи #0..#7 из заброшенных структур мира).
 * Использует клиентский callback (zero client imports!).
 */
public class LoreDataPadItem extends Item {
    public static final int MAX_ENTRIES = 8;
    private static IntConsumer clientOpenHandler = idx -> {};

    public LoreDataPadItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    public static void setClientOpenHandler(IntConsumer handler) {
        clientOpenHandler = handler != null ? handler : idx -> {};
    }

    public static int getEntryIndex(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd != null) {
            CompoundTag tag = cd.copyTag();
            if (tag.contains("LoreEntry")) {
                return Math.max(0, Math.min(MAX_ENTRIES - 1, tag.getInt("LoreEntry")));
            }
        }
        return 0;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        int idx = getEntryIndex(stack);
        if (level.isClientSide) {
            clientOpenHandler.accept(idx);
        } else if (player.isShiftKeyDown()) {
            // Allow cycling entries in creative/testing via Shift+RMB
            if (player.isCreative()) {
                int next = (idx + 1) % MAX_ENTRIES;
                CompoundTag tag = new CompoundTag();
                tag.putInt("LoreEntry", next);
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.9F, 1.0F);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5F, 1.15F);
                player.displayClientMessage(Component.literal("§b[Дата-пад] §fЗапись переключена на #" + next), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        int idx = getEntryIndex(stack);
        tooltip.add(Component.translatable("basenexus.lore." + idx + ".title").withStyle(net.minecraft.ChatFormatting.AQUA));
        tooltip.add(Component.literal("§7ПКМ — открыть расшифрованную запись архива Нексуса."));
    }
}
