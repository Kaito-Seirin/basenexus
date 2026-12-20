package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.NexusCapacitorBlockEntity;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.List;

/**
 * Single-use Emergency Spark Capacitor: injects 250,000 FE into targeted
 * BaseCore, PowerRelayPole, or NexusCapacitor.
 */
public class EmergencySparkCapacitorItem extends Item {
    public static final int INJECT_FE = 250_000;

    public EmergencySparkCapacitorItem() {
        super(new Properties().stacksTo(16).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        Player player = ctx.getPlayer();
        BlockPos pos = ctx.getClickedPos();
        BlockEntity be = sl.getBlockEntity(pos);
        if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            be = sl.getBlockEntity(dummy.getMasterPos());
            if (be != null) pos = be.getBlockPos();
        }

        int injected = 0;
        if (be instanceof BaseCoreBlockEntity core) {
            injected = core.receiveEnergy(INJECT_FE);
        } else if (be instanceof PowerRelayPoleBlockEntity || be instanceof NexusCapacitorBlockEntity) {
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
            if (es != null && es.canReceive()) {
                int remaining = INJECT_FE;
                for (int i = 0; i < 64 && remaining > 0; i++) {
                    int added = es.receiveEnergy(remaining, false);
                    if (added <= 0) break;
                    injected += added;
                    remaining -= added;
                }
            }
        } else {
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, ctx.getClickedFace());
            if (es != null && es.canReceive()) {
                injected = es.receiveEnergy(INJECT_FE, false);
            }
        }

        if (injected <= 0) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("message.basenexus.spark_capacitor.invalid"), true);
            }
            return InteractionResult.FAIL;
        }

        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D, 30, 0.5, 0.5, 0.5, 0.12);
        sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.6F);
        if (player != null) {
            player.displayClientMessage(Component.translatable("message.basenexus.spark_capacitor.injected", injected), true);
            if (!player.isCreative()) ctx.getItemInHand().shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.emergency_spark_capacitor"));
    }
}
