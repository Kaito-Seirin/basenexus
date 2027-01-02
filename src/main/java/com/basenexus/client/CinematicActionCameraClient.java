package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * V28 Hybrid Cinematic Action Camera (client-only, zero server imports):
 * <ul>
 *   <li><b>3rd-person wall-clamped story orbits</b> (auto-yields to {@link DropPodCinematicClient}):
 *       {@code cryo_wakeup} (4.8s front-diagonal), {@code seed_zero_pickup} (3.2s over-shoulder sling arc),
 *       {@code seed_zero_deploy} (3.6s dramatic low-angle kneel/deploy).</li>
 *   <li><b>1st-person tactile camera feel</b> (paired with {@code FirstPersonMode.THIRD_PERSON_MODEL} arms):
 *       {@code bulkhead_pry} (skipped if {@link PrologueCinematicsClient#isPryingBulkhead()} already drives roll),
 *       {@code thermal_cutter_use}, and {@code hacking_device_use}.</li>
 * </ul>
 * Instant ESC skip + safe abort on screen open, death, logout, or null player/level.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class CinematicActionCameraClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double WALL_MARGIN = 0.35D;
    private static final double MIN_HEAD_CLEAR_DIST = 1.15D;

    private enum StoryBeat {
        CRYO_WAKEUP("cryo_wakeup", 96),         // 4.8s
        SEED_ZERO_PICKUP("seed_zero_pickup", 64), // 3.2s
        SEED_ZERO_DEPLOY("seed_zero_deploy", 72); // 3.6s

        final String animId;
        final int durationTicks;

        StoryBeat(String animId, int durationTicks) {
            this.animId = animId;
            this.durationTicks = durationTicks;
        }

        @Nullable
        static StoryBeat fromAnimId(String id) {
            for (StoryBeat b : values()) {
                if (b.animId.equals(id)) return b;
            }
            return null;
        }
    }

    @Nullable
    private static StoryBeat activeStory = null;
    private static int storyElapsed = 0;
    private static int prevStoryElapsed = 0;
    private static float savedBaseYaw = 0.0F;

    @Nullable
    private static String activeTactile = null;
    private static int tactileRemaining = 0;
    private static int tactileTotal = 1;
    private static int prevTactileRemaining = 0;

    // Guarded Camera reflection (Mojang official runtime names in NeoForge 1.21.1)
    private static boolean camReflectInit = false;
    private static boolean camReflectErrorLogged = false;
    @Nullable
    private static Method camSetPosMethod = null;
    @Nullable
    private static Field camDetachedField = null;

    private CinematicActionCameraClient() {}

    public static void startForAnim(@Nullable String animId) {
        if (animId == null || animId.isBlank()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || !mc.player.isAlive()) return;
        if (DropPodCinematicClient.isActive()) return;

        StoryBeat beat = StoryBeat.fromAnimId(animId);
        if (beat != null) {
            if (mc.screen != null) return;
            if (activeStory == beat && storyElapsed < beat.durationTicks - 6) return;
            activeStory = beat;
            storyElapsed = 0;
            prevStoryElapsed = 0;
            savedBaseYaw = mc.player.getYRot();
            activeTactile = null;
            tactileRemaining = 0;
            prevTactileRemaining = 0;
            return;
        }

        switch (animId) {
            case "bulkhead_pry" -> startTactile("bulkhead_pry", 48);
            case "thermal_cutter_use" -> startTactile("thermal_cutter_use", 26);
            case "hacking_device_use" -> startTactile("hacking_device_use", 24);
            default -> {}
        }
    }

    private static void startTactile(String id, int ticks) {
        if (activeStory != null) return;
        activeTactile = id;
        tactileTotal = Math.max(8, ticks);
        tactileRemaining = tactileTotal;
        prevTactileRemaining = tactileTotal;
    }

    public static void stopForAnim(@Nullable String animId) {
        if (animId == null) {
            abort();
            return;
        }
        if (activeStory != null && activeStory.animId.equals(animId)) {
            abortStory();
        }
        if (activeTactile != null && activeTactile.equals(animId)) {
            activeTactile = null;
            tactileRemaining = 0;
            prevTactileRemaining = 0;
        }
    }

    public static void abortStory() {
        activeStory = null;
        storyElapsed = 0;
        prevStoryElapsed = 0;
    }

    public static void abort() {
        abortStory();
        activeTactile = null;
        tactileRemaining = 0;
        prevTactileRemaining = 0;
    }

    public static boolean isStoryCameraActive() {
        return activeStory != null && !DropPodCinematicClient.isActive();
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        if (activeStory == null) return;
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && event.getAction() == GLFW.GLFW_PRESS) {
            abortStory();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        abort();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || !mc.player.isAlive()) {
            abort();
            return;
        }
        if (DropPodCinematicClient.isActive()) {
            abort();
            return;
        }
        if (mc.isPaused()) return;

        if (activeStory != null) {
            if (mc.screen != null) {
                abortStory();
            } else {
                prevStoryElapsed = storyElapsed;
                storyElapsed++;
                if (storyElapsed >= activeStory.durationTicks) {
                    abortStory();
                }
            }
        }

        if (tactileRemaining > 0) {
            prevTactileRemaining = tactileRemaining;
            tactileRemaining--;
            if (tactileRemaining <= 0) {
                activeTactile = null;
                prevTactileRemaining = 0;
            }
        }
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (DropPodCinematicClient.isActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || !mc.player.isAlive() || mc.screen != null) {
            abort();
            return;
        }

        float pt = (float) event.getPartialTick();
        if (activeStory != null) {
            applyStoryCamera(mc, event, activeStory, pt);
            return;
        }
        if (activeTactile != null && tactileRemaining > 0) {
            applyFirstPersonTactile(event, activeTactile, pt);
        }
    }

    private static void applyStoryCamera(Minecraft mc, ViewportEvent.ComputeCameraAngles event,
                                         StoryBeat beat, float pt) {
        float interp = Mth.lerp(pt, prevStoryElapsed, storyElapsed);
        float u = Mth.clamp(interp / Math.max(1.0F, (float) beat.durationTicks), 0.0F, 1.0F);
        float easeIn = smoothstep(Mth.clamp(u / 0.14F, 0.0F, 1.0F));
        float easeOut = 1.0F - smoothstep(Mth.clamp((u - 0.80F) / 0.20F, 0.0F, 1.0F));
        float blend = easeIn * easeOut;
        if (blend <= 0.002F) return;

        double px = Mth.lerp(pt, mc.player.xo, mc.player.getX());
        double py = Mth.lerp(pt, mc.player.yo, mc.player.getY());
        double pz = Mth.lerp(pt, mc.player.zo, mc.player.getZ());
        Vec3 playerEye = mc.player.getEyePosition(pt);
        Vec3 pivot = new Vec3(px, py + 1.25D, pz);

        double yawOffsetDeg;
        double dist;
        double camHeightOffset;
        double lookHeightOffset;
        float subtleRoll = 0.0F;

        switch (beat) {
            case CRYO_WAKEUP -> {
                // Front-diagonal sweep watching player climb out of cryo pod & scan left/right
                yawOffsetDeg = Mth.lerp(u, 152.0D, 118.0D);
                dist = 2.65D + Math.sin(u * Math.PI) * 0.65D;
                camHeightOffset = Mth.lerp(u, 1.55D, 1.85D);
                lookHeightOffset = 1.28D;
                subtleRoll = (float) Math.sin(u * Math.PI * 2.0D) * 1.1F * blend;
            }
            case SEED_ZERO_PICKUP -> {
                // Over-shoulder arc watching player scoop Seed-Zero & sling it onto back
                yawOffsetDeg = Mth.lerp(smoothstep(u), -34.0D, 48.0D);
                dist = 2.15D + Math.sin(u * Math.PI) * 0.55D;
                camHeightOffset = Mth.lerp(u, 1.62D, 1.78D);
                lookHeightOffset = 1.22D;
                subtleRoll = (float) Math.sin(u * Math.PI) * 1.3F * blend;
            }
            case SEED_ZERO_DEPLOY -> {
                // Dramatic low-angle hero sweep watching player kneel, enter code, deploy T0 crystal
                yawOffsetDeg = Mth.lerp(smoothstep(u), -128.0D, -94.0D);
                dist = 2.55D + Math.sin(u * Math.PI) * 0.45D;
                camHeightOffset = Mth.lerp(u, 0.86D, 1.42D);
                lookHeightOffset = 0.92D;
                subtleRoll = (float) Math.sin(u * Math.PI * 1.5D) * 1.2F * blend;
            }
            default -> {
                return;
            }
        }

        double rad = Math.toRadians(savedBaseYaw + yawOffsetDeg);
        // Minecraft forward vector is (-sin(yaw), 0, cos(yaw))
        double dxDir = -Math.sin(rad);
        double dzDir = Math.cos(rad);
        Vec3 targetCam = new Vec3(px + dxDir * dist, py + camHeightOffset, pz + dzDir * dist);
        Vec3 clamped = clampCameraToWalls(mc, pivot, targetCam);

        double cx = Mth.lerp(blend, playerEye.x, clamped.x);
        double cy = Mth.lerp(blend, playerEye.y, clamped.y);
        double cz = Mth.lerp(blend, playerEye.z, clamped.z);
        setCameraPositionSafe(event.getCamera(), cx, cy, cz, blend > 0.12F);

        double ldx = px - clamped.x;
        double ldy = (py + lookHeightOffset) - clamped.y;
        double ldz = pz - clamped.z;
        double horiz = Math.sqrt(ldx * ldx + ldz * ldz);
        float lookYaw = (float) Math.toDegrees(Math.atan2(ldz, ldx)) - 90.0F;
        float lookPitch = (float) -Math.toDegrees(Math.atan2(ldy, Math.max(0.25D, horiz)));

        event.setYaw(Mth.rotLerp(blend, event.getYaw(), lookYaw));
        event.setPitch(Mth.clamp(Mth.lerp(blend, event.getPitch(), lookPitch), -85.0F, 85.0F));
        event.setRoll(event.getRoll() + subtleRoll);
    }

    private static void applyFirstPersonTactile(ViewportEvent.ComputeCameraAngles event, String id, float pt) {
        float interp = Mth.lerp(pt, prevTactileRemaining, tactileRemaining);
        float prog = Mth.clamp(1.0F - (interp / Math.max(1.0F, (float) tactileTotal)), 0.0F, 1.0F);
        float env = (float) Math.sin(prog * Math.PI);
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

        switch (id) {
            case "bulkhead_pry" -> {
                // Skip if PrologueCinematicsClient already drives the authoritative pry roll tug
                if (PrologueCinematicsClient.isPryingBulkhead()) return;
                float roll = (float) Math.sin(prog * Math.PI * 5.0D) * 1.4F * env;
                float pitch = prog < 0.65F
                        ? 2.8F * env
                        : -2.2F * (float) Math.sin(((prog - 0.65F) / 0.35F) * Math.PI);
                event.setRoll(event.getRoll() + roll);
                event.setPitch(Mth.clamp(event.getPitch() + pitch, -89.0F, 89.0F));
            }
            case "thermal_cutter_use" -> {
                // Subtle arc-start recoil kick + high-frequency plasma tremble
                float kick = prog < 0.18F ? -0.75F * (float) Math.sin((prog / 0.18F) * Math.PI) : 0.0F;
                float tremP = (float) Math.sin(time * 34.0F) * 0.40F * env;
                float tremR = (float) Math.cos(time * 29.0F) * 0.45F * env;
                event.setPitch(Mth.clamp(event.getPitch() + kick + tremP, -89.0F, 89.0F));
                event.setRoll(event.getRoll() + tremR);
            }
            case "hacking_device_use" -> {
                // Delicate key-tap pitch cadence + focused lean tilt
                float tap = (float) Math.sin(prog * Math.PI * 6.0D) * 0.50F * env;
                float tilt = 0.85F * env;
                event.setPitch(Mth.clamp(event.getPitch() + tap, -89.0F, 89.0F));
                event.setRoll(event.getRoll() + tilt);
            }
            default -> {}
        }
    }

    private static Vec3 clampCameraToWalls(Minecraft mc, Vec3 pivot, Vec3 desired) {
        if (mc.level == null || mc.player == null) return desired;
        Vec3 delta = desired.subtract(pivot);
        double len = delta.length();
        if (len < 0.05D) return desired;
        BlockHitResult hit = mc.level.clip(new ClipContext(
                pivot, desired, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return desired;

        double safeDist = Math.max(0.25D, hit.getLocation().distanceTo(pivot) - WALL_MARGIN);
        Vec3 pulled = pivot.add(delta.scale(safeDist / len));
        // If cramped wall forces camera too close to head, elevate smoothly above shoulder
        if (safeDist < MIN_HEAD_CLEAR_DIST) {
            Vec3 liftTarget = new Vec3(pulled.x, pivot.y + 0.72D, pulled.z);
            BlockHitResult ceil = mc.level.clip(new ClipContext(
                    pulled, liftTarget, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            pulled = ceil.getType() == HitResult.Type.BLOCK
                    ? new Vec3(pulled.x, Math.max(pulled.y, ceil.getLocation().y - WALL_MARGIN), pulled.z)
                    : liftTarget;
        }
        return pulled;
    }

    private static float smoothstep(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static void setCameraPositionSafe(Camera cam, double x, double y, double z, boolean detached) {
        if (!camReflectInit) {
            camReflectInit = true;
            try {
                camSetPosMethod = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                camSetPosMethod.setAccessible(true);
            } catch (Throwable t) {
                camSetPosMethod = null;
                logReflectOnce("lookup Camera.setPosition", t);
            }
            try {
                camDetachedField = Camera.class.getDeclaredField("detached");
                camDetachedField.setAccessible(true);
            } catch (Throwable t) {
                camDetachedField = null;
                logReflectOnce("lookup Camera.detached", t);
            }
        }
        try {
            if (camDetachedField != null) {
                camDetachedField.setBoolean(cam, detached);
            }
            if (camSetPosMethod != null) {
                camSetPosMethod.invoke(cam, x, y, z);
            }
        } catch (Throwable t) {
            logReflectOnce("invoke Camera reflection", t);
        }
    }

    private static void logReflectOnce(String step, Throwable t) {
        if (!camReflectErrorLogged) {
            camReflectErrorLogged = true;
            LOGGER.warn("[BaseNexus] CinematicActionCameraClient failed to {} ({}): using angle-only fallback.",
                    step, t.toString());
        }
    }
}
