package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.ThermalCutterItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class ThermalCutterModel extends GeoModel<ThermalCutterItem> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/item/thermal_cutter.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/item/thermal_cutter_3d.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/item/thermal_cutter.animation.json");

    @Override
    public ResourceLocation getModelResource(ThermalCutterItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(ThermalCutterItem animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(ThermalCutterItem animatable) {
        return ANIM;
    }
}
