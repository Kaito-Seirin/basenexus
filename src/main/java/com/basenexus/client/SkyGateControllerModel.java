package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SkyGateControllerBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class SkyGateControllerModel extends GeoModel<SkyGateControllerBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/sky_gate_controller.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/sky_gate_controller.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/sky_gate_controller.animation.json");

    @Override
    public ResourceLocation getModelResource(SkyGateControllerBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SkyGateControllerBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(SkyGateControllerBlockEntity animatable) {
        return ANIM;
    }
}
