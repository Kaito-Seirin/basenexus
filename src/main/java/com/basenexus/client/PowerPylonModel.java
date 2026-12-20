package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.PowerPylonBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class PowerPylonModel extends GeoModel<PowerPylonBlockEntity> {
    private static final ResourceLocation GEO = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/power_pylon.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/power_pylon.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/power_pylon.animation.json");

    @Override
    public ResourceLocation getModelResource(PowerPylonBlockEntity animatable) {
        return GEO;
    }

    @Override
    public ResourceLocation getTextureResource(PowerPylonBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(PowerPylonBlockEntity animatable) {
        return ANIM;
    }
}
