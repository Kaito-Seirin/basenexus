package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.OutpostTeleporterBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class OutpostTeleporterModel extends GeoModel<OutpostTeleporterBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/outpost_teleporter.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/outpost_teleporter.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/outpost_teleporter.animation.json");

    @Override
    public ResourceLocation getModelResource(OutpostTeleporterBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(OutpostTeleporterBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(OutpostTeleporterBlockEntity animatable) {
        return ANIM;
    }
}
