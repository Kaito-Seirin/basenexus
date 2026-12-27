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
    public static final ModConfigSpec.DoubleValue KINETIC_FE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue RELIC_GEN_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue ALLOW_CRAFT_RELIC_GENERATORS;
    public static final ModConfigSpec.BooleanValue INFECTED_SHIELD_BLOCKS_CREATIVE;
    public static final ModConfigSpec.DoubleValue INFECTED_SHIELD_DAMAGE_ON_BOUNCE;
    public static final ModConfigSpec.DoubleValue EXPLOSION_SCALE_MULT;
    public static final ModConfigSpec.BooleanValue DETONATION_GRIEFING;
    public static final ModConfigSpec.IntValue MELTDOWN_MAX_CABLES;
    public static final ModConfigSpec.BooleanValue MELTDOWN_RESPECT_CLAIMS;
    public static final ModConfigSpec.BooleanValue ENABLE_STEALTH_SIGNATURE;
    public static final ModConfigSpec.DoubleValue GATE_SOUND_VOLUME;
    public static final ModConfigSpec.DoubleValue SHIELD_HUM_VOLUME;
    public static final ModConfigSpec.DoubleValue NEXUS_SFX_VOLUME;
    public static final ModConfigSpec.BooleanValue VOICE_ANNOUNCEMENTS;
    public static final ModConfigSpec.ConfigValue<String> VOICE_LANGUAGE;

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
        KINETIC_FE_MULTIPLIER = b.defineInRange("kineticFeMultiplier", 1.0, 0.25, 10.0);
        RELIC_GEN_MULTIPLIER = b.defineInRange("relicGenMultiplier", 1.0, 0.25, 10.0);
        ALLOW_CRAFT_RELIC_GENERATORS = b.define("allowCraftRelicGenerators", false);
        INFECTED_SHIELD_BLOCKS_CREATIVE = b.comment("If true, the Infected Core crimson shield also blocks Creative players (useful for testing).")
                .define("infectedShieldBlocksCreative", false);
        INFECTED_SHIELD_DAMAGE_ON_BOUNCE = b.comment("Damage dealt when a Survival player bounces off an unbreached Infected Core crimson shield.")
                .defineInRange("infectedShieldDamageOnBounce", 2.0, 0.0, 10.0);
        EXPLOSION_SCALE_MULT = b.defineInRange("explosionScaleMultiplier", 1.0, 0.1, 3.0);
        DETONATION_GRIEFING = b.define("detonationGriefing", true);
        MELTDOWN_MAX_CABLES = b.defineInRange("meltdownMaxCables", 512, 0, 4096);
        MELTDOWN_RESPECT_CLAIMS = b.define("meltdownRespectClaims", true);
        ENABLE_STEALTH_SIGNATURE = b.define("enableStealthSignature", true);
        b.pop();

        b.push("audio");
        GATE_SOUND_VOLUME = b.defineInRange("gateSoundVolume", 0.65, 0.0, 1.0);
        SHIELD_HUM_VOLUME = b.defineInRange("shieldHumVolume", 0.35, 0.0, 1.0);
        NEXUS_SFX_VOLUME = b.defineInRange("nexusSfxVolume", 0.75, 0.0, 1.0);
        VOICE_ANNOUNCEMENTS = b.define("voiceAnnouncements", true);
        VOICE_LANGUAGE = b.comment("Voice announcer language: 'en' (default) or 'ru'")
                .define("voiceLanguage", "en", o -> o instanceof String s && (s.equalsIgnoreCase("en") || s.equalsIgnoreCase("ru")));
        b.pop();

        SPEC = b.build();
    }
}
