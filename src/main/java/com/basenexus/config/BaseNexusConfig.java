package com.basenexus.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public class BaseNexusConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue RENDER_SHIELD_DOME;
    public static final ModConfigSpec.BooleanValue RENDER_CORE_BEAMS;
    public static final ModConfigSpec.BooleanValue SHOW_TELEMETRY_HUD;
    public static final ModConfigSpec.DoubleValue SHIELD_MULT;
    public static final ModConfigSpec.DoubleValue ENERGY_MULT;
    public static final ModConfigSpec.DoubleValue COOLDOWN_MULT;
    public static final ModConfigSpec.DoubleValue GATE_SOUND_VOLUME;
    public static final ModConfigSpec.DoubleValue SHIELD_HUM_VOLUME;
    public static final ModConfigSpec.DoubleValue NEXUS_SFX_VOLUME;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("visuals");
        RENDER_SHIELD_DOME = b.define("renderShieldDome", true);
        RENDER_CORE_BEAMS = b.define("renderCoreBeams", true);
        SHOW_TELEMETRY_HUD = b.define("showTelemetryHud", true);
        b.pop();

        b.push("balance");
        SHIELD_MULT = b.defineInRange("shieldMultiplier", 1.0, 0.25, 10.0);
        ENERGY_MULT = b.defineInRange("energyMultiplier", 1.0, 0.25, 10.0);
        COOLDOWN_MULT = b.defineInRange("cooldownMultiplier", 1.0, 0.1, 5.0);
        b.pop();

        b.push("audio");
        GATE_SOUND_VOLUME = b.defineInRange("gateSoundVolume", 0.65, 0.0, 1.0);
        SHIELD_HUM_VOLUME = b.defineInRange("shieldHumVolume", 0.35, 0.0, 1.0);
        NEXUS_SFX_VOLUME = b.defineInRange("nexusSfxVolume", 0.75, 0.0, 1.0);
        b.pop();

        SPEC = b.build();
    }
}
