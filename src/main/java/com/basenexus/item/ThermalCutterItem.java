package com.basenexus.item;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.EnergyCableBlockEntity;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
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
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Thermal Cutter (V15.1 3D GeoItem upgrade):
 * - Animations: {@code animation.thermal_cutter.idle} and {@code animation.thermal_cutter.cut}.
 * - Zero durability cost inside an active Sector-01 prologue or when cutting welded bulkhead bolts.
 * - Right-click on an infected {@link EnergyCableBlockEntity}:
 *   - De-energized: safely burns away mycelium, restores throughput, drops a biomass sample.
 *   - Energized: electric arc-flash shock (damage, spark blast, knockback).
 *
 * <p>ZERO client imports — renderer is registered in {@code BaseNexusClient} via {@code ThermalCutterRenderer}.
 */
public class ThermalCutterItem extends Item implements GeoItem {
    public static final String ANIM_CONTROLLER = "thermal_cutter_ctrl";
    public static final String ANIM_TRIGGER_CUT = "cut";
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.thermal_cutter.idle");
    private static final RawAnimation CUT_ANIM = RawAnimation.begin().thenPlay("animation.thermal_cutter.cut");
    private static final ResourceLocation CUTTER_WELD_ID =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "cutter_weld");

    @Nullable
    private static Runnable clientCutAnimHook;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public ThermalCutterItem() {
        super(new Properties().stacksTo(1).durability(250).rarity(Rarity.UNCOMMON));
        GeoItem.registerSyncedAnimatable(this);
    }

    public static void setClientCutAnimHook(@Nullable Runnable hook) {
        clientCutAnimHook = hook;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, ANIM_CONTROLLER, 3, state -> state.setAndContinue(IDLE_ANIM))
                .triggerableAnim(ANIM_TRIGGER_CUT, CUT_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        ItemStack stack = ctx.getItemInHand();

        if (level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof EnergyCableBlockEntity) {
                emitClientCutHint();
                return InteractionResult.sidedSuccess(true);
            }
            return InteractionResult.PASS;
        }

        if (!(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }

        boolean prologueContext = PrologueSavedData.isPrologueActive(sl)
                || PrologueSavedData.isInsideActiveSector01(sl, pos)
                || PrologueSavedData.isWeldedBolt(sl, pos);

        // 1. Sector-01 welded bulkhead bolts — always 0 durability cost!
        if (player instanceof ServerPlayer sp && PrologueSavedData.handleThermalCutterUse(sl, sp, pos)) {
            triggerCutEffects(sl, sp, stack, pos);
            return InteractionResult.SUCCESS;
        }

        // 2. Infected Energy Cable clearing
        if (!(level.getBlockEntity(pos) instanceof EnergyCableBlockEntity cable)) {
            return InteractionResult.PASS;
        }

        if (!cable.isMyceliumInfected()) {
            player.displayClientMessage(Component.translatable("message.basenexus.thermal_cutter.clean"), true);
            return InteractionResult.SUCCESS;
        }

        if (cable.isBranchDeenergized(sl)) {
            cable.setMyceliumInfected(false);
            emitWeldingSparks(sl, pos);
            sl.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 24, 0.3, 0.3, 0.3, 0.05);
            sl.sendParticles(ParticleTypes.LAVA, pos.getX() + 0.5D, pos.getY() + 0.55D, pos.getZ() + 0.5D, 8, 0.25, 0.25, 0.25, 0.04);
            sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 14, 0.2, 0.2, 0.2, 0.03);
            SoundEvent weldSfx = BuiltInRegistries.SOUND_EVENT.getOptional(CUTTER_WELD_ID).orElse(SoundEvents.LAVA_EXTINGUISH);
            sl.playSound(null, pos, weldSfx, SoundSource.PLAYERS, 0.95F, 1.1F);
            sl.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7F, 1.35F);

            triggerAnim(player, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_CUT);

            ItemStack sample = createBiomassSample();
            ItemEntity drop = new ItemEntity(sl, pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D, sample);
            sl.addFreshEntity(drop);

            // 0 durability cost inside active prologue / on welded doors!
            if (!player.isCreative() && !prologueContext) {
                EquipmentSlot slot = ctx.getHand() == InteractionHand.OFF_HAND ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
                stack.hurtAndBreak(1, player, slot);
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
            triggerAnim(player, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_CUT);

            player.displayClientMessage(Component.translatable("message.basenexus.thermal_cutter.arc_flash"), true);
            player.getCooldowns().addCooldown(this, 20);
        }

        return InteractionResult.SUCCESS;
    }

    private void triggerCutEffects(ServerLevel sl, ServerPlayer sp, ItemStack stack, BlockPos pos) {
        emitWeldingSparks(sl, pos);
        SoundEvent weldSfx = BuiltInRegistries.SOUND_EVENT.getOptional(CUTTER_WELD_ID).orElse(SoundEvents.LAVA_EXTINGUISH);
        sl.playSound(null, pos, weldSfx, SoundSource.PLAYERS, 0.9F, 1.25F);
        triggerAnim(sp, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_CUT);
    }

    private static void emitWeldingSparks(ServerLevel sl, BlockPos pos) {
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.55D;
        double cz = pos.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 22, 0.32D, 0.32D, 0.32D, 0.12D);
        sl.sendParticles(ParticleTypes.CRIT, cx, cy, cz, 10, 0.25D, 0.25D, 0.25D, 0.08D);
        sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 6, 0.15D, 0.15D, 0.15D, 0.03D);
    }

    private static void emitClientCutHint() {
        Runnable hook = clientCutAnimHook;
        if (hook != null) hook.run();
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
        tooltip.add(Component.translatable("tooltip.basenexus.thermal_cutter.warn"));
        tooltip.add(Component.translatable("tooltip.basenexus.thermal_cutter.hint"));
    }
}
