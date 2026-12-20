package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.DroneBlackBoxBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DroneBlackBoxModel extends GeoModel<DroneBlackBoxBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/drone_black_box.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/drone_black_box.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/drone_black_box.animation.json");

    @Override
    public ResourceLocation getModelResource(DroneBlackBoxBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(DroneBlackBoxBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(DroneBlackBoxBlockEntity animatable) {
        return ANIM;
    }
}
