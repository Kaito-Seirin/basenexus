package com.basenexus.item;

import com.basenexus.BaseNexusMod;
import com.basenexus.prologue.PrologueEvents;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Soulbound, wearable Seed-Zero Case (V20 manual ground-deploy flow).
 * Animations match assets/basenexus/animations/item/seed_zero_case.animation.json:
 *   - animation.seed_zero_case.idle
 *   - animation.seed_zero_case.inspect
 *   - animation.seed_zero_case.deploy_open
 *
 * <p>Stays a CLOSED wearable case after escaping Site-01 (NEVER auto-opens!).
 * Right-click a solid ground block outside the prologue to run the deploy animation,
 * cyan laser/code beacon particles, and place a real {@code Base Core T0} block (consuming the case once).
 * ZERO client imports!
 */
public class SeedZeroCaseItem extends Item implements GeoItem {
    public static final String ANIM_CONTROLLER = "seed_zero_case_ctrl";
    public static final String ANIM_TRIGGER_INSPECT = "inspect";
    public static final String ANIM_TRIGGER_DEPLOY_OPEN = "deploy_open";

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.seed_zero_case.idle");
    private static final RawAnimation ANIM_INSPECT = RawAnimation.begin().thenPlay("animation.seed_zero_case.inspect");
    private static final RawAnimation ANIM_DEPLOY_OPEN = RawAnimation.begin().thenPlay("animation.seed_zero_case.deploy_open");
    private static final DustParticleOptions CYAN_LASER =
            new DustParticleOptions(new Vector3f(0.18F, 0.90F, 1.0F), 1.35F);

