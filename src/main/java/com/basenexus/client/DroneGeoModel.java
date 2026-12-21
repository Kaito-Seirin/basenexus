package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DroneGeoModel extends GeoModel<NexusDroneEntity> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "geo/entity/nexus_drone.geo.json");
    private static final ResourceLocation TEXTURE_BUILDER = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/nexus_drone_builder.png");
    private static final ResourceLocation TEXTURE_LOGISTICS = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/nexus_drone_logistics.png");
    private static final ResourceLocation TEXTURE_SCOUT = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/nexus_drone_scout.png");
    private static final ResourceLocation TEXTURE_EVACUATOR = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/nexus_drone_evacuator.png");
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "animations/entity/nexus_drone.animation.json");

    private static final ResourceLocation ARK_MODEL = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "geo/entity/ark_cargo_drone.geo.json");
    private static final ResourceLocation ARK_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "textures/entity/ark_cargo_drone.png");
    private static final ResourceLocation ARK_ANIMATION = ResourceLocation.fromNamespaceAndPath(
            BaseNexusMod.MOD_ID, "animations/entity/ark_cargo_drone.animation.json");

    @Override
    public ResourceLocation getModelResource(NexusDroneEntity animatable) {
        return animatable.isArkEvacActive() ? ARK_MODEL : MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(NexusDroneEntity animatable) {
        if (animatable.isArkEvacActive()) {
            return ARK_TEXTURE;
        }
        return switch (animatable.getRole()) {
            case BUILDER -> TEXTURE_BUILDER;
            case LOGISTICS -> TEXTURE_LOGISTICS;
            case SCOUT -> TEXTURE_SCOUT;
            case EVACUATOR -> TEXTURE_EVACUATOR;
        };
    }

    @Override
    public ResourceLocation getAnimationResource(NexusDroneEntity animatable) {
        return animatable.isArkEvacActive() ? ARK_ANIMATION : ANIMATION;
    }
}
