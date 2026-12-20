package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DroneGeoModel extends GeoModel<NexusDroneEntity> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "geo/entity/nexus_drone.geo.json");
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/nexus_drone.png");
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "animations/entity/nexus_drone.animation.json");

    @Override
    public ResourceLocation getModelResource(NexusDroneEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(NexusDroneEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(NexusDroneEntity animatable) {
        return ANIMATION;
    }
}
