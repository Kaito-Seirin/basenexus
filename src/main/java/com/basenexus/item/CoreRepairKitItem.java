package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.NexusDummyBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

public class CoreRepairKitItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
    public CoreRepairKitItem() {
        super(new Properties().stacksTo(1).durability(250));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BaseCoreBlockEntity core = resolveCore(level, ctx.getClickedPos());
        if (core == null) return InteractionResult.PASS;

        if (!level.isClientSide) {
            boolean repaired = core.repairByPlayer(player);
            if (repaired) {
                ctx.getItemInHand().hurtAndBreak(1, player, player.getEquipmentSlotForItem(ctx.getItemInHand()));
                player.getCooldowns().addCooldown(this, 8);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static BaseCoreBlockEntity resolveCore(Level level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof BaseCoreBlockEntity core) return core;
        if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            BlockEntity master = level.getBlockEntity(dummy.getMasterPos());
            if (master instanceof BaseCoreBlockEntity core) return core;
        }
        return null;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.repair_kit.use").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.translatable("tooltip.basenexus.repair_kit.coop").withStyle(ChatFormatting.AQUA));
    }
}
