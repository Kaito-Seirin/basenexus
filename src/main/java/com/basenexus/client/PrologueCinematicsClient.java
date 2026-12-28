package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * V23 Client Cinematics, Avatar Overlay Flags, Camera Roll Tug & Crater Heat Visor HUD:
 * - Exposes isWearingCryoSuit(UUID) & isCarryingBackCase(UUID) for CryoSuitLayer & SeedZeroBackLayer!
 * - Wakeup 6.0s light-adaptation flash + frost blink + look-around sweep
 * - Locker 2.0s fade-to-black dressing (NO inventory GUI, NO awkward pose!)
 * - Case pickup 3.5s vignette pulse
 * - 1.2s whiteout + tinnitus ring & decaying camera shake
 * - V23: real ±1.8° roll tug + -4° brace dip / +3° break-free lurch via ViewportEvent.ComputeCameraAngles
 *   during unpowered bulkhead pry-open (bulkhead_pry / bulkhead_pry_cancel)!
 * - V23: amber/orange Crater Heat Visor HUD alert (caution 22-34m / critical 11-22m / core 0-11m)
 *   around any loaded breached T5 ruin or server-pushed heat override!
 * - Soft-hides Xaero's Minimap during intro cinematics via guarded reflection (zero hard dep!).
 */
public final class PrologueCinematicsClient {
    private static final Map<UUID, Boolean> WEARING_CRYO = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> CARRYING_BACK_CASE = new ConcurrentHashMap<>();

    private static int wakeupTicks = 0;
    private static int wakeupTotal = 120;
    private static int lockerFadeTicks = 0;
    private static int lockerFadeTotal = 40;
    private static int casePickupTicks = 0;
    private static int casePickupTotal = 70;
    private static int whiteoutTicks = 0;
    private static int whiteoutTotal = 24;
    private static int shakeTicks = 0;
    private static float shakeIntensity = 0.0F;

    // V23 Bulkhead Pry-Open Camera Roll State
    private static int pryTicks = 0;
    private static int prevPryTicks = 0;
    private static int pryTotal = 48;
    private static int pryBreakFreeTicks = 0;
    private static int prevPryBreakFreeTicks = 0;
    private static int pryBreakFreeTotal = 12;

    // V23 Crater Heat Visor State (0=none, 1=caution, 2=critical, 3=core)
    private static int craterHeatLevel = 0;
    private static int serverHeatOverrideLevel = 0;
    private static int serverHeatOverrideTicks = 0;
    private static int heatScanCooldown = 0;
    @Nullable
    private static BlockPos explicitCraterCenter = null;

    private static boolean xaeroHiddenByUs = false;
    private static Boolean xaeroPreviousState = null;

    private PrologueCinematicsClient() {}

    /**
     * Self-registered dedicated subscriber for camera roll tug ONLY (avoids double-registering
     * {@link #onClientTick}, which is wired in {@code BaseNexusClient}).
     */
    @EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
    public static final class CameraRollEvents {
        private CameraRollEvents() {}

