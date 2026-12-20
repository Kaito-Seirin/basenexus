package com.basenexus.item;

import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Cooperative hacking device used near an Infected Core's crimson shield
 * to breach a sector for 75 seconds while guardian mobs spawn to defend it.
 */
public class HackingDeviceItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public HackingDeviceItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 200; // 10 seconds max channel
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.consume(stack);
        }

        InfectedCoreBlockEntity core = InfectedCoreRegistry.findNearestInfectedCore(level, player.blockPosition(), 42.0D);
        if (core == null || !core.isShieldActive()) {
            player.displayClientMessage(Component.literal("§c[Устройство взлома]: §7Поблизости нет активного багрового щита."), true);
            return InteractionResultHolder.fail(stack);
        }

        double dist = player.position().distanceTo(core.getBlockPos().getCenter());
        double maxHackDist = core.getShieldRadius() + 10.0D;
        if (dist > maxHackDist) {
            player.displayClientMessage(Component.literal("§e[Устройство взлома]: §7Подойдите ближе к границе багрового щита!"), true);
            return InteractionResultHolder.fail(stack);
        }

        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide || !(living instanceof ServerPlayer player) || !(level instanceof ServerLevel sl)) {
            return;
        }
        InfectedCoreBlockEntity core = InfectedCoreRegistry.findNearestInfectedCore(sl, player.blockPosition(), 42.0D);
        if (core == null || !core.isShieldActive()) {
            player.stopUsingItem();
            return;
        }

        Vec3 cPos = core.getBlockPos().getCenter();
        double dist = player.position().distanceTo(cPos);
        if (dist > core.getShieldRadius() + 10.0D) {
            player.displayClientMessage(Component.literal("§c[Взлом прерван]: §7Вы вышли из радиуса щита!"), true);
            player.stopUsingItem();
            return;
        }

        float angle = (float) Math.atan2(player.getZ() - cPos.z, player.getX() - cPos.x);
        // Advance cooperative hack progress (+1 per tick; multiple players stack)
        core.addCooperativeHack(player, angle, 1);

        if (player.tickCount % 10 == 0) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    player.getX(), player.getY() + 1.2D, player.getZ(),
                    5, 0.3D, 0.3D, 0.3D, 0.04D);
            sl.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, 1.6F);
        }

        if (core.hasActiveBreach() && core.isInsideBreachSector(player.position())) {
            player.stopUsingItem();
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("§7Зажмите ПКМ у багрового щита Заражённого Ядра."));
        tooltip.add(Component.literal("§bКооперативный взлом (10с) прорывает сектор на 75с."));
    }
}
