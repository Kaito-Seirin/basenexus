package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class InfectedCoreModel extends GeoModel<InfectedCoreBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core.animation.json");

    @Override
    public ResourceLocation getModelResource(InfectedCoreBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(InfectedCoreBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(InfectedCoreBlockEntity animatable) {
        return ANIM;
    }
}
