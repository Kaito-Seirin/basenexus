package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.NexusAiMemoryData;
import com.basenexus.block.NexusDummyBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Protocol "Phoenix" Core Memory Seed:
 * - Used on an operational Core (T1+ or any Core with AI memory): packs Core Tier + AI Memory recipes,
 *   triggers tactical Phoenix detonation scorching mycelium in 128-block radius (256 blocks/tick).
 * - Carrier suffers heavy movement/weapon restriction while carrying a populated seed.
 * - Used on a new T0 Core: restores Core Tier & AI Memory recipes.
 */
public class CoreMemorySeedItem extends Item {
    private static final String TAG_POPULATED = "PhoenixPopulated";
    private static final String TAG_TIER = "CoreTier";
    private static final String TAG_RECIPES = "AiRecipes";

    public CoreMemorySeedItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC));
    }

    public static boolean isPopulated(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd != null && cd.copyTag().getBoolean(TAG_POPULATED);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return isPopulated(stack);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide || !(entity instanceof Player player) || player.isCreative()) return;
        if (!isPopulated(stack)) return;

        // Carrier debuff: heavy movement & weapon restriction
        if (player.tickCount % 20 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 2, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 2, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 40, 1, false, true));
        }
        if (player.tickCount % 80 == 0) {
            player.displayClientMessage(Component.translatable("message.basenexus.phoenix.carrier_warning"), true);
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;

        BlockPos pos = ctx.getClickedPos();
        BlockEntity be = sl.getBlockEntity(pos);
        if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            be = sl.getBlockEntity(dummy.getMasterPos());
        }
        if (!(be instanceof BaseCoreBlockEntity core)) {
            return InteractionResult.PASS;
        }
        if (!core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.translatable("message.basenexus.no_core_access"), true);
            return InteractionResult.FAIL;
        }

        ItemStack stack = ctx.getItemInHand();
        if (!isPopulated(stack)) {
            // Pack Core Tier + AI Memory and trigger Tactical Phoenix Detonation
            if (core.isInoperable()) {
                player.displayClientMessage(Component.translatable("message.basenexus.phoenix.core_inoperable"), true);
                return InteractionResult.FAIL;
            }
            List<String> recipes = NexusAiMemoryData.get(sl).getUnlockedList(core.getCoreId());
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(TAG_POPULATED, true);
            tag.putInt(TAG_TIER, core.getTier());
            ListTag list = new ListTag();
            for (String id : recipes) {
                list.add(StringTag.valueOf(id));
            }
            tag.put(TAG_RECIPES, list);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

            core.triggerPhoenixDetonation(sl, player);
            sl.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.2F);
            sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 24, 0.6, 0.7, 0.6, 0.06);
            sl.sendParticles(ParticleTypes.PORTAL, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 32, 0.6, 0.7, 0.6, 0.15);
            player.displayClientMessage(Component.translatable("message.basenexus.phoenix.packed", core.getTier(), recipes.size()), false);
            return InteractionResult.CONSUME;
        } else {
            // Restore onto a new T0 Core
            if (core.getTier() != 0) {
                player.displayClientMessage(Component.translatable("message.basenexus.phoenix.need_t0"), true);
                return InteractionResult.FAIL;
            }
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            CompoundTag tag = cd != null ? cd.copyTag() : new CompoundTag();
            int savedTier = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, tag.getInt(TAG_TIER)));
            List<String> recipes = new ArrayList<>();
            ListTag list = tag.getList(TAG_RECIPES, Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                recipes.add(list.getString(i));
            }

            BaseCoreBlockEntity restoredCore = core.restoreFromPhoenixSeed(sl, savedTier, player);
            if (restoredCore != null && !recipes.isEmpty()) {
                NexusAiMemoryData.get(sl).unlockAll(restoredCore.getCoreId(), recipes);
            }
            sl.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 0.9F);
            sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 30, 0.7, 0.8, 0.7, 0.08);
            sl.sendParticles(ParticleTypes.PORTAL, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 40, 0.7, 0.8, 0.7, 0.2);
            if (!player.isCreative()) {
                stack.shrink(1);
            } else {
                stack.remove(DataComponents.CUSTOM_DATA);
            }
            player.displayClientMessage(Component.translatable("message.basenexus.phoenix.restored", savedTier, recipes.size()), false);
            return InteractionResult.CONSUME;
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        if (isPopulated(stack)) {
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            CompoundTag tag = cd != null ? cd.copyTag() : new CompoundTag();
            int t = tag.getInt(TAG_TIER);
            int count = tag.getList(TAG_RECIPES, Tag.TAG_STRING).size();
            tooltip.add(Component.translatable("tooltip.basenexus.core_memory_seed.populated", t, count));
        } else {
            tooltip.add(Component.translatable("tooltip.basenexus.core_memory_seed.empty"));
        }
    }
}
