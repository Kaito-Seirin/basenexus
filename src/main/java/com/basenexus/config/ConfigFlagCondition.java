package com.basenexus.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * Lightweight NeoForge recipe condition backed by BaseNexusConfig booleans.
 * Currently supports "allowCraftRelicGenerators".
 */
public record ConfigFlagCondition(String flag) implements ICondition {
    public static final MapCodec<ConfigFlagCondition> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.STRING.fieldOf("flag").forGetter(ConfigFlagCondition::flag)
    ).apply(inst, ConfigFlagCondition::new));

    @Override
    public boolean test(IContext context) {
        return switch (flag) {
            case "allowCraftRelicGenerators" -> BaseNexusConfig.ALLOW_CRAFT_RELIC_GENERATORS.get();
            case "infectedShieldBlocksCreative" -> BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get();
            default -> false;
        };
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }
}
