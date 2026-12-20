package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

public class CoreUpgraderItem extends Item {
    private final int targetTier;

    public CoreUpgraderItem(int targetTier) {
        super(new Properties().stacksTo(1));
        this.targetTier = Math.max(1, Math.min(BaseCoreBlockEntity.MAX_TIER, targetTier));
    }

    public int getTargetTier() {
        return targetTier;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BaseCoreBlockEntity core = CoreRepairKitItem.resolveCore(level, ctx.getClickedPos());
        if (core == null) return InteractionResult.PASS;

        if (!level.isClientSide) {
            if (core.tryUpgradeTo(targetTier, player)) {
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
        int sec = BaseCoreBlockEntity.getUpgradeDurationTicks(targetTier) / 20;
        tooltip.add(Component.literal("Улучшает Ядро с Tier " + (targetTier - 1) + " до Tier " + targetTier + " (" + sec + "с)").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.literal("Shift+ПКМ в Креативе — мгновенное завершение").withStyle(ChatFormatting.GRAY));
    }
}
