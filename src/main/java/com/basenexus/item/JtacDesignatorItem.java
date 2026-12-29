package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import com.basenexus.block.TelemetryMonitorBlockEntity;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;

/**
 * JTAC Laser/Acoustic Target Designator (#2):
 * - Right-click: 160-block raycast marks target coordinates & enemy cluster, computes ballistic solution
 *   (standard & Create Big Cannons soft-dependency profile), updates Telemetry Monitors & Holo Tactical Tables,
 *   and broadcasts firing solution to team players.
 * - Shift+Right-click: deploys visible acoustic flare marker at target & highlights nearby threats.
 */
public class JtacDesignatorItem extends Item {
    public static final double MAX_RANGE = 160.0D;
    private static final DustParticleOptions LASER_TRACER = new DustParticleOptions(new Vector3f(1.0F, 0.25F, 0.05F), 0.65F);
    private static final DustParticleOptions IMPACT_MARKER = new DustParticleOptions(new Vector3f(1.0F, 0.45F, 0.05F), 1.25F);

    public JtacDesignatorItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(level instanceof ServerLevel sl)) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(MAX_RANGE));

        BlockHitResult blockHit = sl.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double blockDistSq = blockHit.getType() != HitResult.Type.MISS ? blockHit.getLocation().distanceToSqr(eye) : Double.MAX_VALUE;

        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                sl, player, eye, end,
                new AABB(eye, end).inflate(1.5D),
                e -> e instanceof LivingEntity le && le.isAlive() && e != player
        );
        double entityDistSq = entityHit != null ? entityHit.getLocation().distanceToSqr(eye) : Double.MAX_VALUE;

        Vec3 targetVec;
        String directEntityName = null;
        if (entityDistSq < blockDistSq && entityHit != null) {
            targetVec = entityHit.getLocation();
            directEntityName = entityHit.getEntity().getName().getString();
        } else if (blockHit.getType() != HitResult.Type.MISS) {
            targetVec = blockHit.getLocation();
        } else if (player.isShiftKeyDown() && hasSavedTarget(stack)) {
            targetVec = Vec3.atCenterOf(getSavedTarget(stack));
        } else {
            player.displayClientMessage(Component.translatable("message.basenexus.jtac.no_target"), true);
            return InteractionResultHolder.fail(stack);
        }

        BlockPos targetPos = BlockPos.containing(targetVec);
        saveTarget(stack, targetPos);

        List<LivingEntity> cluster = sl.getEntitiesOfClass(LivingEntity.class, new AABB(targetVec, targetVec).inflate(10.0D),
                ModIntegrations::isHostileThreat);

        if (player.isShiftKeyDown()) {
            deployAcousticFlare(sl, targetVec, cluster);
            if (!com.basenexus.prologue.PrologueSavedData.isInsideActiveSector01(sl, targetPos)) {
                com.basenexus.world.DropPodDirector.triggerSupportSquadDrop(sl, targetPos, player.getUUID());
            }
        } else {
            drawLaserTracer(sl, player, targetVec);
        }

        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, player.blockPosition(), 192.0D);
        BlockPos originPos = core != null ? core.getBlockPos() : player.blockPosition();

        double dx = targetVec.x - (originPos.getX() + 0.5D);
        double dy = targetVec.y - (originPos.getY() + 0.5D);
        double dz = targetVec.z - (originPos.getZ() + 0.5D);
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        int totalDist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
        int deltaY = (int) Math.round(dy);

        // Compass bearing (0=N, 90=E, 180=S, 270=W) and Minecraft yaw
        double bearingDeg = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearingDeg < 0.0D) bearingDeg += 360.0D;
        double mcYaw = Math.toDegrees(Math.atan2(-dx, dz));

        double stdPitch = solveStandardBallisticPitch(horizDist, dy, 3.2D, 0.05D);
        boolean hasCbc = ModIntegrations.hasCreateBigCannons();
        double cbcPitch = hasCbc ? solveCbcPitch(horizDist, dy, 4.0D, 0.05D, 0.99D) : stdPitch;
        float reportedPitch = (float) (hasCbc ? cbcPitch : stdPitch);

        String targetLabel = directEntityName != null
                ? directEntityName + " (+" + Math.max(0, cluster.size() - 1) + ")"
                : (cluster.isEmpty() ? "POS" : "Cluster x" + cluster.size());

        updateNearbyDisplays(sl, originPos, targetPos, (float) bearingDeg, reportedPitch, totalDist, deltaY, targetLabel);

        Component broadcast = buildSolutionMessage(targetPos, totalDist, deltaY, bearingDeg, mcYaw, stdPitch, hasCbc, cbcPitch, targetLabel, player.isShiftKeyDown());
        broadcastToTeam(sl, player, core, broadcast);

        sl.playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8F, 1.4F);
        player.getCooldowns().addCooldown(this, 15);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    private static void drawLaserTracer(ServerLevel sl, Player player, Vec3 targetVec) {
        Vec3 from = player.getEyePosition().add(player.getLookAngle().scale(0.6D));
        Vec3 delta = targetVec.subtract(from);
        double len = delta.length();
        int steps = Math.max(8, Math.min(64, (int) Math.ceil(len * 1.5D)));

        for (ServerPlayer sp : sl.players()) {
            if (sp.distanceToSqr(targetVec) <= 180.0D * 180.0D || sp == player) {
                for (int i = 1; i <= steps; i++) {
                    double t = i / (double) steps;
                    Vec3 p = from.add(delta.scale(t));
                    sl.sendParticles(sp, LASER_TRACER, true, p.x, p.y, p.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
                }
                sl.sendParticles(sp, IMPACT_MARKER, true, targetVec.x, targetVec.y + 0.1D, targetVec.z, 8, 0.18D, 0.18D, 0.18D, 0.0D);
            }
        }
        sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.85F, 1.75F);
    }

    private static void deployAcousticFlare(ServerLevel sl, Vec3 targetVec, List<LivingEntity> cluster) {
        sl.playSound(null, BlockPos.containing(targetVec), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.4F, 0.9F);
        sl.playSound(null, BlockPos.containing(targetVec), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 1.4F, 1.6F);

        for (ServerPlayer sp : sl.players()) {
            if (sp.distanceToSqr(targetVec) <= 220.0D * 220.0D) {
                for (int yOff = 0; yOff <= 16; yOff += 2) {
                    sl.sendParticles(sp, ParticleTypes.FLAME, true, targetVec.x, targetVec.y + yOff * 0.5D, targetVec.z, 3, 0.15, 0.25, 0.15, 0.02);
                    sl.sendParticles(sp, ParticleTypes.END_ROD, true, targetVec.x, targetVec.y + yOff, targetVec.z, 2, 0.1, 0.4, 0.1, 0.01);
                }
                sl.sendParticles(sp, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, targetVec.x, targetVec.y + 1.5D, targetVec.z, 12, 0.3, 1.2, 0.3, 0.03);
                sl.sendParticles(sp, ParticleTypes.FIREWORK, true, targetVec.x, targetVec.y + 6.0D, targetVec.z, 18, 0.6, 0.6, 0.6, 0.12);
            }
        }

        for (LivingEntity mob : cluster) {
            mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
        }
    }

    private static Component buildSolutionMessage(BlockPos targetPos, int dist, int deltaY, double bearingDeg,
                                                  double mcYaw, double stdPitch, boolean hasCbc, double cbcPitch,
                                                  String label, boolean flareDeployed) {
        String prefix = flareDeployed ? "§6[JTAC FLARE] " : "§b[JTAC] ";
        String base = String.format(
                "%s§f%s §7@ §e%d, %d, %d §7| §fD:§a%dm §fΔY:§e%+dm §fAZ:§b%.1f° §fEL:§b%.1f°",
                prefix, label, targetPos.getX(), targetPos.getY(), targetPos.getZ(),
                dist, deltaY, bearingDeg, stdPitch
        );
        if (hasCbc) {
            base += String.format(" §7| §6[CBC] Yaw:§e%.1f° §6Pitch:§e%.1f°", mcYaw, cbcPitch);
        }
        return Component.literal(base);
    }

    private static void broadcastToTeam(ServerLevel sl, Player spotter, @Nullable BaseCoreBlockEntity core, Component msg) {
        for (ServerPlayer sp : sl.players()) {
            boolean isAlly = sp == spotter
                    || (core != null && core.isOwnerOrAlly(sp.getUUID()))
                    || ModIntegrations.areTeammates(sl, spotter.getUUID(), sp.getUUID());
            if (isAlly) {
                sp.sendSystemMessage(msg);
                if (sp != spotter) {
                    sl.playSound(null, sp.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.5F, 1.5F);
                }
            }
        }
    }

    private static void updateNearbyDisplays(ServerLevel sl, BlockPos origin, BlockPos targetPos,
                                             float azimuth, float pitch, int dist, int deltaY, String label) {
        int minCx = (origin.getX() - 96) >> 4;
        int maxCx = (origin.getX() + 96) >> 4;
        int minCz = (origin.getZ() - 96) >> 4;
        int maxCz = (origin.getZ() + 96) >> 4;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                LevelChunk chunk = sl.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof TelemetryMonitorBlockEntity mon && mon.getBlockPos().distSqr(origin) <= 96.0D * 96.0D) {
                        mon.setJtacSolution(targetPos, azimuth, pitch, dist, deltaY, label);
                    } else if (be instanceof HoloTacticalTableBlockEntity table && table.getBlockPos().distSqr(origin) <= 96.0D * 96.0D) {
                        table.setJtacSolution(targetPos, azimuth, pitch, dist, deltaY, label);
                    }
                }
            }
        }
    }

    /**
     * Standard vacuum ballistic low-angle solution: tan(theta) = (v^2 - sqrt(v^4 - g*(g*R^2 + 2*dy*v^2))) / (g*R).
     */
    public static double solveStandardBallisticPitch(double horizDist, double dy, double v0, double g) {
        if (horizDist < 0.5D) return dy >= 0 ? 89.0D : -89.0D;
        double v2 = v0 * v0;
        double v4 = v2 * v2;
        double disc = v4 - g * (g * horizDist * horizDist + 2.0D * dy * v2);
        if (disc < 0.0D) {
            return 45.0D; // Max range angle
        }
        double tanTheta = (v2 - Math.sqrt(disc)) / (g * horizDist);
        return Math.toDegrees(Math.atan(tanTheta));
    }

    /**
     * Drag-compensated numeric ballistic solver for Create Big Cannons (linear drag k=0.99/tick, g=0.05/tick^2).
     */
    public static double solveCbcPitch(double horizDist, double dy, double v0, double g, double drag) {
        if (horizDist < 0.5D) return dy >= 0 ? 89.0D : -89.0D;
        double low = -30.0D;
        double high = 45.0D;
        double bestAngle = 45.0D;
        double bestErr = Double.MAX_VALUE;

        for (int iter = 0; iter < 16; iter++) {
            double mid = 0.5D * (low + high);
            double simY = simulateYAtDist(Math.toRadians(mid), horizDist, v0, g, drag);
            double err = simY - dy;
            if (Math.abs(err) < bestErr) {
                bestErr = Math.abs(err);
                bestAngle = mid;
            }
            if (simY < dy) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return bestAngle;
    }

    private static double simulateYAtDist(double rad, double targetDist, double v0, double g, double drag) {
        double vx = Math.cos(rad) * v0;
        double vy = Math.sin(rad) * v0;
        double x = 0.0D;
        double y = 0.0D;
        for (int t = 0; t < 240; t++) {
            x += vx;
            y += vy;
            vx *= drag;
            vy = (vy - g) * drag;
            if (x >= targetDist) {
                return y;
            }
            if (vx < 0.01D && x < targetDist) {
                return -9999.0D;
            }
        }
        return -9999.0D;
    }

    private static void saveTarget(ItemStack stack, BlockPos pos) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putLong("JtacPos", pos.asLong());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static boolean hasSavedTarget(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains("JtacPos");
    }

    private static BlockPos getSavedTarget(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return BlockPos.of(tag.getLong("JtacPos"));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("§7ПКМ (до 160м): §cлазерный целеуказатель §7+ баллистический расчёт"));
        tooltip.add(Component.literal("§7Shift+ПКМ: §6акустический маяк-флаер §7+ §eGlowing §7на врагах"));
        if (hasSavedTarget(stack)) {
            BlockPos p = getSavedTarget(stack);
            tooltip.add(Component.literal("§7Last Target: §e" + p.getX() + ", " + p.getY() + ", " + p.getZ()));
        }
    }
}
