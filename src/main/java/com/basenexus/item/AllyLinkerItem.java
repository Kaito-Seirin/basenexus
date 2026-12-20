package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.UUID;

public class AllyLinkerItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
    public AllyLinkerItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof Player targetPlayer)) return InteractionResult.PASS;
        if (!player.level().isClientSide) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            tag.putUUID("LinkedPlayer", targetPlayer.getUUID());
            tag.putString("LinkedName", targetPlayer.getName().getString());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            player.displayClientMessage(Component.literal("§b[Линкер] §fВыбран игрок: §a" + targetPlayer.getName().getString() + " §7(ПКМ по Ядру чтобы добавить/убрать)"), true);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BaseCoreBlockEntity core = CoreRepairKitItem.resolveCore(level, ctx.getClickedPos());
        if (core == null) return InteractionResult.PASS;

        if (!level.isClientSide) {
            if (!core.isOwnerOrAlly(player.getUUID())) {
                player.displayClientMessage(Component.literal("§cНет прав доступа к этому Ядру!"), true);
                return InteractionResult.FAIL;
            }
            CompoundTag tag = ctx.getItemInHand().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tag.hasUUID("LinkedPlayer")) {
                UUID targetId = tag.getUUID("LinkedPlayer");
                String name = tag.getString("LinkedName");
                boolean added = core.toggleAlly(targetId);
                player.displayClientMessage(Component.literal(added
                        ? "§a[Линкер] Союзник добавлен: §f" + name
                        : "§e[Линкер] Союзник удалён: §f" + name), true);
            } else {
                player.displayClientMessage(Component.literal("§7Сначала кликните ПКМ по игроку, затем по Ядру."), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.contains("LinkedName")) {
            tooltip.add(Component.literal("Выбран: " + tag.getString("LinkedName")).withStyle(ChatFormatting.GREEN));
        } else {
            tooltip.add(Component.literal("ПКМ по игроку, затем по Ядру").withStyle(ChatFormatting.GRAY));
        }
    }
}
