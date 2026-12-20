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

        float progress = Math.min(1.0F, core.getHackProgress() / (float) InfectedCoreBlockEntity.HACK_TARGET_TICKS);

        if (player.tickCount % 2 == 0) {
            Vec3 start = player.position().add(0.0D, 1.15D, 0.0D);
            Vec3 dirToCore = cPos.subtract(start);
            double len = dirToCore.length();
            if (len > 0.1D) {
                Vec3 unit = dirToCore.scale(1.0D / len);
                Vec3 shieldWall = len > core.getShieldRadius()
                        ? cPos.subtract(unit.scale(core.getShieldRadius()))
                        : cPos;
                for (int i = 1; i <= 5; i++) {
                    Vec3 pt = start.lerp(shieldWall, i / 5.0D);
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                            pt.x, pt.y, pt.z,
                            1, 0.05D, 0.05D, 0.05D, 0.01D);
                }
                sl.sendParticles(ParticleTypes.END_ROD,
                        shieldWall.x, shieldWall.y, shieldWall.z,
                        2, 0.15D, 0.15D, 0.15D, 0.02D);
            }
        }

        if (player.tickCount % 6 == 0) {
            float pitch = 0.75F + progress * 1.15F;
            sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.55F, pitch);
        }
        if (player.tickCount % 20 == 0) {
            sl.playSound(null, player.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.5F, 0.8F + progress * 0.8F);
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
