package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.anim.NexusPlayerAnimController;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.entity.DropPodEntity;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * V28 Drop-Pod Descent Cinema (client-only, ZERO head/hull clipping!):
 * <ul>
 *   <li><b>Full mode (`15s` SITE02 / `17s` CAVERN_CHAIN):</b>
 *       {@code 0.0–1.1s} camera locked cleanly at front visor glass ({@code detached=false}) behind riveted 5-bar HUD ->
 *       {@code 1.1s+} crisp snap to {@code detached=true} at safe distance {@code >=2.6m} elevated high-diagonal (NO interpolation through player skull!) ->
 *       raycast wall-clamp elevates Y along shaft axis if horizontal clearance {@code <2.2m} so camera NEVER enters pod hull!</li>
 *   <li><b>CAVERN_CHAIN extras:</b> reacts to {@code DATA_BREACH_IDX} with jolt {@code 3.8→0}, FOV punch {@code -8},
 *       dust flash {@code α=95}, {@code 30} client debris particles, and warm dust fog transitioning to teal cavern mist!</li>
 *   <li><b>Fast mode (~4–5s):</b> brief glance/shake without hijacking controls long.</li>
 * </ul>
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class DropPodCinematicClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float SITE02_TIMELINE_SEC = 15.0F;
    private static final float CAVERN_TIMELINE_SEC = 17.0F;
    private static final double WALL_MARGIN = 0.35D;
    private static final double SHAFT_CHASE_MAX_DIST = 3.5D;
    private static final double MIN_HULL_CLEARANCE = 2.2D;

    private static boolean active = false;
    private static boolean fullMode = false;
    private static boolean cavernChainMode = false;
    private static boolean tealFogEnabled = false;
    private static int podEntityId = -1;
    private static String variant = "aegis";
    private static BlockPos targetPos = BlockPos.ZERO;
    private static int elapsedTicks = 0;
    private static int prevElapsedTicks = 0;
    private static int totalTicks = 280;
    private static boolean impactFired = false;

    // V28 breach jolt state
    private static int lastObservedBreachIdx = 0;
    private static int breachJoltTicks = 0;

    private static double startX = 0.0D, startY = 0.0D, startZ = 0.0D;
    private static double lastPodX = 0.0D, lastPodY = 0.0D, lastPodZ = 0.0D;
    private static double lastCamX = 0.0D, lastCamY = 0.0D, lastCamZ = 0.0D;
    private static boolean hasLastCamPos = false;
    private static boolean hasPodAnchor = false;
    private static float savedBaseYaw = 0.0F;

    private static boolean camReflectInit = false;
    private static boolean camReflectErrorLogged = false;
    @Nullable private static Method camSetPosMethod = null;
    @Nullable private static Field camDetachedField = null;

    private DropPodCinematicClient() {}

    @EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            NexusPackets.setDropPodCinematicHandler(DropPodCinematicClient::handlePacket);
        }
    }

    public static void handlePacket(NexusPackets.DropPodCinematicPayload payload) {
        if (payload == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        mc.execute(() -> start(
                payload.podEntityId(),
                payload.variant(),
                payload.full(),
                payload.tealFog(),
                payload.durationTicks(),
                payload.targetPos()
        ));
    }

    public static void start(int entityId, @Nullable String podVariant, boolean full,
                             boolean tealFog, int durationTicks, @Nullable BlockPos target) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || !mc.player.isAlive()) return;
        if (mc.screen != null) return;

        active = true;
        fullMode = full;
        tealFogEnabled = tealFog;
        podEntityId = entityId;
        variant = (podVariant == null || podVariant.isEmpty()) ? "aegis" : podVariant;
        targetPos = target == null ? mc.player.blockPosition() : target.immutable();
        elapsedTicks = 0;
        prevElapsedTicks = 0;
        totalTicks = full
                ? Math.max(180, durationTicks > 0 ? durationTicks : 280)
                : Math.max(60, Math.min(120, durationTicks > 0 ? durationTicks : 90));
        impactFired = false;
        hasLastCamPos = false;
        lastObservedBreachIdx = 0;
        breachJoltTicks = 0;
        savedBaseYaw = mc.player.getYRot();

        Entity pod = mc.level.getEntity(entityId);
        cavernChainMode = (pod instanceof DropPodEntity dp && dp.getPodMode() == DropPodEntity.PodMode.CAVERN_CHAIN)
                || (full && totalTicks >= 310);
        if (pod != null) {
            startX = lastPodX = pod.getX();
            startY = lastPodY = pod.getY();
            startZ = lastPodZ = pod.getZ();
            hasPodAnchor = true;
            if (pod instanceof DropPodEntity dp) {
                lastObservedBreachIdx = dp.getBreachIdx();
            }
        } else {
            startX = lastPodX = targetPos.getX() + 0.5D;
            startY = lastPodY = targetPos.getY() + (full ? 56.0D : 44.0D);
            startZ = lastPodZ = targetPos.getZ() + 0.5D;
            hasPodAnchor = true;
        }
    }

    public static void abort() {
        active = false;
        fullMode = false;
        cavernChainMode = false;
        tealFogEnabled = false;
        podEntityId = -1;
        elapsedTicks = 0;
        prevElapsedTicks = 0;
        impactFired = false;
        lastObservedBreachIdx = 0;
        breachJoltTicks = 0;
        hasLastCamPos = false;
        hasPodAnchor = false;
    }

    public static boolean isActive() { return active; }
    public static boolean isFullMode() { return active && fullMode; }
    public static boolean isTracking(int entityId) { return active && podEntityId == entityId; }
    public static boolean isInsideVisorFor(int entityId) {
        return active && fullMode && podEntityId == entityId && normalizedSec(0.0F) < 1.12F;
    }

    private static float timelineLenSec() {
        return cavernChainMode ? CAVERN_TIMELINE_SEC : SITE02_TIMELINE_SEC;
    }

    private static float impactStartSec() {
        return timelineLenSec() - 1.5F;
    }

    private static float normalizedSec(float partialTick) {
        float interp = Mth.lerp(partialTick, prevElapsedTicks, elapsedTicks);
        float frac = Mth.clamp(interp / Math.max(1.0F, (float) totalTicks), 0.0F, 1.0F);
        return fullMode ? frac * timelineLenSec() : frac * (totalTicks / 20.0F);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || !mc.player.isAlive() || mc.screen != null) {
            abort();
            return;
        }
        if (mc.isPaused()) return;

        prevElapsedTicks = elapsedTicks;
        elapsedTicks++;
        if (breachJoltTicks > 0) breachJoltTicks--;

        Entity pod = mc.level.getEntity(podEntityId);
        if (pod != null) {
            lastPodX = pod.getX();
            lastPodY = pod.getY();
            lastPodZ = pod.getZ();
            hasPodAnchor = true;
            if (pod instanceof DropPodEntity dp && dp.getPodMode() == DropPodEntity.PodMode.CAVERN_CHAIN) {
                cavernChainMode = true;
                int bIdx = dp.getBreachIdx();
                if (bIdx > lastObservedBreachIdx) {
                    lastObservedBreachIdx = bIdx;
                    triggerBreachJolt(mc);
                }
            }
        } else if (hasPodAnchor) {
            float prog = Mth.clamp(elapsedTicks / (float) Math.max(1, totalTicks), 0.0F, 1.0F);
            float descentT = Mth.clamp(prog / 0.88F, 0.0F, 1.0F);
            lastPodX = Mth.lerp(descentT, startX, targetPos.getX() + 0.5D);
            lastPodY = Mth.lerp(descentT * descentT, startY, targetPos.getY() + 0.5D);
            lastPodZ = Mth.lerp(descentT, startZ, targetPos.getZ() + 0.5D);
        }

        boolean podLanded = pod instanceof DropPodEntity dp && dp.getPodState() != DropPodEntity.PodState.FALLING;
        float lenSec = timelineLenSec();
        float impSec = impactStartSec();
        float tSec = fullMode
                ? (elapsedTicks / (float) Math.max(1, totalTicks)) * lenSec
                : elapsedTicks / 20.0F;

        if (fullMode && podLanded && !impactFired && tSec > 4.0F && tSec < impSec) {
            elapsedTicks = Math.round((impSec / lenSec) * totalTicks);
            prevElapsedTicks = Math.max(0, elapsedTicks - 1);
            tSec = impSec;
        }

        if (!impactFired && ((fullMode && tSec >= impSec) || (!fullMode && (podLanded || elapsedTicks >= Math.round(totalTicks * 0.62F))))) {
            impactFired = true;
            triggerImpactJuice(mc);
        }

        if (elapsedTicks >= totalTicks) {
            abort();
        }
    }

    private static void triggerBreachJolt(Minecraft mc) {
        breachJoltTicks = 10; // 0.5s sharp jolt + FOV punch + dust flash
        if (mc.level == null) return;
        var rand = mc.level.random;
        BlockParticleOption rock = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLED_DEEPSLATE.defaultBlockState());
        for (int i = 0; i < 30; i++) {
            double ang = rand.nextDouble() * Math.PI * 2.0D;
            double r = 0.5D + rand.nextDouble() * 2.1D;
            mc.level.addParticle(rock,
                    lastPodX + Math.cos(ang) * r,
                    lastPodY + 0.25D + rand.nextDouble() * 1.1D,
                    lastPodZ + Math.sin(ang) * r,
                    (rand.nextDouble() - 0.5D) * 0.32D,
                    0.08D + rand.nextDouble() * 0.22D,
                    (rand.nextDouble() - 0.5D) * 0.32D);
        }
    }

    private static void triggerImpactJuice(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        double ix = hasPodAnchor ? lastPodX : (targetPos.getX() + 0.5D);
        double iy = hasPodAnchor ? lastPodY : (targetPos.getY() + 0.5D);
        double iz = hasPodAnchor ? lastPodZ : (targetPos.getZ() + 0.5D);

        boolean playerNear = fullMode || mc.player.distanceToSqr(ix, iy, iz) <= 36.0D;
        if (playerNear) {
            NexusPlayerAnimController.playLocal(NexusPlayerAnimController.ANIM_DROP_POD_LAND, 3);
        }

        var rand = mc.level.random;
        int burst = fullMode ? 36 : 16;
        for (int i = 0; i < burst; i++) {
            double ang = rand.nextDouble() * Math.PI * 2.0D;
            double spd = 0.08D + rand.nextDouble() * 0.26D;
            mc.level.addParticle(ParticleTypes.CLOUD,
                    ix + Math.cos(ang) * 0.8D, iy + 0.25D, iz + Math.sin(ang) * 0.8D,
                    Math.cos(ang) * spd, 0.04D + rand.nextDouble() * 0.14D, Math.sin(ang) * spd);
            if (i % 2 == 0) {
                mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                        ix + Math.cos(ang) * 1.1D, iy + 0.2D, iz + Math.sin(ang) * 1.1D,
                        Math.cos(ang) * spd * 0.6D, 0.06D + rand.nextDouble() * 0.10D, Math.sin(ang) * spd * 0.6D);
            }
            if (i % 3 == 0) {
                mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                        ix + (rand.nextDouble() - 0.5D) * 1.6D, iy + 0.6D + rand.nextDouble(), iz + (rand.nextDouble() - 0.5D) * 1.6D,
                        (rand.nextDouble() - 0.5D) * 0.28D, 0.12D + rand.nextDouble() * 0.18D, (rand.nextDouble() - 0.5D) * 0.28D);
            }
        }
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        if (!active) return;
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && event.getAction() == GLFW.GLFW_PRESS) {
            abort();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        abort();
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) {
            abort();
            return;
        }

        float pt = (float) event.getPartialTick();
        float tSec = normalizedSec(pt);
        float impSec = impactStartSec();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float breachAmp = breachJoltTicks > 0 ? ((breachJoltTicks / 10.0F) * 3.8F) : 0.0F;

        if (!fullMode) {
            float durSec = Math.max(2.0F, totalTicks / 20.0F);
            float u = Mth.clamp(tSec / durSec, 0.0F, 1.0F);
            if (hasPodAnchor && u < 0.75F) {
                double dx = lastPodX - event.getCamera().getPosition().x;
                double dy = (lastPodY + 1.0D) - event.getCamera().getPosition().y;
                double dz = lastPodZ - event.getCamera().getPosition().z;
                double horiz = Math.sqrt(dx * dx + dz * dz);
                if (horiz > 0.5D) {
                    float desiredYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                    float desiredPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
                    float blend = (float) Math.sin((u / 0.75F) * Math.PI) * 0.42F;
                    event.setYaw(Mth.rotLerp(blend, event.getYaw(), desiredYaw));
                    event.setPitch(Mth.clamp(Mth.lerp(blend, event.getPitch(), desiredPitch), -89.0F, 89.0F));
                }
            }
            if (impactFired) {
                float shakeDecay = Math.max(0.0F, 1.0F - (u - 0.60F) / 0.40F);
                float amp = shakeDecay * shakeDecay * 2.8F;
                event.setYaw(event.getYaw() + (float) Math.sin(time * 48.0F) * amp);
                event.setPitch(Mth.clamp(event.getPitch() + (float) Math.cos(time * 54.0F) * amp * 0.8F, -89.0F, 89.0F));
                event.setRoll(event.getRoll() + (float) Math.sin(time * 39.0F) * amp * 0.9F);
            }
            return;
        }

        Entity pod = mc.level.getEntity(podEntityId);
        double px = pod != null ? Mth.lerp(pt, pod.xo, pod.getX()) : lastPodX;
        double py = pod != null ? Mth.lerp(pt, pod.yo, pod.getY()) : lastPodY;
        double pz = pod != null ? Mth.lerp(pt, pod.zo, pod.getZ()) : lastPodZ;
        float podYaw = pod != null ? pod.getYRot() : savedBaseYaw;

        if (tSec < 1.1F) {
            // 0.0-1.1s: Locked cleanly at real visor slit center (py+1.98); pod hidden locally so steel NEVER clips!
            float rumble = 0.85F + 0.45F * tSec + breachAmp * 0.6F;
            float yr = podYaw * Mth.DEG_TO_RAD;
            double ex = px - Math.sin(yr) * 0.68D;
            double ey = py + 1.98D;
            double ez = pz + Math.cos(yr) * 0.68D;
            lastCamX = ex;
            lastCamY = ey;
            lastCamZ = ez;
            hasLastCamPos = true;
            setCameraPositionSafe(event.getCamera(), ex, ey, ez, false);
            event.setYaw(podYaw + (float) Math.sin(time * 42.0F) * rumble);
            event.setPitch(Mth.clamp(14.0F + (float) Math.cos(time * 51.0F) * rumble * 0.9F, -85.0F, 85.0F));
            event.setRoll((float) Math.sin(time * 35.0F) * rumble * 1.1F);
        } else if (tSec < impSec) {
            // 1.1s+: Crisp snap straight to detached=true at SAFE distance >= 2.6m high-diagonal!
            float orbitSpan = Math.max(1.0F, impSec - 1.1F);
            float orbitT = Mth.clamp((tSec - 1.1F) / orbitSpan, 0.0F, 1.0F);
            float mistT = Mth.clamp((tSec - (impSec - 2.2F)) / 2.2F, 0.0F, 1.0F);
            float smoothPull = 1.0F - (float) Math.pow(1.0F - orbitT, 2.0D);

            boolean enclosedShaft = isEnclosedDropShaft(mc, px, py + 1.8D, pz);
            double maxOrbitDist = enclosedShaft ? SHAFT_CHASE_MAX_DIST : 12.8D;
            double dist = Math.max(2.6D, Mth.lerp(smoothPull, 2.6D, maxOrbitDist) - mistT * (enclosedShaft ? 0.35D : 3.4D));

            double orbitAngleDeg = savedBaseYaw + 24.0F + orbitT * (enclosedShaft ? 160.0F : 205.0F) + mistT * 24.0F;
            double rad = Math.toRadians(orbitAngleDeg);
            double elevY = enclosedShaft
                    ? Mth.lerp(smoothPull, 2.9D, 4.4D) - mistT * 0.55D
                    : Mth.lerp(smoothPull, 2.6D, 5.4D) - mistT * 1.8D;

            Vec3 pivot = new Vec3(px, py + 1.6D, pz);
            Vec3 desired = new Vec3(px + Math.sin(rad) * dist, py + elevY, pz - Math.cos(rad) * dist);
            Vec3 safe = clampAndElevateOutsideHull(mc, pivot, desired, px, py, pz);
            lastCamX = safe.x;
            lastCamY = safe.y;
            lastCamZ = safe.z;
            hasLastCamPos = true;
            setCameraPositionSafe(event.getCamera(), safe.x, safe.y, safe.z, true);

            double dx = px - safe.x;
            double dy = (py + 1.25D) - safe.y;
            double dz = pz - safe.z;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float orbitYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
            float orbitPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.35D, horiz)));

            float windJitter = (0.35F + 0.50F * smoothPull) * (1.0F + mistT * 0.45F) + breachAmp;
            event.setYaw(orbitYaw + (float) Math.sin(time * 27.0F) * windJitter * 0.7F);
            event.setPitch(Mth.clamp(orbitPitch + (float) Math.cos(time * 31.0F) * windJitter * 0.6F, -85.0F, 85.0F));
            event.setRoll((float) Math.sin(time * 18.0F) * (1.2F + breachAmp * 0.6F));
        } else {
            // Final 1.5s: Violent slam impact -> smooth settle behind player
            float u = Mth.clamp((tSec - impSec) / 1.5F, 0.0F, 1.0F);
            float settle = u * u * (3.0F - 2.0F * u);
            float shakeDecay = (1.0F - u);
            float amp = shakeDecay * shakeDecay * 5.2F + breachAmp * 0.4F;

            Vec3 playerEye = mc.player.getEyePosition(pt);
            double startCamX = hasLastCamPos ? lastCamX : (px + 2.8D);
            double startCamY = hasLastCamPos ? lastCamY : (py + 3.4D);
            double startCamZ = hasLastCamPos ? lastCamZ : (pz - 2.8D);

            Vec3 desired = new Vec3(
                    Mth.lerp(settle, startCamX, playerEye.x),
                    Mth.lerp(settle, startCamY, playerEye.y),
                    Mth.lerp(settle, startCamZ, playerEye.z)
            );
            Vec3 clamped = clampCameraToWalls(mc, playerEye, desired);
            setCameraPositionSafe(event.getCamera(), clamped.x, clamped.y, clamped.z, settle < 0.78F);

            double dx = px - clamped.x;
            double dy = (py + 1.2D) - clamped.y;
            double dz = pz - clamped.z;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float impactYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
            float impactPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.35D, horiz)));

            event.setYaw(Mth.rotLerp(settle, impactYaw, event.getYaw()) + (float) Math.sin(time * 62.0F) * amp);
            event.setPitch(Mth.clamp(Mth.lerp(settle, impactPitch, event.getPitch()) + (float) Math.cos(time * 68.0F) * amp * 0.85F, -89.0F, 89.0F));
            event.setRoll(event.getRoll() + (float) Math.sin(time * 47.0F) * amp * 1.15F);
        }
    }

    /**
     * Clamps camera against solid shaft walls, and if horizontal distance to the pod center drops
     * below {@code MIN_HULL_CLEARANCE (2.2m)}, elevates camera Y straight up along the shaft axis
     * so it NEVER penetrates the pod's 1.8m hull!
     */
    private static Vec3 clampAndElevateOutsideHull(Minecraft mc, Vec3 pivot, Vec3 desired,
                                                   double px, double py, double pz) {
        Vec3 clamped = clampCameraToWalls(mc, pivot, desired);
        double horiz = Math.hypot(clamped.x - px, clamped.z - pz);
        if (horiz < MIN_HULL_CLEARANCE) {
            double extraY = (MIN_HULL_CLEARANCE - horiz) * 1.45D + 0.9D;
            Vec3 lifted = new Vec3(clamped.x, Math.max(clamped.y, py + 2.85D) + extraY, clamped.z);
            Vec3 safeLifted = clampCameraToWalls(mc, new Vec3(clamped.x, py + 2.85D, clamped.z), lifted);
            return new Vec3(safeLifted.x, Math.max(py + 2.85D, safeLifted.y), safeLifted.z);
        }
        return clamped;
    }

    private static boolean isEnclosedDropShaft(Minecraft mc, double px, double py, double pz) {
        if (mc.level == null || mc.player == null) return false;
        Vec3 origin = new Vec3(px, py, pz);
        int solidWalls = 0;
        double probe = 6.2D;
        double[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (double[] d : dirs) {
            Vec3 end = new Vec3(px + d[0] * probe, py, pz + d[1] * probe);
            BlockHitResult hit = mc.level.clip(new ClipContext(
                    origin, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK) {
                solidWalls++;
            }
        }
        return solidWalls >= 2;
    }

    private static Vec3 clampCameraToWalls(Minecraft mc, Vec3 pivot, Vec3 desired) {
        if (mc.level == null || mc.player == null) return desired;
        Vec3 delta = desired.subtract(pivot);
        double len = delta.length();
        if (len < 0.05D) return desired;
        BlockHitResult hit = mc.level.clip(new ClipContext(
                pivot, desired, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            double hitDist = hit.getLocation().distanceTo(pivot);
            double safeDist = Math.max(0.25D, hitDist - WALL_MARGIN);
            return pivot.add(delta.scale(safeDist / len));
        }
        return desired;
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!active || !fullMode) return;
        float tSec = normalizedSec((float) event.getPartialTick());
        float impSec = impactStartSec();
        double boost = 0.0D;
        if (tSec >= 1.1F && tSec < impSec) {
            float u = (tSec - 1.1F) / Math.max(1.0F, impSec - 1.1F);
            boost = Math.sin(u * Math.PI) * 14.0D;
        } else if (tSec >= impSec) {
            float u = Mth.clamp((tSec - impSec) / 1.5F, 0.0F, 1.0F);
            boost = (1.0F - u) * -6.0D;
        }
        if (breachJoltTicks > 0) {
            boost -= (breachJoltTicks / 10.0D) * 8.0D;
        }
        event.setFOV(Mth.clamp(event.getFOV() + boost, 40.0D, 120.0D));
    }

    private static float getTealMistStrength(float pt) {
        if (!active || !fullMode || !tealFogEnabled) return 0.0F;
        float tSec = normalizedSec(pt);
        float impSec = impactStartSec();
        if (cavernChainMode && lastObservedBreachIdx >= 3) {
            if (tSec >= impSec) return Mth.clamp(1.0F - (tSec - impSec) / 1.5F, 0.0F, 1.0F);
            return 0.92F;
        }
        if (tSec < impSec - 2.5F) return 0.0F;
        if (tSec < impSec) return Mth.clamp((tSec - (impSec - 2.5F)) / 2.5F, 0.0F, 1.0F);
        return Mth.clamp(1.0F - (tSec - impSec) / 1.5F, 0.0F, 1.0F);
    }

    private static float getShaftDustStrength(float pt) {
        if (!active || !fullMode || !cavernChainMode) return 0.0F;
        float tSec = normalizedSec(pt);
        if (tSec < 1.1F || lastObservedBreachIdx >= 3 || tSec >= impactStartSec() - 2.0F) return 0.0F;
        return 0.72F;
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        float pt = (float) event.getPartialTick();
        float mist = getTealMistStrength(pt);
        float dust = getShaftDustStrength(pt);
        if (mist > 0.01F) {
            float blend = mist * 0.85F;
            event.setRed(Mth.lerp(blend, event.getRed(), 0.04F));
            event.setGreen(Mth.lerp(blend, event.getGreen(), 0.21F));
            event.setBlue(Mth.lerp(blend, event.getBlue(), 0.25F));
        } else if (dust > 0.01F) {
            event.setRed(Mth.lerp(dust, event.getRed(), 0.18F));
            event.setGreen(Mth.lerp(dust, event.getGreen(), 0.12F));
            event.setBlue(Mth.lerp(dust, event.getBlue(), 0.07F));
        }
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        float pt = (float) event.getPartialTick();
        float strength = Math.max(getTealMistStrength(pt), getShaftDustStrength(pt));
        if (strength <= 0.01F) return;
        event.setNearPlaneDistance(Mth.lerp(strength, event.getNearPlaneDistance(), 2.5F));
        event.setFarPlaneDistance(Mth.lerp(strength, event.getFarPlaneDistance(), 24.0F));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;

        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float tSec = normalizedSec(pt);
        float impSec = impactStartSec();

        RenderSystem.enableBlend();
        if (!fullMode) {
            if (impactFired) {
                float u = Mth.clamp(tSec / Math.max(2.0F, totalTicks / 20.0F), 0.0F, 1.0F);
                float flash = Math.max(0.0F, 1.0F - (u - 0.60F) / 0.30F);
                int alpha = Math.round(flash * 48.0F);
                if (alpha > 2) g.fill(0, 0, w, h, (alpha << 24) | 0xCBE8EE);
            }
            RenderSystem.disableBlend();
            return;
        }

        // V28 rock breach dust flash (alpha 95 -> 0) beneath subtitles
        if (breachJoltTicks > 0) {
            int ba = Math.round((breachJoltTicks / 10.0F) * 95.0F);
            if (ba > 2) g.fill(0, 0, w, h, (ba << 24) | 0xB8A58C);
        }

        float mist = getTealMistStrength(pt);
        if (mist > 0.02F) {
            int topA = Math.round(mist * 46.0F);
            int botA = Math.round(mist * 115.0F);
            g.fillGradient(0, 0, w, h, (topA << 24) | 0x0A333B, (botA << 24) | 0x0E4E58);
        }

        if (tSec >= impSec && tSec < impSec + 0.85F) {
            float f = 1.0F - (tSec - impSec) / 0.85F;
            int a = Math.round(f * f * 155.0F);
            if (a > 2) g.fill(0, 0, w, h, (a << 24) | 0xBFD7DC);
        }
        RenderSystem.disableBlend();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!active || !fullMode) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;

        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float tSec = normalizedSec(pt);
        float impSec = impactStartSec();

        RenderSystem.enableBlend();
        // 1. Dark riveted 5-bar pod viewport overlay (0.0-1.1s hold -> crisp fade 1.1-1.35s)
        if (tSec < 1.35F) {
            float alpha01 = tSec < 1.1F ? 1.0F : (1.0F - (tSec - 1.1F) / 0.25F);
            renderBarredViewportHud(g, w, h, Mth.clamp(alpha01, 0.0F, 1.0F));
        }

        // 1b. Slick 0.25s visor shutter-blink (0.98-1.23s) softening the visor-to-chase cinema cut!
        if (tSec >= 0.98F && tSec <= 1.23F) {
            float phase = (tSec - 0.98F) / 0.25F;
            float pulse = (float) Math.sin(phase * Math.PI);
            int shutterA = Math.round(pulse * 225.0F);
            if (shutterA > 2) {
                g.fill(0, 0, w, h, (shutterA << 24) | 0x050C12);
                int slitA = Math.round(pulse * 120.0F);
                g.fill(0, h / 2 - 1, w, h / 2 + 1, (slitA << 24) | 0x35D0FF);
            }
        }

        // 2. Wind / dust streaks during pullback descent
        if (tSec >= 1.1F && tSec < impSec) {
            float wind01 = Mth.clamp(Math.min((tSec - 1.1F) / 0.6F, (impSec - tSec) / 0.6F), 0.0F, 1.0F);
            renderWindStreaks(g, w, h, tSec, wind01);
        }

        // 3. Diegetic corner altitude telemetry
        renderAltitudeTelemetry(g, mc.font, w, h, tSec, impSec);
        RenderSystem.disableBlend();
    }

    private static void renderAltitudeTelemetry(GuiGraphics g, Font font, int w, int h, float tSec, float impSec) {
        int altMeters;
        if (impactFired || tSec >= impSec) {
            altMeters = 0;
        } else if (hasPodAnchor) {
            altMeters = Math.max(0, (int) Math.round(lastPodY - targetPos.getY()));
        } else {
            altMeters = Math.max(0, Math.round((1.0F - Mth.clamp(tSec / Math.max(1.0F, impSec), 0.0F, 1.0F)) * 56.0F));
        }
        String label = (impactFired || tSec >= impSec)
                ? "ALT 0m // IMPACT"
                : (cavernChainMode
                    ? String.format(Locale.ROOT, "ALT %dm // BREACH %d/3", altMeters, Math.min(3, lastObservedBreachIdx))
                    : String.format(Locale.ROOT, "ALT %dm // %s", altMeters, variant.toUpperCase(Locale.ROOT)));
        int accentRgb = (impactFired || tSec >= impSec) ? 0xFF3B4E
                : (altMeters <= 16 ? 0xFFB020 : ("supply".equals(variant) ? 0xA6FF4D : 0x2EE6FF));

        int tw = font.width(label);
        int pw = tw + 14;
        int ph = 14;
        int px = w - pw - 14;
        int py = 14;
        if (tSec < 1.1F) {
            px = Math.round(w * 0.86F) - pw - 10;
            py = Math.round(h * 0.71F) - ph - 8;
        }
        g.fill(px, py, px + pw, py + ph, 0xB80B1118);
        g.renderOutline(px, py, pw, ph, NexusUiKit.withAlpha(accentRgb, 195));
        g.fill(px, py, px + 2, py + ph, (0xFF << 24) | accentRgb);
        g.drawString(font, label, px + 8, py + 3, (0xFF << 24) | accentRgb, true);
    }

    private static void renderBarredViewportHud(GuiGraphics g, int w, int h, float alpha01) {
        int iron = NexusUiKit.withAlpha(0x10151B, Math.round(246 * alpha01));
        int bezel = NexusUiKit.withAlpha(0x232B34, Math.round(240 * alpha01));
        int rivet = NexusUiKit.withAlpha(0x4E5A68, Math.round(210 * alpha01));
        int ledCol = "supply".equals(variant) ? 0xA6FF4D : ("rust".equals(variant) ? 0xFFB020 : 0x2EE6FF);
        int led = NexusUiKit.withAlpha(ledCol, Math.round(215 * alpha01));

        int slitTop = Math.round(h * 0.27F);
        int slitBot = Math.round(h * 0.71F);
        int slitLeft = Math.round(w * 0.14F);
        int slitRight = Math.round(w * 0.86F);

        g.fill(0, 0, w, slitTop, iron);
        g.fill(0, slitBot, w, h, iron);
        g.fill(0, slitTop, slitLeft, slitBot, iron);
        g.fill(slitRight, slitTop, w, slitBot, iron);

        g.fill(slitLeft - 6, slitTop - 6, slitRight + 6, slitTop, bezel);
        g.fill(slitLeft - 6, slitBot, slitRight + 6, slitBot + 6, bezel);
        g.fill(slitLeft - 6, slitTop, slitLeft, slitBot, bezel);
        g.fill(slitRight, slitTop, slitRight + 6, slitBot, bezel);

        int spanW = slitRight - slitLeft;
        int barHalf = Math.max(4, w / 160);
        for (int i = 1; i <= 5; i++) {
            int bx = slitLeft + Math.round((spanW * i) / 6.0F);
            g.fill(bx - barHalf, slitTop, bx + barHalf, slitBot, iron);
            g.fill(bx - barHalf + 1, slitTop, bx - barHalf + 2, slitBot, bezel);
        }

        int rivetStep = Math.max(24, spanW / 12);
        for (int rx = slitLeft; rx <= slitRight; rx += rivetStep) {
            g.fill(rx - 1, slitTop - 4, rx + 2, slitTop - 1, rivet);
            g.fill(rx - 1, slitBot + 1, rx + 2, slitBot + 4, rivet);
        }
        g.fill(slitLeft + 14, slitBot + 12, slitLeft + 54, slitBot + 15, led);
        g.fill(slitRight - 54, slitBot + 12, slitRight - 14, slitBot + 15, led);
    }

    private static void renderWindStreaks(GuiGraphics g, int w, int h, float tSec, float intensity) {
        int lineCount = 16;
        int a = Math.round(intensity * 78.0F);
        if (a <= 2) return;
        int col = (a << 24) | 0xCBEFFF;
        for (int i = 0; i < lineCount; i++) {
            int x = ((i * 97 + Math.round(tSec * 23.0F)) % w);
            if (x > w * 0.24F && x < w * 0.76F && i % 3 != 0) continue;
            float speed = 1.6F + (i % 4) * 0.55F;
            int y0 = Math.round(((i * 53.0F - tSec * 360.0F * speed) % (h + 120) + (h + 120)) % (h + 120)) - 60;
            int len = 28 + (i % 5) * 14;
            g.fill(x, y0, x + 1, y0 + len, col);
        }
    }

    private static void setCameraPositionSafe(Camera cam, double x, double y, double z, boolean detached) {
        if (!camReflectInit) {
            camReflectInit = true;
            try {
                camSetPosMethod = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                camSetPosMethod.setAccessible(true);
            } catch (Throwable t) {
                camSetPosMethod = null;
                logCameraReflectFailureOnce("lookup Camera.setPosition(double,double,double)", t);
            }
            try {
                camDetachedField = Camera.class.getDeclaredField("detached");
                camDetachedField.setAccessible(true);
            } catch (Throwable t) {
                camDetachedField = null;
                logCameraReflectFailureOnce("lookup Camera.detached", t);
            }
        }
        try {
            if (camDetachedField != null) camDetachedField.setBoolean(cam, detached);
            if (camSetPosMethod != null) camSetPosMethod.invoke(cam, x, y, z);
        } catch (Throwable t) {
            logCameraReflectFailureOnce("invoke Camera reflection override", t);
        }
    }

    private static void logCameraReflectFailureOnce(String step, Throwable t) {
        if (!camReflectErrorLogged) {
            camReflectErrorLogged = true;
            LOGGER.warn("[BaseNexus] DropPodCinematicClient failed to {} ({}): falling back to angle/FOV camera only.",
                    step, t.toString());
        }
    }
}
