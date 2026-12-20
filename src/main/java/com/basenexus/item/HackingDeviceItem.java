package com.basenexus.item;

import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Bio-Firewall hacking device used near an Infected Core's crimson shield.
 * Opens the interactive 4-node HackingScreen minigame while Spore guardians spawn around the player,
 * breaching a small crawl-hole portal for 75 seconds upon completion.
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
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResultHolder.fail(stack);
        }

        InfectedCoreBlockEntity core = InfectedCoreRegistry.findNearestInfectedCore(sl, sp.blockPosition(), 48.0D);
        if (core == null || !core.isShieldActive()) {
            sp.displayClientMessage(Component.literal("§c[Устройство взлома]: §7Поблизости нет активного багрового щита."), true);
            return InteractionResultHolder.fail(stack);
        }

        Vec3 cPos = core.getBlockPos().getCenter();
        double dist = sp.position().distanceTo(cPos);
        double maxHackDist = core.getShieldRadius() + 10.0D;
        if (dist > maxHackDist) {
            sp.displayClientMessage(Component.literal("§e[Устройство взлома]: §7Подойдите ближе к границе багрового щита!"), true);
            return InteractionResultHolder.fail(stack);
        }

        float angle = (float) Math.atan2(sp.getZ() - cPos.z, sp.getX() - cPos.x);
        core.onHackSessionStarted(sp);
        sl.playSound(null, sp.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8F, 1.35F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, sp.getX(), sp.getY() + 1.0D, sp.getZ(), 16, 0.4D, 0.5D, 0.4D, 0.06D);
        PacketDistributor.sendToPlayer(sp, new NexusPackets.OpenHackingScreenPayload(core.getBlockPos(), core.getTier(), angle));
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.basenexus.hacking_device.tip1"));
        tooltip.add(Component.translatable("item.basenexus.hacking_device.tip2"));
    }
}
