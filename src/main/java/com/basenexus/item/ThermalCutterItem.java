package com.basenexus.item;

import com.basenexus.block.EnergyCableBlockEntity;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Thermal Cutter (#4):
 * - Right-click on an infected EnergyCableBlockEntity:
 *   - If de-energized (cable toggled off or Core INDUSTRY circuit off): safely burns away mycelium,
 *     restores 100% throughput, and drops a biomass/spore sample.
 *   - If still energized: triggers an electric arc-flash shock (damage, spark blast, knockback).
 */
public class ThermalCutterItem extends Item {
    public ThermalCutterItem() {
        super(new Properties().stacksTo(1).durability(250).rarity(Rarity.UNCOMMON));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;

        if (!(level.getBlockEntity(pos) instanceof EnergyCableBlockEntity cable)) {
            return InteractionResult.PASS;
        }

        if (!(level instanceof ServerLevel sl)) {
            return InteractionResult.sidedSuccess(true);
        }

        if (!cable.isMyceliumInfected()) {
            player.displayClientMessage(Component.translatable("message.basenexus.thermal_cutter.clean"), true);
            return InteractionResult.SUCCESS;
        }

        if (cable.isBranchDeenergized(sl)) {
            cable.setMyceliumInfected(false);
            sl.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 24, 0.3, 0.3, 0.3, 0.05);
            sl.sendParticles(ParticleTypes.LAVA, pos.getX() + 0.5D, pos.getY() + 0.55D, pos.getZ() + 0.5D, 8, 0.25, 0.25, 0.25, 0.04);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.55D, pos.getZ() + 0.5D, 16, 0.3, 0.3, 0.3, 0.08);
            sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 14, 0.2, 0.2, 0.2, 0.03);
            sl.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.PLAYERS, 0.95F, 1.15F);
            sl.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7F, 1.35F);

            ItemStack sample = createBiomassSample();
            ItemEntity drop = new ItemEntity(sl, pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D, sample);
            sl.addFreshEntity(drop);

            if (!player.isCreative()) {
                EquipmentSlot slot = ctx.getHand() == InteractionHand.OFF_HAND ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
                ctx.getItemInHand().hurtAndBreak(1, player, slot);
            }
            player.displayClientMessage(Component.translatable("message.basenexus.thermal_cutter.cleared"), true);
        } else {
            // Arc-flash shock!
            player.hurt(sl.damageSources().lightningBolt(), 7.0F);
            sl.explode(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 1.2F, Level.ExplosionInteraction.NONE);

            Vec3 delta = player.position().subtract(Vec3.atCenterOf(pos));
            if (delta.lengthSqr() < 0.01D) delta = new Vec3(0.0D, 0.3D, 1.0D);
            Vec3 kb = delta.normalize().scale(0.85D);
            player.push(kb.x, 0.45D, kb.z);
            player.hurtMarked = true;

            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 35, 0.6, 0.6, 0.6, 0.15);
            sl.sendParticles(ParticleTypes.FLASH, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 1, 0, 0, 0, 0);
            sl.playSound(null, pos, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.7F, 1.6F);

            player.displayClientMessage(Component.translatable("message.basenexus.thermal_cutter.arc_flash"), true);
            player.getCooldowns().addCooldown(this, 20);
        }

        return InteractionResult.SUCCESS;
    }

    private static ItemStack createBiomassSample() {
        if (ModIntegrations.hasSpore()) {
            for (String candidate : new String[]{"spore:mutated_fiber", "spore:biomass", "spore:living_core", "sporewithin:biomass"}) {
                ResourceLocation rl = ResourceLocation.tryParse(candidate);
                if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                    Item item = BuiltInRegistries.ITEM.get(rl);
                    if (item != Items.AIR) {
                        return new ItemStack(item, 1);
                    }
                }
            }
        }
        return new ItemStack(Items.BROWN_MUSHROOM, 1);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.thermal_cutter"));
        tooltip.add(Component.literal("§c⚠ ОПАСНО: §7резка кабеля под напряжением вызовет §cдуговой разряд §7(урон + отбрасывание)!"));
        tooltip.add(Component.literal("§7Сначала обесточьте ветку (§fShift+ПКМ §7по кабелю или контур Промзоны)."));
    }
}
