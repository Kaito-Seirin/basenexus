package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;

/**
 * Clean, cached reflection bridge for Cold Sweat 2.4.x (NeoForge 1.21.1).
 *
 * Per Cold Sweat's official docs:
 * - Trait.BODY is READ-ONLY (sum of CORE + BASE) — calling Temperature.set(..., BODY, 0) fails or is ignored.
 * - Trait.CORE (-150..150, 0.0 = neutral) controls the entity's actual core temperature.
 * - Trait.WORLD controls the ambient temperature the player experiences (drives the HUD thermometer icon).
 */
public final class ColdSweatCompat {
    private static boolean initialized = false;
    private static boolean available = false;
    private static boolean warnedOnce = false;

    private static Method getMethod;
    private static Method setMethod;
    private static Object traitCore;
    private static Object traitWorld;
    private static Object traitBase;
    private static double comfortableWorldTempMc = 0.78D; // ~22°C fallback in MC units

    private ColdSweatCompat() {}

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        if (!ModIntegrations.hasColdSweat()) return;

        try {
            Class<?> tempCls = Class.forName("com.momosoftworks.coldsweat.api.util.Temperature");
            Class<?> traitCls = Class.forName("com.momosoftworks.coldsweat.api.util.Temperature$Trait");
            traitCore = Enum.valueOf((Class<Enum>) traitCls, "CORE");
            traitWorld = Enum.valueOf((Class<Enum>) traitCls, "WORLD");
            try {
                traitBase = Enum.valueOf((Class<Enum>) traitCls, "BASE");
            } catch (IllegalArgumentException ignored) {
                traitBase = null;
            }
            getMethod = tempCls.getMethod("get", LivingEntity.class, traitCls);
            setMethod = tempCls.getMethod("set", LivingEntity.class, traitCls, double.class);

            // Convert 22°C (comfortable room temperature) to Cold Sweat's internal MC units if Units enum exists
            try {
                Class<?> unitsCls = Class.forName("com.momosoftworks.coldsweat.api.util.Temperature$Units");
                Object unitC = Enum.valueOf((Class<Enum>) unitsCls, "C");
                Object unitMc = Enum.valueOf((Class<Enum>) unitsCls, "MC");
                Method convert = tempCls.getMethod("convert", double.class, unitsCls, unitsCls, boolean.class);
                Object converted = convert.invoke(null, 22.0D, unitC, unitMc, true);
                if (converted instanceof Number n && Double.isFinite(n.doubleValue())) {
                    comfortableWorldTempMc = n.doubleValue();
                }
            } catch (Throwable ignored) {
                // Keep 0.78 MC units fallback
            }

            available = true;
            BaseNexusMod.LOGGER.info("BaseNexus: Cold Sweat API bound (CORE + WORLD traits, comfort={} MC units)",
                    String.format("%.2f", comfortableWorldTempMc));
        } catch (Throwable t) {
            available = false;
            if (!warnedOnce) {
                warnedOnce = true;
                BaseNexusMod.LOGGER.warn("BaseNexus: Failed to bind Cold Sweat API: {}", t.toString());
            }
        }
    }

    public static void stabilizePlayer(Player player) {
        if (player == null || player.level().isClientSide) return;
        // Always clear vanilla freezing inside climate-controlled shield
        if (player.getTicksFrozen() > 0) {
            player.setTicksFrozen(0);
        }

        ensureInit();
        if (!available) return;

        try {
            // 1. Stabilize ambient WORLD temperature toward comfortable ~22°C (fixes HUD thermometer snowflake!)
            double worldVal = ((Number) getMethod.invoke(null, player, traitWorld)).doubleValue();
            if (Math.abs(worldVal - comfortableWorldTempMc) > 0.05D) {
                double nextWorld = worldVal + (comfortableWorldTempMc - worldVal) * 0.65D;
                setMethod.invoke(null, player, traitWorld, nextWorld);
            }

            // 2. Smoothly pull CORE body temperature back to 0.0 (neutral)
            double coreVal = ((Number) getMethod.invoke(null, player, traitCore)).doubleValue();
            if (Math.abs(coreVal) > 0.5D) {
                double nextCore = coreVal * 0.55D;
                if (Math.abs(nextCore) < 0.8D) nextCore = 0.0D;
                setMethod.invoke(null, player, traitCore, nextCore);
            }

            // 3. Damp extreme negative/positive BASE offsets caused by blizzards/heatwaves
            if (traitBase != null) {
                double baseVal = ((Number) getMethod.invoke(null, player, traitBase)).doubleValue();
                if (Math.abs(baseVal) > 25.0D) {
                    setMethod.invoke(null, player, traitBase, baseVal * 0.7D);
                }
            }
        } catch (Throwable t) {
            if (!warnedOnce) {
                warnedOnce = true;
                BaseNexusMod.LOGGER.warn("BaseNexus: Error stabilizing Cold Sweat temperature: {}", t.toString());
            }
        }
    }

    /**
     * Radiates an extreme thermal heatwave into a player during Base Core self-destruct meltdown.
     * Works with Cold Sweat (spikes WORLD & CORE temperatures sharply) and gracefully falls back in vanilla.
     */
    public static void applyOverheatWave(Player player, float intensity) {
        if (player == null || player.level().isClientSide || intensity <= 0.01F) return;
        float clamped = Math.max(0.0F, Math.min(1.0F, intensity));
        if (player.getTicksFrozen() > 0) {
            player.setTicksFrozen(0);
        }

        ensureInit();
        if (!available) return;

        try {
            double worldVal = ((Number) getMethod.invoke(null, player, traitWorld)).doubleValue();
            double targetWorld = comfortableWorldTempMc + 1.25D + 2.15D * clamped;
            if (worldVal < targetWorld) {
                double nextWorld = worldVal + (targetWorld - worldVal) * (0.28D + 0.35D * clamped);
                setMethod.invoke(null, player, traitWorld, nextWorld);
            }

            double coreVal = ((Number) getMethod.invoke(null, player, traitCore)).doubleValue();
            double targetCore = 55.0D + 85.0D * clamped;
            if (coreVal < targetCore) {
                double nextCore = Math.min(145.0D, coreVal + 4.5D + 11.0D * clamped);
                setMethod.invoke(null, player, traitCore, nextCore);
            }
        } catch (Throwable t) {
            if (!warnedOnce) {
                warnedOnce = true;
                BaseNexusMod.LOGGER.warn("BaseNexus: Error applying Cold Sweat meltdown heatwave: {}", t.toString());
            }
        }
    }

    /**
     * Warms a freezing/cold player using recuperated waste heat from the Base Core.
     * Only raises WORLD/CORE/BASE temperatures toward comfortable neutral (~22°C / 0.0 core) — never overheats.
     */
    public static void warmFreezingPlayer(Player player, float heatStrength) {
        if (player == null || player.level().isClientSide || heatStrength <= 0.01F) return;
        float clamped = Math.max(0.0F, Math.min(1.0F, heatStrength));
        if (player.getTicksFrozen() > 0) {
            player.setTicksFrozen(0);
        }

        ensureInit();
        if (!available) return;

        try {
            double worldVal = ((Number) getMethod.invoke(null, player, traitWorld)).doubleValue();
            if (worldVal < comfortableWorldTempMc - 0.04D) {
                double nextWorld = worldVal + (comfortableWorldTempMc - worldVal) * (0.45D + 0.35D * clamped);
                setMethod.invoke(null, player, traitWorld, nextWorld);
            }

            double coreVal = ((Number) getMethod.invoke(null, player, traitCore)).doubleValue();
            if (coreVal < -0.5D) {
                double nextCore = coreVal * (0.55D - 0.25D * clamped);
                if (nextCore > -0.8D) nextCore = 0.0D;
                setMethod.invoke(null, player, traitCore, nextCore);
            }

            if (traitBase != null) {
                double baseVal = ((Number) getMethod.invoke(null, player, traitBase)).doubleValue();
                if (baseVal < -20.0D) {
                    setMethod.invoke(null, player, traitBase, baseVal * 0.65D);
                }
            }
        } catch (Throwable t) {
            if (!warnedOnce) {
                warnedOnce = true;
                BaseNexusMod.LOGGER.warn("BaseNexus: Error warming Cold Sweat player: {}", t.toString());
            }
        }
    }
}
