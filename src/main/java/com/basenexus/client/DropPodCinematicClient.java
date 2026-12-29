package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.anim.NexusPlayerAnimController;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.entity.DropPodEntity;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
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

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * V26 Drop-Pod Descent Cinema (client-only, zero hard server imports):
 * <ul>
 *   <li><b>Full mode (~14–15s, Site-02 shaft drop):</b>
 *       {@code 0.0–1.0s} dark riveted 5-bar viewport interior ->
 *       {@code 1.0–11.5s} dynamic 3rd-person orbit pullback tracking falling pods + FOV rush & wind streaks ->
 *       {@code 11.5–13.5s} teal subterranean mist fog transition ->
 *       {@code 13.5–15.0s} violent slam impact shake, debris burst, settle behind player & {@code drop_pod_land}!</li>
 *   <li><b>Fast mode (~4–5s, repeat/support/supply drops):</b> brief glance/shake without hijacking controls long.</li>
 * </ul>
 * Aborts cleanly on ESC, screen open, disconnect, death, or null player.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class DropPodCinematicClient {
    private static final float FULL_TIMELINE_SEC = 15.0F;

    private static boolean active = false;
    private static boolean fullMode = false;
    private static boolean tealFogEnabled = false;
    private static int podEntityId = -1;
    private static String variant = "aegis";
    private static BlockPos targetPos = BlockPos.ZERO;
    private static int elapsedTicks = 0;
    private static int prevElapsedTicks = 0;
    private static int totalTicks = 280;
    private static boolean impactFired = false;

    private static double startX = 0.0D, startY = 0.0D, startZ = 0.0D;
    private static double lastPodX = 0.0D, lastPodY = 0.0D, lastPodZ = 0.0D;
    private static boolean hasPodAnchor = false;
    private static float savedBaseYaw = 0.0F;

    // Guarded Camera reflection (Mojang names at runtime in NeoForge 1.21.1)
    private static boolean camReflectInit = false;
    @Nullable
    private static Method camSetPosMethod = null;
    @Nullable
    private static Field camDetachedField = null;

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
        savedBaseYaw = mc.player.getYRot();

        Entity pod = mc.level.getEntity(entityId);
        if (pod != null) {
            startX = lastPodX = pod.getX();
            startY = lastPodY = pod.getY();
            startZ = lastPodZ = pod.getZ();
            hasPodAnchor = true;
        } else {
            startX = lastPodX = targetPos.getX() + 0.5D;
            startY = lastPodY = targetPos.getY() + (full ? 52.0D : 44.0D);
            startZ = lastPodZ = targetPos.getZ() + 0.5D;
            hasPodAnchor = true;
        }
    }

    public static void abort() {
        active = false;
        fullMode = false;
        tealFogEnabled = false;
        podEntityId = -1;
        elapsedTicks = 0;
        prevElapsedTicks = 0;
        impactFired = false;
        hasPodAnchor = false;
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isFullMode() {
        return active && fullMode;
    }

    public static boolean isTracking(int entityId) {
        return active && podEntityId == entityId;
    }

    private static float normalizedSec(float partialTick) {
        float interp = Mth.lerp(partialTick, prevElapsedTicks, elapsedTicks);
        float frac = Mth.clamp(interp / Math.max(1.0F, (float) totalTicks), 0.0F, 1.0F);
        return fullMode ? frac * FULL_TIMELINE_SEC : frac * (totalTicks / 20.0F);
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

        Entity pod = mc.level.getEntity(podEntityId);
        if (pod != null) {
            lastPodX = pod.getX();
            lastPodY = pod.getY();
            lastPodZ = pod.getZ();
            hasPodAnchor = true;
        } else if (hasPodAnchor) {
            float prog = Mth.clamp(elapsedTicks / (float) Math.max(1, totalTicks), 0.0F, 1.0F);
            float descentT = Mth.clamp(prog / 0.88F, 0.0F, 1.0F);
            lastPodX = Mth.lerp(descentT, startX, targetPos.getX() + 0.5D);
            lastPodY = Mth.lerp(descentT * descentT, startY, targetPos.getY() + 0.5D);
            lastPodZ = Mth.lerp(descentT, startZ, targetPos.getZ() + 0.5D);
        }

        // Sync early landing tightly with server pod IMPACT/OPENED state
        boolean podLanded = pod instanceof DropPodEntity dp && dp.getPodState() != DropPodEntity.PodState.FALLING;
        float tSec = fullMode
                ? (elapsedTicks / (float) Math.max(1, totalTicks)) * FULL_TIMELINE_SEC
                : elapsedTicks / 20.0F;

        if (fullMode && podLanded && !impactFired && tSec > 4.0F && tSec < 13.5F) {
            elapsedTicks = Math.round((13.5F / FULL_TIMELINE_SEC) * totalTicks);
            prevElapsedTicks = Math.max(0, elapsedTicks - 1);
            tSec = 13.5F;
        }

        // Fire violent slam impact effects + player landing animation once
        if (!impactFired && ((fullMode && tSec >= 13.5F) || (!fullMode && (podLanded || elapsedTicks >= Math.round(totalTicks * 0.62F))))) {
            impactFired = true;
            triggerImpactJuice(mc);
        }

        if (elapsedTicks >= totalTicks) {
            abort();
        }
    }

    private static void triggerImpactJuice(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        double ix = hasPodAnchor ? lastPodX : (targetPos.getX() + 0.5D);
        double iy = hasPodAnchor ? lastPodY : (targetPos.getY() + 0.5D);
        double iz = hasPodAnchor ? lastPodZ : (targetPos.getZ() + 0.5D);

        // Play drop_pod_land player animation when riding / very close to impact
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
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

        if (!fullMode) {
            // Fast mode (4-5s): brief crisp glance toward falling pod + damped slam shake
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

        // FULL MODE (0..15.0s mapped cleanly onto durationTicks)
        Entity pod = mc.level.getEntity(podEntityId);
        double px = pod != null ? Mth.lerp(pt, pod.xo, pod.getX()) : lastPodX;
        double py = pod != null ? Mth.lerp(pt, pod.yo, pod.getY()) : lastPodY;
        double pz = pod != null ? Mth.lerp(pt, pod.zo, pod.getZ()) : lastPodZ;

        if (tSec < 1.0F) {
            // 0.0-1.0s: Inside dark riveted pod viewport looking straight out through 5-bar slit
            float rumble = 0.85F + 0.45F * tSec;
            double ex = px;
            double ey = py + 1.45D;
            double ez = pz;
            setCameraPositionSafe(event.getCamera(), ex, ey, ez, false);
            event.setYaw(savedBaseYaw + (float) Math.sin(time * 42.0F) * rumble);
            event.setPitch(Mth.clamp(12.0F + (float) Math.cos(time * 51.0F) * rumble * 0.9F, -85.0F, 85.0F));
            event.setRoll((float) Math.sin(time * 35.0F) * rumble * 1.1F);
        } else if (tSec < 13.5F) {
            // 1.0-11.5s: 3rd-person orbit pullback; 11.5-13.5s: dive into teal subterranean mist
            float orbitT = Mth.clamp((tSec - 1.0F) / 10.5F, 0.0F, 1.0F);
            float mistT = Mth.clamp((tSec - 11.5F) / 2.0F, 0.0F, 1.0F);
            float smoothPull = 1.0F - (float) Math.pow(1.0F - orbitT, 2.2D);

            double dist = Mth.lerp(smoothPull, 2.4D, 12.8D) - mistT * 3.8D;
            double orbitAngleDeg = savedBaseYaw + orbitT * 205.0F + mistT * 32.0F;
            double rad = Math.toRadians(orbitAngleDeg);
            double elevY = Mth.lerp(smoothPull, 1.8D, 5.2D) - mistT * 2.2D;

            double cx = px + Math.sin(rad) * dist;
            double cy = py + elevY;
            double cz = pz - Math.cos(rad) * dist;
            setCameraPositionSafe(event.getCamera(), cx, cy, cz, true);

            double dx = px - cx;
            double dy = (py + 1.25D) - cy;
            double dz = pz - cz;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float lookYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
            float lookPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.25D, horiz)));

            float windJitter = (0.35F + 0.55F * smoothPull) * (1.0F + mistT * 0.5F);
            event.setYaw(lookYaw + (float) Math.sin(time * 27.0F) * windJitter * 0.7F);
            event.setPitch(Mth.clamp(lookPitch + (float) Math.cos(time * 31.0F) * windJitter * 0.55F, -85.0F, 85.0F));
            event.setRoll((float) Math.sin(time * 18.0F) * 1.4F * (0.4F + 0.6F * mistT));
        } else {
            // 13.5-15.0s: Violent slam impact -> smooth settle behind player
            float u = Mth.clamp((tSec - 13.5F) / 1.5F, 0.0F, 1.0F);
            float settle = u * u * (3.0F - 2.0F * u);
            float shakeDecay = (1.0F - u);
            float amp = shakeDecay * shakeDecay * 5.2F;

            Vec3 playerEye = mc.player.getEyePosition(pt);
            double radEnd = Math.toRadians(savedBaseYaw + 237.0F);
            double startCamX = px + Math.sin(radEnd) * 9.0D;
            double startCamY = py + 3.0D;
            double startCamZ = pz - Math.cos(radEnd) * 9.0D;

            double cx = Mth.lerp(settle, startCamX, playerEye.x);
            double cy = Mth.lerp(settle, startCamY, playerEye.y);
            double cz = Mth.lerp(settle, startCamZ, playerEye.z);
            setCameraPositionSafe(event.getCamera(), cx, cy, cz, settle < 0.78F);

            double dx = px - cx;
            double dy = (py + 1.2D) - cy;
            double dz = pz - cz;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float impactYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
            float impactPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.25D, horiz)));

            event.setYaw(Mth.rotLerp(settle, impactYaw, event.getYaw()) + (float) Math.sin(time * 62.0F) * amp);
            event.setPitch(Mth.clamp(Mth.lerp(settle, impactPitch, event.getPitch()) + (float) Math.cos(time * 68.0F) * amp * 0.85F, -89.0F, 89.0F));
            event.setRoll(event.getRoll() + (float) Math.sin(time * 47.0F) * amp * 1.15F);
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!active || !fullMode) return;
        float tSec = normalizedSec((float) event.getPartialTick());
        double boost = 0.0D;
        if (tSec >= 1.0F && tSec < 13.5F) {
            float u = (tSec - 1.0F) / 12.5F;
            boost = Math.sin(u * Math.PI) * 14.0D;
        } else if (tSec >= 13.5F) {
            float u = Mth.clamp((tSec - 13.5F) / 1.5F, 0.0F, 1.0F);
            boost = (1.0F - u) * -6.0D; // Tight impact punch
        }
        event.setFOV(Mth.clamp(event.getFOV() + boost, 40.0D, 120.0D));
    }

    private static float getTealMistStrength(float pt) {
        if (!active || !fullMode || !tealFogEnabled) return 0.0F;
        float tSec = normalizedSec(pt);
        if (tSec < 11.0F) return 0.0F;
        if (tSec < 13.5F) return Mth.clamp((tSec - 11.0F) / 2.5F, 0.0F, 1.0F);
        return Mth.clamp(1.0F - (tSec - 13.5F) / 1.5F, 0.0F, 1.0F);
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        float mist = getTealMistStrength((float) event.getPartialTick());
        if (mist <= 0.01F) return;
        float blend = mist * 0.85F;
        event.setRed(Mth.lerp(blend, event.getRed(), 0.04F));
        event.setGreen(Mth.lerp(blend, event.getGreen(), 0.21F));
        event.setBlue(Mth.lerp(blend, event.getBlue(), 0.25F));
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        float mist = getTealMistStrength((float) event.getPartialTick());
        if (mist <= 0.01F) return;
        event.setNearPlaneDistance(Mth.lerp(mist, event.getNearPlaneDistance(), 2.5F));
        event.setFarPlaneDistance(Mth.lerp(mist, event.getFarPlaneDistance(), 24.0F));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;

        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float tSec = normalizedSec(pt);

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

        // 1. Dark riveted 5-bar pod viewport overlay (0.0-1.35s fade out)
        if (tSec < 1.35F) {
            float alpha01 = tSec < 1.0F ? 1.0F : (1.0F - (tSec - 1.0F) / 0.35F);
            renderBarredViewportHud(g, w, h, Mth.clamp(alpha01, 0.0F, 1.0F));
        }

        // 2. Wind / dust streaks during pullback descent (1.0-13.5s)
        if (tSec >= 1.0F && tSec < 13.5F) {
            float wind01 = Mth.clamp(Math.min((tSec - 1.0F) / 0.8F, (13.5F - tSec) / 0.6F), 0.0F, 1.0F);
            renderWindStreaks(g, w, h, tSec, wind01);
        }

        // 3. Subterranean teal mist wash (11.5-15.0s)
        float mist = getTealMistStrength(pt);
        if (mist > 0.02F) {
            int topA = Math.round(mist * 46.0F);
            int botA = Math.round(mist * 115.0F);
            g.fillGradient(0, 0, w, h, (topA << 24) | 0x0A333B, (botA << 24) | 0x0E4E58);
        }

        // 4. Slam impact dust flash (13.5-14.2s)
        if (tSec >= 13.5F && tSec < 14.35F) {
            float f = 1.0F - (tSec - 13.5F) / 0.85F;
            int a = Math.round(f * f * 165.0F);
            if (a > 2) g.fill(0, 0, w, h, (a << 24) | 0xBFD7DC);
        }
        RenderSystem.disableBlend();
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

        // Thick outer riveted pod bulkhead framing the viewport slit
        g.fill(0, 0, w, slitTop, iron);
        g.fill(0, slitBot, w, h, iron);
        g.fill(0, slitTop, slitLeft, slitBot, iron);
        g.fill(slitRight, slitTop, w, slitBot, iron);

        // Inner armored bezel
        g.fill(slitLeft - 6, slitTop - 6, slitRight + 6, slitTop, bezel);
        g.fill(slitLeft - 6, slitBot, slitRight + 6, slitBot + 6, bezel);
        g.fill(slitLeft - 6, slitTop, slitLeft, slitBot, bezel);
        g.fill(slitRight, slitTop, slitRight + 6, slitBot, bezel);

        // 5 vertical gunmetal viewport bars (matching drop_pod_aegis!)
        int spanW = slitRight - slitLeft;
        int barHalf = Math.max(4, w / 160);
        for (int i = 1; i <= 5; i++) {
            int bx = slitLeft + Math.round((spanW * i) / 6.0F);
            g.fill(bx - barHalf, slitTop, bx + barHalf, slitBot, iron);
            g.fill(bx - barHalf + 1, slitTop, bx - barHalf + 2, slitBot, bezel);
        }

        // Rivets along top/bottom bezel + dim status LED strip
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
            // Keep streaks toward screen edges so pod silhouette stays clean in center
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
            } catch (Throwable ignored) {
                camSetPosMethod = null;
            }
            try {
                camDetachedField = Camera.class.getDeclaredField("detached");
                camDetachedField.setAccessible(true);
            } catch (Throwable ignored) {
                camDetachedField = null;
            }
        }
        try {
            if (camDetachedField != null) {
                camDetachedField.setBoolean(cam, detached);
            }
            if (camSetPosMethod != null) {
                camSetPosMethod.invoke(cam, x, y, z);
            }
        } catch (Throwable ignored) {
            // Degrades gracefully to yaw/pitch/roll + FOV sweep if another mod alters Camera internals
        }
    }
}
