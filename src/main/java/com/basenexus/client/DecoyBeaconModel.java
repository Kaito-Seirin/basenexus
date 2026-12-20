package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.DecoyBeaconBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DecoyBeaconModel extends GeoModel<DecoyBeaconBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/decoy_beacon.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/decoy_beacon.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/decoy_beacon.animation.json");

    @Override
    public ResourceLocation getModelResource(DecoyBeaconBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(DecoyBeaconBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(DecoyBeaconBlockEntity animatable) {
        return ANIM;
    }
}
