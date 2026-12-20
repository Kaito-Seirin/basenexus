package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.DroneHangarBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DroneHangarModel extends GeoModel<DroneHangarBlockEntity> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/drone_hangar.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/drone_hangar.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/drone_hangar.animation.json");

    @Override
    public ResourceLocation getModelResource(DroneHangarBlockEntity animatable) { return MODEL; }

    @Override
    public ResourceLocation getTextureResource(DroneHangarBlockEntity animatable) { return TEX; }

    @Override
    public ResourceLocation getAnimationResource(DroneHangarBlockEntity animatable) { return ANIM; }
}
