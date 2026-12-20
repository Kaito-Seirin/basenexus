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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Single-use Cryo Charge: immediately quenches 100% Core overheat/heat
 * and creates a 10s frost zone slowing nearby hostile mobs.
 */
public class CryoChargeItem extends Item {
    public CryoChargeItem() {
        super(new Properties().stacksTo(16).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel sl) {
            BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, player.blockPosition(), 24.0D);
            boolean quenched = false;
            if (core != null) {
                core.quenchAllOverheat();
                quenched = true;
            }

            AABB box = new AABB(player.blockPosition()).inflate(8.0D);
            for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, box)) {
                if (le == player) continue;
                if (ModIntegrations.isHostileThreat(le)) {
                    le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 3));
                    le.setTicksFrozen(200);
                }
            }

            sl.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 1.0D, player.getZ(), 70, 3.5, 1.5, 3.5, 0.08);
            double[] ringRadii = {2.5D, 5.0D, 8.0D};
            for (double r : ringRadii) {
                int count = (int) Math.round(r * 6.0D);
                for (int i = 0; i < count; i++) {
                    double angle = (i / (double) count) * Math.PI * 2.0D;
                    double px = player.getX() + Math.cos(angle) * r;
                    double pz = player.getZ() + Math.sin(angle) * r;
                    sl.sendParticles(ParticleTypes.SNOWFLAKE, px, player.getY() + 0.5D, pz, 1, 0.08, 0.15, 0.08, 0.04);
                }
            }
            sl.playSound(null, player.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 1.5F);
            sl.playSound(null, player.blockPosition(), SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0F, 1.0F);
            sl.playSound(null, player.blockPosition(), SoundEvents.POWDER_SNOW_BREAK, SoundSource.PLAYERS, 1.0F, 0.9F);
            player.displayClientMessage(Component.translatable(
                    quenched ? "message.basenexus.cryo_charge.quenched" : "message.basenexus.cryo_charge.frost"), true);
            player.getCooldowns().addCooldown(this, 20);
            if (!player.isCreative()) stack.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.cryo_charge"));
    }
}
