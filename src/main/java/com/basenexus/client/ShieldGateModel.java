package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ShieldGateBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class ShieldGateModel extends GeoModel<ShieldGateBlockEntity> {
    private static final ResourceLocation[] GEO_PRESETS = {
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/shield_gate_1x2.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/shield_gate_2x3.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/shield_gate_4x4.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/shield_gate_6x5.geo.json")
    };
    private static final ResourceLocation[] TEX_PRESETS = {
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_1x2.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_2x3.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_4x4.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_6x5.png")
    };
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/shield_gate.animation.json");

    @Override
    public ResourceLocation getModelResource(ShieldGateBlockEntity animatable) {
        int idx = animatable != null ? animatable.getPresetIndex() : 1;
        return GEO_PRESETS[Math.max(0, Math.min(GEO_PRESETS.length - 1, idx))];
    }

    @Override
    public ResourceLocation getTextureResource(ShieldGateBlockEntity animatable) {
        int idx = animatable != null ? animatable.getPresetIndex() : 1;
        return TEX_PRESETS[Math.max(0, Math.min(TEX_PRESETS.length - 1, idx))];
    }

    @Override
    public ResourceLocation getAnimationResource(ShieldGateBlockEntity animatable) {
        return ANIM;
    }
}
