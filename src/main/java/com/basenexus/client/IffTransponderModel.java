package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.IffTransponderBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class IffTransponderModel extends GeoModel<IffTransponderBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/iff_transponder.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/iff_transponder.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/iff_transponder.animation.json");

    @Override
    public ResourceLocation getModelResource(IffTransponderBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(IffTransponderBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(IffTransponderBlockEntity animatable) {
        return ANIM;
    }
}
