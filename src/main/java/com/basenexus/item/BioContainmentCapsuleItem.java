package com.basenexus.item;

import com.basenexus.compat.ModIntegrations;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.Tags;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Био-контейнерная капсула для захвата ослабленных мутантов Spore (или враждебных мобов).
 * Хранит CapturedEntityType в DataComponents.CUSTOM_DATA.
 */
public class BioContainmentCapsuleItem extends Item {
    public static final String TAG_CAPTURED_TYPE = "CapturedEntityType";
    public static final String TAG_CAPTURED_NAME = "CapturedName";
    public static final String TAG_CAPTURED_IS_SPORE = "CapturedIsSpore";
    public static final String TAG_CAPTURED_MAX_HP = "CapturedMaxHp";

    private static final float CAPTURE_HP_RATIO = 0.35F;

    public BioContainmentCapsuleItem(Properties props) {
        super(props);
    }

    public static boolean hasCapturedEntity(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return false;
        CompoundTag tag = cd.copyTag();
        return tag.contains(TAG_CAPTURED_TYPE) && !tag.getString(TAG_CAPTURED_TYPE).isEmpty();
    }

    @Nullable
    public static String getCapturedEntityType(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return null;
        String s = cd.copyTag().getString(TAG_CAPTURED_TYPE);
        return s.isEmpty() ? null : s;
    }

    public static String getCapturedName(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return "";
        return cd.copyTag().getString(TAG_CAPTURED_NAME);
    }

    public static boolean isCapturedSpore(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd != null && cd.copyTag().getBoolean(TAG_CAPTURED_IS_SPORE);
    }

    public static void setCapturedEntity(ItemStack stack, String entityTypeId, String displayName, boolean isSpore, float maxHp) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putString(TAG_CAPTURED_TYPE, entityTypeId);
        tag.putString(TAG_CAPTURED_NAME, displayName);
        tag.putBoolean(TAG_CAPTURED_IS_SPORE, isSpore);
        tag.putFloat(TAG_CAPTURED_MAX_HP, maxHp);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static void clearCapturedEntity(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.remove(TAG_CAPTURED_TYPE);
        tag.remove(TAG_CAPTURED_NAME);
        tag.remove(TAG_CAPTURED_IS_SPORE);
        tag.remove(TAG_CAPTURED_MAX_HP);
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player.level() instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }

        if (hasCapturedEntity(stack)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.capsule.already_full").withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.FAIL;
        }

        boolean isSpore = ModIntegrations.isSporeEntity(target);
        boolean isHostile = ModIntegrations.isHostileThreat(target);
        if (!isSpore && !isHostile) {
            sp.displayClientMessage(Component.translatable("message.basenexus.capsule.invalid_target").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        if (target.getType().is(Tags.EntityTypes.BOSSES) || target instanceof Player) {
            sp.displayClientMessage(Component.translatable("message.basenexus.capsule.boss_immune").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        float maxHp = Math.max(1.0F, target.getMaxHealth());
        float threshold = Math.max(8.0F, maxHp * CAPTURE_HP_RATIO);
        if (!sp.isCreative() && target.getHealth() > threshold) {
            sp.displayClientMessage(Component.translatable("message.basenexus.capsule.too_healthy",
                    Math.round(target.getHealth()), Math.round(threshold)).withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.FAIL;
        }

        ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
        if (typeId == null) return InteractionResult.FAIL;

        String name = target.getName().getString();
        ItemStack filled = stack.copyWithCount(1);
        setCapturedEntity(filled, typeId.toString(), name, isSpore, maxHp);

        if (stack.getCount() > 1) {
            stack.shrink(1);
            if (!sp.getInventory().add(filled)) {
                sp.drop(filled, false);
            }
        } else {
            sp.setItemInHand(hand, filled);
        }

        sl.sendParticles(ParticleTypes.PORTAL, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                24, 0.4, 0.5, 0.4, 0.12);
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                10, 0.3, 0.3, 0.3, 0.05);
        sl.playSound(null, target.blockPosition(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.9F, 1.3F);
        sl.playSound(null, target.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.6F, 1.6F);

        target.discard();
        sp.displayClientMessage(Component.translatable("message.basenexus.capsule.captured", name).withStyle(ChatFormatting.GREEN), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide) {
            if (hasCapturedEntity(stack)) {
                player.displayClientMessage(Component.translatable("tooltip.basenexus.capsule.insert_hint"), true);
            } else {
                player.displayClientMessage(Component.literal(
                        "§e[Капсула / Capsule]: §7Ослабьте мутанта Spore до §cHP <= 35%§7 и нажмите §bПКМ§7 капсулой по нему! §8(Weaken Spore mutant to <=35% HP, then RMB)"), true);
            }
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return hasCapturedEntity(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tip, TooltipFlag flag) {
        if (hasCapturedEntity(stack)) {
            String name = getCapturedName(stack);
            String type = getCapturedEntityType(stack);
            boolean spore = isCapturedSpore(stack);
            tip.add(Component.translatable("tooltip.basenexus.capsule.specimen", name)
                    .withStyle(spore ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA));
            if (type != null) {
                tip.add(Component.literal("ID: " + type).withStyle(ChatFormatting.DARK_GRAY));
            }
            tip.add(Component.translatable("tooltip.basenexus.capsule.insert_hint").withStyle(ChatFormatting.GRAY));
        } else {
            tip.add(Component.translatable("tooltip.basenexus.capsule.empty").withStyle(ChatFormatting.GRAY));
            tip.add(Component.literal("§e1. §7Ослабьте мутанта Spore до §cHP <= 35% §8(Weaken to <= 35% HP)"));
            tip.add(Component.literal("§b2. §7ПКМ капсулой по мобу -> ПКМ по Живому Виварию §8(RMB mob -> RMB Vivarium)"));
        }
    }
}
