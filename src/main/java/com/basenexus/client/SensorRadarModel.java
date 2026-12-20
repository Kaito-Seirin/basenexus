package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SensorRadarBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class SensorRadarModel extends GeoModel<SensorRadarBlockEntity> {
    private static final ResourceLocation GEO = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/sensor_radar.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/sensor_radar.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/sensor_radar.animation.json");

    @Override
    public ResourceLocation getModelResource(SensorRadarBlockEntity animatable) {
        return GEO;
    }

    @Override
    public ResourceLocation getTextureResource(SensorRadarBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(SensorRadarBlockEntity animatable) {
        return ANIM;
    }
}
