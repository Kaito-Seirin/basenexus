package com.basenexus.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * V16.1 Client Cinematics, Avatar Overlay Flags & Soft HUD / Xaero's Minimap Hiding:
 * - Exposes isWearingCryoSuit(UUID) & isCarryingBackCase(UUID) for CryoSuitLayer & SeedZeroBackLayer!
 * - Wakeup 4.5s light-adaptation flash + subtle look-around sweep
 * - Locker 2.2s fade-to-black dressing (NO inventory GUI!)
 * - Case pickup 2.5s vignette pulse
 * - 1.2s whiteout + tinnitus ring & decaying camera shake
 * - Soft-hides Xaero's Minimap during intro cinematics via guarded reflection (zero hard dep!).
 */
public final class PrologueCinematicsClient {
    private static final Map<UUID, Boolean> WEARING_CRYO = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> CARRYING_BACK_CASE = new ConcurrentHashMap<>();

    private static int wakeupTicks = 0;
    private static int wakeupTotal = 90;
    private static int lockerFadeTicks = 0;
    private static int lockerFadeTotal = 44;
    private static int casePickupTicks = 0;
    private static int casePickupTotal = 50;
    private static int whiteoutTicks = 0;
    private static int whiteoutTotal = 24;
    private static int shakeTicks = 0;
    private static float shakeIntensity = 0.0F;

    private static boolean xaeroHiddenByUs = false;
    private static Boolean xaeroPreviousState = null;

    private PrologueCinematicsClient() {}

    // -------------------------------------------------------------------------
    // Avatar State Contract (used by CryoSuitLayer & SeedZeroBackLayer)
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

    public static boolean isClutterHudHidden() {
        return wakeupTicks > 0 || lockerFadeTicks > 0 || casePickupTicks > 0 || whiteoutTicks > 0;
    }

    // -------------------------------------------------------------------------
    // Cinematic Triggers
    // -------------------------------------------------------------------------

    public static void handleEffect(String effectId, int ticks, float intensity) {
        Minecraft mc = Minecraft.getInstance();
        switch (effectId) {
            case "cryo_wakeup" -> {
                // V22: lengthened to match 6.0s (120t) smooth cryo_wakeup player animation!
                wakeupTotal = Math.max(120, ticks);
                wakeupTicks = wakeupTotal;
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("cryo_wakeup", 6);
                applyXaeroHidden(true);
            }
            case "locker_fade" -> {
                // Clean 2.0s (40t) fade-to-black locker dressing — NO awkward dressing pose!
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
                // V22: lengthened to match 3.5s (70t) smooth seed_zero_pickup player animation!
                casePickupTotal = Math.max(70, ticks);
                casePickupTicks = casePickupTotal;
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("seed_zero_pickup", 5);
                applyXaeroHidden(true);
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
        if (mc.isPaused() || mc.player == null) return;

        if (wakeupTicks > 0) {
            wakeupTicks--;
            // V18 smooth FP exit from inside 3-block cryo pod: gentle eye-lift + subtle left/right orientation look.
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
            // Guarantee clean idle standing pose when emerging from the 2.0s fade-to-black locker swap.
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
        if (shakeTicks > 0) {
            float decay = Math.min(1.0F, shakeTicks / 20.0F);
            float amp = shakeIntensity * decay * 1.4F;
            mc.player.setYRot(mc.player.getYRot() + (mc.player.getRandom().nextFloat() - 0.5F) * amp);
            mc.player.setXRot(Mth.clamp(mc.player.getXRot() + (mc.player.getRandom().nextFloat() - 0.5F) * amp, -90.0F, 90.0F));
            shakeTicks--;
            if (shakeTicks == 0) shakeIntensity = 0.0F;
        }

        if (xaeroHiddenByUs && !isClutterHudHidden()) {
            applyXaeroHidden(false);
        }
    }

    public static void renderOverlay(GuiGraphics g, DeltaTracker deltaTracker) {
        int w = g.guiWidth();
        int h = g.guiHeight();

        if (wakeupTicks > 0) {
            // V18 frost-tinted eyelid blink -> crisp light-adaptation fade out over wakeup duration.
            float prog = 1.0F - (wakeupTicks / (float) Math.max(1, wakeupTotal));
            float rem = 1.0F - prog;
            int frostAlpha = Mth.clamp(Math.round(rem * rem * 205.0F), 0, 205);
            if (frostAlpha > 2) g.fill(0, 0, w, h, (frostAlpha << 24) | 0xCBEFFF);

            // Subtle eyelid blink bands at t=0.0..0.32 and brief double-blink at t=0.45..0.60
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
            // Clean 2.0s fade-to-black -> brief hold -> fade-in (NO inventory GUI, NO awkward dressing pose!)
            float prog = 1.0F - (lockerFadeTicks / (float) Math.max(1, lockerFadeTotal));
            float env = prog < 0.30F ? (prog / 0.30F)
                    : (prog > 0.70F ? (1.0F - (prog - 0.70F) / 0.30F) : 1.0F);
            int alpha = Mth.clamp(Math.round(env * 255.0F), 0, 255);
            if (alpha > 2) g.fill(0, 0, w, h, (alpha << 24) | 0x05080D);
        }
        if (casePickupTicks > 0) {
            // Subtle warm cyan/amber cinematic vignette pulse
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