        @SubscribeEvent
        public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
            applyPryCameraAngles(event);
        }
    }

    // -------------------------------------------------------------------------
    // Avatar & Heat State Contract
    // -------------------------------------------------------------------------

    public static boolean isWearingCryoSuit(UUID uuid) {
        return uuid != null && Boolean.TRUE.equals(WEARING_CRYO.get(uuid));
    }

    public static boolean isCarryingBackCase(UUID uuid) {
        return uuid != null && Boolean.TRUE.equals(CARRYING_BACK_CASE.get(uuid));
    }

    public static void setAvatarFlags(UUID uuid, boolean wearingCryoSuit, boolean carryingBackCase) {
        if (uuid == null) return;
        WEARING_CRYO.put(uuid, wearingCryoSuit);
        CARRYING_BACK_CASE.put(uuid, carryingBackCase);
    }

    public static void clearAvatarFlags() {
        WEARING_CRYO.clear();
        CARRYING_BACK_CASE.clear();
    }

    public static void setCraterHeatLevel(int level) {
        serverHeatOverrideLevel = Mth.clamp(level, 0, 3);
        serverHeatOverrideTicks = serverHeatOverrideLevel > 0 ? 60 : 0;
        if (serverHeatOverrideLevel == 0) {
            craterHeatLevel = 0;
        }
    }

    public static void setCraterCenter(@Nullable BlockPos center) {
        explicitCraterCenter = (center == null || center.equals(BlockPos.ZERO)) ? null : center.immutable();
    }

    public static boolean isClutterHudHidden() {
        return wakeupTicks > 0 || lockerFadeTicks > 0 || casePickupTicks > 0 || whiteoutTicks > 0;
    }

    public static boolean isPryingBulkhead() {
        return pryTicks > 0;
    }

    // -------------------------------------------------------------------------
    // Cinematic Triggers
    // -------------------------------------------------------------------------

    public static void handleEffect(String effectId, int ticks, float intensity) {
        Minecraft mc = Minecraft.getInstance();
        switch (effectId) {
            case "cryo_wakeup" -> {
                wakeupTotal = Math.max(120, ticks);
                wakeupTicks = wakeupTotal;
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("cryo_wakeup", 6);
                applyXaeroHidden(true);
            }
            case "locker_fade" -> {
                lockerFadeTotal = 40;
                lockerFadeTicks = lockerFadeTotal;
                com.basenexus.client.anim.NexusPlayerAnimController.stopLocalForce(2);
                applyXaeroHidden(true);
                if (mc.level != null && mc.player != null) {
                    mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.75F, 1.0F, false);
                    mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.55F, 1.15F, false);
                }
            }
            case "case_pickup" -> {
                casePickupTotal = Math.max(70, ticks);
                casePickupTicks = casePickupTotal;
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("seed_zero_pickup", 5);
                applyXaeroHidden(true);
            }
            case "bulkhead_pry", "bulkhead_pry_start" -> {
                pryTotal = Math.max(24, ticks > 0 ? ticks : 48);
                pryTicks = pryTotal;
                prevPryTicks = pryTotal;
                pryBreakFreeTicks = 0;
                prevPryBreakFreeTicks = 0;
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("bulkhead_pry", 3);
            }
            case "bulkhead_pry_cancel" -> {
                pryTicks = 0;
                prevPryTicks = 0;
                pryBreakFreeTicks = 0;
                prevPryBreakFreeTicks = 0;
                com.basenexus.client.anim.NexusPlayerAnimController.stopLocalForce(4);
            }
            case "bulkhead_pry_complete" -> {
                pryTicks = 0;
                prevPryTicks = 0;
                pryBreakFreeTotal = Math.max(8, ticks > 0 ? ticks : 12);
                pryBreakFreeTicks = pryBreakFreeTotal;
                prevPryBreakFreeTicks = pryBreakFreeTotal;
            }
            case "heat_caution" -> {
                serverHeatOverrideLevel = 1;
                serverHeatOverrideTicks = Math.max(40, ticks);
            }
            case "heat_critical" -> {
                serverHeatOverrideLevel = 2;
                serverHeatOverrideTicks = Math.max(40, ticks);
            }
            case "heat_core" -> {
                serverHeatOverrideLevel = 3;
                serverHeatOverrideTicks = Math.max(40, ticks);
            }
            case "heat_clear" -> {
                serverHeatOverrideLevel = 0;
                serverHeatOverrideTicks = 0;
                craterHeatLevel = 0;
            }
            case "whiteout_tinnitus" -> {
                whiteoutTotal = Math.max(12, ticks);
                whiteoutTicks = whiteoutTotal;
                applyXaeroHidden(true);
                if (mc.level != null && mc.player != null) {
                    mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.MASTER, 0.35F, 1.9F, false);
                }
            }
            case "camera_shake", "shockwave_shake" -> {
                shakeTicks = Math.max(shakeTicks, Math.max(8, ticks));
                shakeIntensity = Math.max(shakeIntensity, Math.max(0.15F, intensity));
            }
            default -> {}
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.player == null || mc.level == null) return;

        if (wakeupTicks > 0) {
            wakeupTicks--;
            float prog = 1.0F - (wakeupTicks / (float) Math.max(1, wakeupTotal));
            if (prog > 0.25F && prog < 0.88F) {
                float u = (prog - 0.25F) / 0.63F;
                float sweep = (float) Math.sin(u * Math.PI * 2.0D) * 0.42F * (1.0F - u * 0.5F);
                mc.player.setYRot(mc.player.getYRot() + sweep);
            }
            if (prog > 0.15F && prog < 0.45F) {
                mc.player.setXRot(Mth.clamp(mc.player.getXRot() - 0.35F, -90.0F, 90.0F));
            }
        }
        if (lockerFadeTicks > 0) {
            lockerFadeTicks--;
            if (lockerFadeTicks == lockerFadeTotal / 2) {
                com.basenexus.client.anim.NexusPlayerAnimController.stopLocalForce(0);
            }
        }
        if (casePickupTicks > 0) {
            casePickupTicks--;
        }
        if (whiteoutTicks > 0) {
            whiteoutTicks--;
        }
        if (pryTicks > 0) {
            prevPryTicks = pryTicks;
            pryTicks--;
        } else {
            prevPryTicks = 0;
        }
        if (pryBreakFreeTicks > 0) {
            prevPryBreakFreeTicks = pryBreakFreeTicks;
            pryBreakFreeTicks--;
        } else {
            prevPryBreakFreeTicks = 0;
        }
        if (shakeTicks > 0) {
            float decay = Math.min(1.0F, shakeTicks / 20.0F);
            float amp = shakeIntensity * decay * 1.4F;
            mc.player.setYRot(mc.player.getYRot() + (mc.player.getRandom().nextFloat() - 0.5F) * amp);
            mc.player.setXRot(Mth.clamp(mc.player.getXRot() + (mc.player.getRandom().nextFloat() - 0.5F) * amp, -90.0F, 90.0F));
            shakeTicks--;
            if (shakeTicks == 0) shakeIntensity = 0.0F;
        }

        // V23 Crater Heat Visor polling (lightweight 10t cadence!)
        if (serverHeatOverrideTicks > 0) {
            serverHeatOverrideTicks--;
            craterHeatLevel = serverHeatOverrideLevel;
            if (serverHeatOverrideTicks == 0) {
                serverHeatOverrideLevel = 0;
            }
        } else if (heatScanCooldown <= 0) {
            heatScanCooldown = 10;
            craterHeatLevel = detectLocalCraterHeatLevel(mc);
        } else {
            heatScanCooldown--;
        }

        if (xaeroHiddenByUs && !isClutterHudHidden()) {
            applyXaeroHidden(false);
        }
    }

    private static int detectLocalCraterHeatLevel(Minecraft mc) {
        if (mc.level == null || mc.player == null) return 0;
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        double bestDistSq = Double.MAX_VALUE;
        if (explicitCraterCenter != null) {
            bestDistSq = explicitCraterCenter.distToCenterSqr(px, py, pz);
        }
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(mc.level)) {
            if (!core.isBreachedRuin()) continue;
            double dSq = core.getBlockPos().distToCenterSqr(px, py, pz);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
            }
        }
        if (bestDistSq > 34.0D * 34.0D) return 0;
        double dist = Math.sqrt(bestDistSq);
        if (dist <= 11.0D) return 3;
        if (dist <= 22.0D) return 2;
        return 1;
    }

    /**
     * V23 True camera roll tug (±1.8°), brace dip (-4°), and break-free lurch (+3°) during bulkhead pry-open.
     */
    private static void applyPryCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (pryTicks <= 0 && pryBreakFreeTicks <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) return;

        float pt = (float) event.getPartialTick();
        float pitchOffset = 0.0F;
        float rollOffset = 0.0F;
        if (pryBreakFreeTicks > 0) {
            // Explicit break-free upward lurch (+3° camera tilt -> -3° MC pitch) & clean settle to 0°
            float interp = Mth.lerp(pt, prevPryBreakFreeTicks, pryBreakFreeTicks);
            float u = Mth.clamp(1.0F - (interp / (float) Math.max(1, pryBreakFreeTotal)), 0.0F, 1.0F);
            pitchOffset = -3.0F * (float) Math.sin(u * Math.PI);
            rollOffset = (1.0F - u) * 0.5F;
        } else {
            float interpTicks = Mth.lerp(pt, prevPryTicks, pryTicks);
            float prog = Mth.clamp(1.0F - (interpTicks / (float) Math.max(1, pryTotal)), 0.0F, 1.0F);
            if (prog < 0.17F) {
                // 0.0..0.4s Brace: lean in with -4° dip
                float u = prog / 0.17F;
                pitchOffset = 4.0F * (float) Math.sin(u * Math.PI * 0.5D);
            } else if (prog < 0.67F) {
                // 0.4..1.6s Strain: heavy ±1.8° roll tug + slight pitch tremble
                float u = (prog - 0.17F) / 0.50F;
                float env = (float) Math.sin(u * Math.PI);
                rollOffset = (float) Math.sin(u * Math.PI * 5.0D) * 1.8F * (0.45F + 0.55F * env);
                pitchOffset = 4.0F * (1.0F - u * 0.65F) + (float) Math.sin(u * Math.PI * 11.0D) * 0.55F * env;
            } else {
                // 1.6..2.4s Break-free: +3° upward lurch settling cleanly back to 0°
                float u = (prog - 0.67F) / 0.33F;
                float lurch = (float) Math.sin(u * Math.PI);
                pitchOffset = -3.0F * lurch;
                rollOffset = (1.0F - u) * 0.6F;
            }
        }

        event.setPitch(Mth.clamp(event.getPitch() + pitchOffset, -90.0F, 90.0F));
        event.setRoll(event.getRoll() + rollOffset);
    }

    public static void renderOverlay(GuiGraphics g, DeltaTracker deltaTracker) {
        int w = g.guiWidth();
        int h = g.guiHeight();

        if (wakeupTicks > 0) {
            float prog = 1.0F - (wakeupTicks / (float) Math.max(1, wakeupTotal));
            float rem = 1.0F - prog;
            int frostAlpha = Mth.clamp(Math.round(rem * rem * 205.0F), 0, 205);
            if (frostAlpha > 2) g.fill(0, 0, w, h, (frostAlpha << 24) | 0xCBEFFF);

            float lid = 0.0F;
            if (prog < 0.30F) {
                lid = 1.0F - (prog / 0.30F);
            } else if (prog > 0.44F && prog < 0.58F) {
                lid = (float) Math.sin(((prog - 0.44F) / 0.14F) * Math.PI) * 0.65F;
            }
            int lidH = Math.round(lid * (h * 0.52F));
            if (lidH > 1) {
                g.fill(0, 0, w, lidH, 0xE6050A12);
                g.fill(0, h - lidH, w, h, 0xE6050A12);
            }
        }
        if (lockerFadeTicks > 0) {
            float prog = 1.0F - (lockerFadeTicks / (float) Math.max(1, lockerFadeTotal));
            float env = prog < 0.30F ? (prog / 0.30F)
                    : (prog > 0.70F ? (1.0F - (prog - 0.70F) / 0.30F) : 1.0F);
            int alpha = Mth.clamp(Math.round(env * 255.0F), 0, 255);
            if (alpha > 2) g.fill(0, 0, w, h, (alpha << 24) | 0x05080D);
        }
        if (casePickupTicks > 0) {
            float prog = 1.0F - (casePickupTicks / (float) Math.max(1, casePickupTotal));
            float pulse = (float) Math.sin(prog * Math.PI);
            int alpha = Mth.clamp(Math.round(pulse * 75.0F), 0, 90);
            if (alpha > 2) {
                g.fill(0, 0, w, 18, (alpha << 24) | 0x0B1118);
                g.fill(0, h - 18, w, h, (alpha << 24) | 0x0B1118);
            }
        }
        if (whiteoutTicks > 0) {
            float frac = whiteoutTicks / (float) Math.max(1, whiteoutTotal);
            int alpha = Mth.clamp(Math.round(frac * 245.0F), 0, 245);
            if (alpha > 2) g.fill(0, 0, w, h, (alpha << 24) | 0xFFFFFF);
        }

        // V23 Crater Heat Visor HUD Alert (non-intrusive amber/orange vignette + compact top visor pill)
        if (craterHeatLevel > 0) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null && !mc.options.hideGui
                    && !mc.player.isCreative() && !mc.player.isSpectator()
                    && mc.screen == null) {
                renderCraterHeatOverlay(g, mc.font, w, h, craterHeatLevel);
            }
        }
    }

    private static void renderCraterHeatOverlay(GuiGraphics g, Font font, int w, int h, int level) {
        float pulse = 0.55F + 0.45F * (float) Math.sin((System.currentTimeMillis() % 1400L) / 1400.0D * Math.PI * 2.0D);
        int tintRgb = level >= 3 ? 0xFF2818 : (level == 2 ? 0xFF6020 : 0xFFB020);
        int baseEdgeAlpha = level >= 3 ? 62 : (level == 2 ? 42 : 24);
        int edgeAlpha = Mth.clamp(Math.round(baseEdgeAlpha * (0.65F + 0.35F * pulse)), 0, 95);
        int band = level >= 3 ? 18 : 12;
        for (int i = 0; i < band; i++) {
            int a = Math.round(edgeAlpha * (1.0F - i / (float) band));
            if (a <= 0) continue;
            int c = (a << 24) | tintRgb;
            g.fill(0, i, w, i + 1, c);
            g.fill(0, h - 1 - i, w, h - i, c);
            g.fill(i, 0, i + 1, h, c);
            g.fill(w - 1 - i, 0, w - i, h, c);
        }

        String key = level >= 2 ? "hud.basenexus.heat.critical" : "hud.basenexus.heat.caution";
        Component badge = Component.translatable(key);
        int tw = font.width(badge);
        int pw = tw + 18;
        int ph = 15;
        int px = (w - pw) / 2;
        int py = 14; // Sits cleanly above Jade / ClientSelfDestructHud (y=44)
        int accent = (0xFF << 24) | tintRgb;

        g.fill(px, py, px + pw, py + ph, 0xCC0B1118);
        g.renderOutline(px, py, pw, ph, NexusUiKit.withAlpha(tintRgb, Math.round(160 + 75 * pulse)));
        g.fill(px, py, px + 3, py + ph, accent);
        g.drawString(font, badge, px + 10, py + 4, accent, true);
    }

    /**
     * Guarded reflection toggle for Xaero's Minimap (zero hard dependency, restores cleanly!).
     */
    private static void applyXaeroHidden(boolean hide) {
        try {
            Class<?> modCls = Class.forName("xaero.minimap.XaeroMinimap");
            Field instField = modCls.getField("instance");
            Object inst = instField.get(null);
            if (inst == null) return;
            Method getSettings = inst.getClass().getMethod("getSettings");
            Object settings = getSettings.invoke(inst);
            if (settings == null) return;
            Field displayField = settings.getClass().getField("displayMinimap");
            if (hide && !xaeroHiddenByUs) {
                xaeroPreviousState = displayField.getBoolean(settings);
                displayField.setBoolean(settings, false);
                xaeroHiddenByUs = true;
            } else if (!hide && xaeroHiddenByUs) {
                if (xaeroPreviousState != null) {
                    displayField.setBoolean(settings, xaeroPreviousState);
                }
                xaeroHiddenByUs = false;
                xaeroPreviousState = null;
            }
        } catch (Throwable ignored) {
            xaeroHiddenByUs = false;
        }
    }
}