    private static volatile boolean clientPrologueActive = false;
    @Nullable private static Runnable clientInspectHook;
    @Nullable private static Runnable clientDeployHook;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public SeedZeroCaseItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant());
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    public static void setClientPrologueActive(boolean active) {
        clientPrologueActive = active;
    }

    public static boolean isClientPrologueActive() {
        return clientPrologueActive;
    }

    public static void setClientInspectHook(@Nullable Runnable hook) {
        clientInspectHook = hook;
    }

    public static void setClientDeployHook(@Nullable Runnable hook) {
        clientDeployHook = hook;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, ANIM_CONTROLLER, 3, state -> state.setAndContinue(ANIM_IDLE))
                .triggerableAnim(ANIM_TRIGGER_INSPECT, ANIM_INSPECT)
                .triggerableAnim(ANIM_TRIGGER_DEPLOY_OPEN, ANIM_DEPLOY_OPEN));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public boolean onDroppedByPlayer(ItemStack item, Player player) {
        if (player.level() instanceof ServerLevel sl) {
            if (PrologueSavedData.isPrologueActive(sl)) {
                if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.soulbound"), true);
                }
                return false;
            }
            return true;
        }
        return !clientPrologueActive;
    }

    /**
     * Manual ground deploy: right-click a solid block outside the prologue to deploy a real Base Core T0.
     */
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        ItemStack stack = ctx.getItemInHand();

        if (level.isClientSide) {
            if (clientPrologueActive) {
                if (clientInspectHook != null) clientInspectHook.run();
            } else {
                if (clientDeployHook != null) clientDeployHook.run();
            }
            return InteractionResult.sidedSuccess(true);
        }

        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }

        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.isActiveRun()) {
            triggerAnim(sp, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_INSPECT);
            sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.escape_first"), true);
            return InteractionResult.FAIL;
        }

        BlockPos clicked = ctx.getClickedPos();
        BlockPos placePos = clicked.relative(ctx.getClickedFace());
        BlockState groundState = sl.getBlockState(placePos.below());

        // Validate solid ground below and clear space for the Base Core T0 deployment.
        if (placePos.getY() <= sl.getMinBuildHeight() || placePos.getY() + 2 >= sl.getMaxBuildHeight()
                || !groundState.blocksMotion()
                || !sl.getBlockState(placePos).canBeReplaced()
                || !sl.getBlockState(placePos.above()).canBeReplaced()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.no_space"), true);
            return InteractionResult.FAIL;
        }

        // Play unfolding lid anim + cyan laser/code beacon startup FX
        triggerAnim(sp, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_DEPLOY_OPEN);
        spawnDeployBeaconVfx(sl, placePos);
        sl.playSound(null, placePos, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.15F, 1.2F);
        sl.playSound(null, placePos, SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.PLAYERS, 0.85F, 1.45F);

        // Place real Base Core T0 and run setPlacedBy so ownership & A.R.I.A. transfer trigger cleanly!
        BlockState coreState = BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState();
        sl.setBlock(placePos, coreState, Block.UPDATE_ALL);
        BaseNexusMod.BASE_CORE_BLOCK.get().setPlacedBy(
                sl, placePos, coreState, sp, new ItemStack(BaseNexusMod.BASE_CORE_ITEM.get()));

        data.markCoreT0Granted(sp.getUUID());
        if (data.isCarryingBackCase(sp.getUUID())) {
            data.setCarryingBackCase(sp.getUUID(), false);
            PrologueEvents.syncAvatarFlags(sl, sp, data);
        }

        sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.deployed"), false);
        if (!sp.isCreative()) {
            stack.shrink(1);
        }
        sp.inventoryMenu.broadcastChanges();
        return InteractionResult.CONSUME;
    }

    /**
     * Right-clicking in air inspects the closed case and prompts ground deployment (never auto-converts in mid-air!).
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            if (clientInspectHook != null) clientInspectHook.run();
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResultHolder.pass(stack);
        }

        PrologueSavedData data = PrologueSavedData.get(sl);
        triggerAnim(sp, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_INSPECT);
        if (data.isActiveRun()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.escape_first"), true);
            return InteractionResultHolder.fail(stack);
        }
        sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.deploy_ground_hint"), true);
        return InteractionResultHolder.pass(stack);
    }

    private static void spawnDeployBeaconVfx(ServerLevel sl, BlockPos placePos) {
        double cx = placePos.getX() + 0.5D;
        double cy = placePos.getY() + 0.15D;
        double cz = placePos.getZ() + 0.5D;

        // Vertical cyan laser / activation code beam
        for (int i = 0; i < 18; i++) {
            sl.sendParticles(CYAN_LASER, cx, cy + i * 0.45D, cz, 2, 0.06D, 0.08D, 0.06D, 0.0D);
        }
        // Concentric activation ring
        int pts = 20;
        for (int i = 0; i < pts; i++) {
            double a = (i / (double) pts) * Math.PI * 2.0D;
            double px = cx + Math.cos(a) * 1.45D;
            double pz = cz + Math.sin(a) * 1.45D;
            sl.sendParticles(CYAN_LASER, px, cy + 0.2D, pz, 1, 0.02D, 0.05D, 0.02D, 0.0D);
            if ((i & 1) == 0) {
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, px, cy + 0.3D, pz, 1, 0.02D, 0.1D, 0.02D, 0.02D);
            }
        }
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.8D, cz, 24, 0.55D, 0.55D, 0.55D, 0.14D);
        sl.sendParticles(ParticleTypes.END_ROD, cx, cy + 1.2D, cz, 12, 0.35D, 0.6D, 0.35D, 0.05D);
    }

    /**
     * Explicit admin/recovery helper (NOT called automatically on ESCAPED!).
     */
    public static int convertToBaseCore(ServerPlayer player, ServerLevel sl, PrologueSavedData data) {
        if (data.hasCoreT0Granted(player.getUUID())) {
            int cleaned = 0;
            var inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (inv.getItem(i).getItem() instanceof SeedZeroCaseItem) {
                    inv.setItem(i, ItemStack.EMPTY);
                    cleaned++;
                }
            }
            if (cleaned > 0) player.inventoryMenu.broadcastChanges();
            if (data.isCarryingBackCase(player.getUUID())) {
                data.setCarryingBackCase(player.getUUID(), false);
                PrologueEvents.syncAvatarFlags(sl, player, data);
            }
            return 0;
        }
        int count = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof SeedZeroCaseItem) {
                if (count == 0) {
                    inv.setItem(i, new ItemStack(BaseNexusMod.BASE_CORE_ITEM.get()));
                    data.markCoreT0Granted(player.getUUID());
                } else {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                count++;
            }
        }
        if (count == 0) {
            ItemStack core = new ItemStack(BaseNexusMod.BASE_CORE_ITEM.get());
            if (!inv.add(core)) {
                player.drop(core, false);
            }
            data.markCoreT0Granted(player.getUUID());
            count = 1;
        }
        if (data.isCarryingBackCase(player.getUUID())) {
            data.setCarryingBackCase(player.getUUID(), false);
            PrologueEvents.syncAvatarFlags(sl, player, data);
        }
        if (count > 0) {
            sl.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.1F, 1.25F);
            sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, player.getX(), player.getY() + 1.0D, player.getZ(), 24, 0.5, 0.6, 0.5, 0.12);
            player.displayClientMessage(Component.translatable("message.basenexus.seed_zero.converted"), false);
            player.inventoryMenu.broadcastChanges();
        }
        return count;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.basenexus.seed_zero_case.tip1"));
        tooltip.add(Component.translatable("message.basenexus.seed_zero.deploy_ground_hint"));
    }
}
