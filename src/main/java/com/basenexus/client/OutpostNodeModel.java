package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.OutpostNodeBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class OutpostNodeModel extends GeoModel<OutpostNodeBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/outpost_node.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/outpost_node.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/outpost_node.animation.json");

    private static final ResourceLocation MODEL_CORRUPTED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/outpost_node_corrupted.geo.json");
    private static final ResourceLocation TEX_CORRUPTED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/outpost_node_corrupted.png");
    private static final ResourceLocation ANIM_CORRUPTED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/outpost_node_corrupted.animation.json");

    @Override
    public ResourceLocation getModelResource(OutpostNodeBlockEntity animatable) {
        return animatable.isCorrupted() ? MODEL_CORRUPTED : MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(OutpostNodeBlockEntity animatable) {
        return animatable.isCorrupted() ? TEX_CORRUPTED : TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(OutpostNodeBlockEntity animatable) {
        return animatable.isCorrupted() ? ANIM_CORRUPTED : ANIM;
    }
}
