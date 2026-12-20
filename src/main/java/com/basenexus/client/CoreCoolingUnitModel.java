package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class CoreCoolingUnitModel extends GeoModel<CoreCoolingUnitBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/core_cooling_unit.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/core_cooling_unit.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/core_cooling_unit.animation.json");

    @Override
    public ResourceLocation getModelResource(CoreCoolingUnitBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(CoreCoolingUnitBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(CoreCoolingUnitBlockEntity animatable) {
        return ANIM;
    }
}
