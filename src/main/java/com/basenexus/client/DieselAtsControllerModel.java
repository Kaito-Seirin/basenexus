package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.DieselAtsControllerBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DieselAtsControllerModel extends GeoModel<DieselAtsControllerBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/diesel_ats_controller.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/diesel_ats_controller.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/diesel_ats_controller.animation.json");

    @Override
    public ResourceLocation getModelResource(DieselAtsControllerBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(DieselAtsControllerBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(DieselAtsControllerBlockEntity animatable) {
        return ANIM;
    }
}
