package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ArkBeaconBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class ArkBeaconModel extends GeoModel<ArkBeaconBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/ark_beacon.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/ark_beacon.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/ark_beacon.animation.json");

    @Override
    public ResourceLocation getModelResource(ArkBeaconBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(ArkBeaconBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(ArkBeaconBlockEntity animatable) {
        return ANIM;
    }
}
