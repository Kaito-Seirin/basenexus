package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Single-use EMP Disruptor: 8s stun + aggro-reset on nearby hostile mobs
 * + 6s micro-breach if used near a BaseCore shield.
 */
public class EmpDisruptorItem extends Item {
    public EmpDisruptorItem() {
        super(new Properties().stacksTo(16).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel sl) {
            AABB box = new AABB(player.blockPosition()).inflate(14.0D);
            int stunned = 0;
            for (Mob mob : sl.getEntitiesOfClass(Mob.class, box)) {
                if (!ModIntegrations.isHostileThreat(mob)) continue;
                mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 160, 10));
                mob.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 160, 5));
                mob.setTarget(null);
                mob.setAggressive(false);
                mob.getNavigation().stop();
                stunned++;
            }

            boolean breached = false;
            BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, player.blockPosition(), 68.0D);
            if (core != null && core.isShieldActive()) {
                double dist = Math.sqrt(core.getBlockPos().distSqr(player.blockPosition()));
                if (Math.abs(dist - core.getShieldRadius()) <= 8.0D || dist <= core.getShieldRadius() + 4.0D) {
                    core.triggerMicroBreach(120); // 6s micro-breach
                    breached = true;
                }
            }

            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.0D, player.getZ(), 45, 3.0, 1.5, 3.0, 0.2);
            sl.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.2F, 1.6F);
            player.displayClientMessage(Component.translatable(
                    breached ? "message.basenexus.emp_disruptor.breach" : "message.basenexus.emp_disruptor.used", stunned), true);
            player.getCooldowns().addCooldown(this, 20);
            if (!player.isCreative()) stack.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.emp_disruptor"));
    }
}
