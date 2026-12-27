package com.basenexus.item;

import com.basenexus.block.EnergyCableBlockEntity;
import com.basenexus.compat.ModIntegrations;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Mycelium Oscilloscope (V15.1 3D GeoItem upgrade):
 * - Animations: {@code animation.mycelium_oscilloscope.idle} and {@code animation.mycelium_oscilloscope.scan}.
 * - Passive proximity CRT beep when held near hostile/Spore threats or infected cables within {@link #SCAN_RADIUS}m.
 * - Right-click scans R=12 for infected {@link EnergyCableBlockEntity} segments and reveals trails through terrain.
 *
 * <p>ZERO client imports — renderer is registered in {@code BaseNexusClient} via {@code MyceliumOscilloscopeRenderer}.
 */
public class MyceliumOscilloscopeItem extends Item implements GeoItem {
    public static final int SCAN_RADIUS = 12;
    public static final String ANIM_CONTROLLER = "oscilloscope_ctrl";
    public static final String ANIM_TRIGGER_SCAN = "scan";
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.mycelium_oscilloscope.idle");
    private static final RawAnimation SCAN_ANIM = RawAnimation.begin().thenPlay("animation.mycelium_oscilloscope.scan");

    private static final DustParticleOptions INFECTED_LIVE_PARTICLE =
            new DustParticleOptions(new Vector3f(0.95F, 0.15F, 0.75F), 1.35F);
    private static final DustParticleOptions INFECTED_SAFE_PARTICLE =
            new DustParticleOptions(new Vector3f(0.20F, 0.90F, 0.70F), 1.25F);

    @Nullable
    private static Runnable clientScanAnimHook;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public MyceliumOscilloscopeItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
        GeoItem.registerSyncedAnimatable(this);
    }

    public static void setClientScanAnimHook(@Nullable Runnable hook) {
        clientScanAnimHook = hook;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, ANIM_CONTROLLER, 3, state -> state.setAndContinue(IDLE_ANIM))
                .triggerableAnim(ANIM_TRIGGER_SCAN, SCAN_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide || !(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer sp)) return;
        boolean held = isSelected || sp.getOffhandItem() == stack;
        if (!held) return;

        // Lightweight proximity Geiger beep check every 6 ticks (only pings when tempo interval matches distance)
        long gt = sl.getGameTime();
        if (gt % 6L != 0L) return;

        double nearestDistSq = findNearestThreatDistSq(sl, sp.position(), SCAN_RADIUS);
        if (nearestDistSq > SCAN_RADIUS * SCAN_RADIUS) return;

        double dist = Math.sqrt(nearestDistSq);
        int intervalTicks = Math.max(6, Math.min(24, (int) Math.round(dist * 2.0D)));
        if (gt % intervalTicks >= 6L) return;

        float proximity = (float) Math.max(0.0D, Math.min(1.0D, 1.0D - dist / SCAN_RADIUS));
        float pitch = 1.25F + proximity * 0.75F;
        float vol = 0.16F + proximity * 0.24F;
        sl.playSound(null, sp.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, vol, pitch);
    }

    private static double findNearestThreatDistSq(ServerLevel sl, Vec3 center, double radius) {
        double bestSq = radius * radius + 1.0D;
        AABB box = new AABB(
                center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius
        );
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, box, ModIntegrations::isHostileThreat)) {
            double dSq = mob.position().distanceToSqr(center);
            if (dSq < bestSq) bestSq = dSq;
        }
        if (bestSq > 25.0D) {
            BlockPos bp = BlockPos.containing(center);
            int r = (int) Math.min(8, Math.ceil(radius));
            int minCx = (bp.getX() - r) >> 4;
            int maxCx = (bp.getX() + r) >> 4;
            int minCz = (bp.getZ() - r) >> 4;
            int maxCz = (bp.getZ() + r) >> 4;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    if (!sl.hasChunk(cx, cz)) continue;
                    for (BlockEntity be : sl.getChunk(cx, cz).getBlockEntities().values()) {
                        if (be instanceof EnergyCableBlockEntity cable && !cable.isRemoved() && cable.isMyceliumInfected()) {
                            double dSq = cable.getBlockPos().distToCenterSqr(center);
                            if (dSq < bestSq) bestSq = dSq;
                        }
                    }
                }
            }
        }
        return bestSq;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (level.isClientSide) {
            emitClientScanHint();
            return InteractionResult.sidedSuccess(true);
        }
        if (level instanceof ServerLevel sl) {
            runScan(sl, player, ctx.getItemInHand(), ctx.getClickedPos());
        }
        return InteractionResult.sidedSuccess(false);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            emitClientScanHint();
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (level instanceof ServerLevel sl) {
            runScan(sl, player, stack, player.blockPosition());
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    private void runScan(ServerLevel sl, Player player, ItemStack stack, BlockPos center) {
        triggerAnim(player, GeoItem.getOrAssignId(stack, sl), ANIM_CONTROLLER, ANIM_TRIGGER_SCAN);

        int minCx = (center.getX() - SCAN_RADIUS) >> 4;
        int maxCx = (center.getX() + SCAN_RADIUS) >> 4;
        int minCz = (center.getZ() - SCAN_RADIUS) >> 4;
        int maxCz = (center.getZ() + SCAN_RADIUS) >> 4;

        int totalCables = 0;
        List<EnergyCableBlockEntity> infected = new ArrayList<>();
        EnergyCableBlockEntity nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        int energizedCount = 0;
        int deenergizedCount = 0;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                LevelChunk chunk = sl.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof EnergyCableBlockEntity cable) || cable.isRemoved()) continue;
                    double dSq = cable.getBlockPos().distSqr(center);
                    if (dSq > SCAN_RADIUS * SCAN_RADIUS) continue;
                    totalCables++;
                    if (cable.isMyceliumInfected()) {
                        infected.add(cable);
                        if (cable.isBranchDeenergized(sl)) {
                            deenergizedCount++;
                        } else {
                            energizedCount++;
                        }
                        if (dSq < nearestDistSq) {
                            nearestDistSq = dSq;
                            nearest = cable;
                        }
                    }
                }
            }
        }

        if (player instanceof ServerPlayer sp) {
            for (EnergyCableBlockEntity cable : infected) {
                BlockPos cp = cable.getBlockPos();
                boolean safe = cable.isBranchDeenergized(sl);
                DustParticleOptions dust = safe ? INFECTED_SAFE_PARTICLE : INFECTED_LIVE_PARTICLE;
                for (int i = 0; i < 6; i++) {
                    sl.sendParticles(sp, dust, true,
                            cp.getX() + 0.5D, cp.getY() + 0.5D + i * 0.55D, cp.getZ() + 0.5D,
                            2, 0.12D, 0.12D, 0.12D, 0.0D);
                }
                if (!safe) {
                    sl.sendParticles(sp, ParticleTypes.ELECTRIC_SPARK, true,
                            cp.getX() + 0.5D, cp.getY() + 0.7D, cp.getZ() + 0.5D,
                            4, 0.2D, 0.2D, 0.2D, 0.02D);
                }
            }

            if (nearest != null) {
                BlockPos np = nearest.getBlockPos();
                boolean nearestSafe = nearest.isBranchDeenergized(sl);
                DustParticleOptions nearestDust = nearestSafe ? INFECTED_SAFE_PARTICLE : INFECTED_LIVE_PARTICLE;
                for (int i = 0; i < 12; i++) {
                    sl.sendParticles(sp, nearestDust, true,
                            np.getX() + 0.5D, np.getY() + 0.5D + i * 0.35D, np.getZ() + 0.5D,
                            3, 0.08D, 0.08D, 0.08D, 0.0D);
                }
                sl.sendParticles(sp, ParticleTypes.END_ROD, true,
                        np.getX() + 0.5D, np.getY() + 2.8D, np.getZ() + 0.5D,
                        6, 0.12D, 0.35D, 0.12D, 0.01D);

                Vec3 from = sp.getEyePosition().add(sp.getLookAngle().scale(0.8D));
                Vec3 to = Vec3.atCenterOf(np);
                Vec3 delta = to.subtract(from);
                int steps = Math.max(6, Math.min(24, (int) (delta.length() * 2.0D)));
                for (int i = 1; i <= steps; i++) {
                    double t = i / (double) steps;
                    Vec3 p = from.add(delta.scale(t));
                    sl.sendParticles(sp, ParticleTypes.SOUL_FIRE_FLAME, true, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0.0);
                }
            }
        }

        if (infected.isEmpty()) {
            sl.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.35F);
            player.displayClientMessage(Component.translatable("message.basenexus.oscilloscope.clean", totalCables), true);
        } else {
            sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 1.0F, 0.65F);
            sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.6F, 0.55F);
            int distortionPct = Math.min(100, Math.round((infected.size() / (float) Math.max(1, totalCables)) * 100.0F));
            BlockPos np = nearest.getBlockPos();
            String powerState = energizedCount > 0
                    ? Component.translatable("message.basenexus.oscilloscope.state_energized", energizedCount).getString()
                    : Component.translatable("message.basenexus.oscilloscope.state_safe", deenergizedCount).getString();

            player.displayClientMessage(Component.translatable(
                    "message.basenexus.oscilloscope.infected",
                    infected.size(), distortionPct, np.getX(), np.getY(), np.getZ(), powerState
            ), false);
        }

        player.getCooldowns().addCooldown(this, 20);
    }

    private static void emitClientScanHint() {
        Runnable hook = clientScanAnimHook;
        if (hook != null) hook.run();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.mycelium_oscilloscope"));
        tooltip.add(Component.translatable("tooltip.basenexus.mycelium_oscilloscope.live"));
        tooltip.add(Component.translatable("tooltip.basenexus.mycelium_oscilloscope.safe"));
    }
}
