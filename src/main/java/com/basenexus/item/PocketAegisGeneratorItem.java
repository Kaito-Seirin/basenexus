package com.basenexus.item;

import com.basenexus.event.TacticalArtifactsAndPhoenixHandler;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Pocket Aegis Generator (V15.1 3D GeoItem upgrade):
 * - Animations: {@code animation.pocket_aegis_generator.idle} and {@code animation.pocket_aegis_generator.deploy}.
 * - Deploys an instant 3.5m cyan panic bubble burst plus a 20s protective mini-dome via
 *   {@link TacticalArtifactsAndPhoenixHandler#spawnAegisDome}.
 *
 * <p>ZERO client imports — renderer is registered in {@code BaseNexusClient} via {@code PocketAegisGeneratorRenderer}.
 */
public class PocketAegisGeneratorItem extends Item implements GeoItem {
    public static final double PANIC_BUBBLE_RADIUS = 3.5D;
    public static final String ANIM_CONTROLLER = "pocket_aegis_ctrl";
    public static final String ANIM_TRIGGER_DEPLOY = "deploy";
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.pocket_aegis_generator.idle");
    private static final RawAnimation DEPLOY_ANIM = RawAnimation.begin().thenPlay("animation.pocket_aegis_generator.deploy");
    private static final DustParticleOptions CYAN_BUBBLE =
            new DustParticleOptions(new Vector3f(0.18F, 0.90F, 1.0F), 1.45F);

    @Nullable
    private static Runnable clientDeployAnimHook;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public PocketAegisGeneratorItem() {
        super(new Properties().stacksTo(16).rarity(Rarity.RARE));
        GeoItem.registerSyncedAnimatable(this);
    }

    public static void setClientDeployAnimHook(@Nullable Runnable hook) {
        clientDeployAnimHook = hook;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, ANIM_CONTROLLER, 2, state -> state.setAndContinue(IDLE_ANIM))
                .triggerableAnim(ANIM_TRIGGER_DEPLOY, DEPLOY_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            Runnable hook = clientDeployAnimHook;
            if (hook != null) hook.run();
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (level instanceof ServerLevel sl) {
            Vec3 center = player.position();
            triggerAnim(player, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_DEPLOY);
            spawnCyanPanicBubbleBurst(sl, center);
            TacticalArtifactsAndPhoenixHandler.spawnAegisDome(sl, center, 400); // 20s protective mini-dome
            sl.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.4F);
            sl.playSound(null, player.blockPosition(), SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.PLAYERS, 0.65F, 1.55F);
            player.displayClientMessage(Component.translatable("message.basenexus.pocket_aegis.deployed"), true);
            player.getCooldowns().addCooldown(this, 20);
            if (!player.isCreative()) stack.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    private static void spawnCyanPanicBubbleBurst(ServerLevel sl, Vec3 center) {
        double[] latitudes = {0.0D, 0.45D, 0.90D, 1.28D};
        int[] segments = {22, 18, 12, 8};
        for (int li = 0; li < latitudes.length; li++) {
            double lat = latitudes[li];
            double ringR = Math.cos(lat) * PANIC_BUBBLE_RADIUS;
            double py = center.y + 0.35D + Math.sin(lat) * PANIC_BUBBLE_RADIUS;
            int count = segments[li];
            for (int i = 0; i < count; i++) {
                double a = (i / (double) count) * Math.PI * 2.0D;
                double px = center.x + Math.cos(a) * ringR;
                double pz = center.z + Math.sin(a) * ringR;
                sl.sendParticles(CYAN_BUBBLE, px, py, pz, 1, 0.04D, 0.04D, 0.04D, 0.0D);
                if (li == 0 && (i & 1) == 0) {
                    sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, center.y + 0.25D, pz, 1, 0.02D, 0.08D, 0.02D, 0.01D);
                }
            }
        }
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y + 1.0D, center.z, 18, 0.6D, 0.5D, 0.6D, 0.14D);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.pocket_aegis_generator"));
    }
}
