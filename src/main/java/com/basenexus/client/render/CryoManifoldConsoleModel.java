package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.CryoManifoldConsoleBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class CryoManifoldConsoleModel extends GeoModel<CryoManifoldConsoleBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/cryo_manifold_console.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/cryo_manifold_console.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/cryo_manifold_console.animation.json");

    @Override
    public ResourceLocation getModelResource(CryoManifoldConsoleBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(CryoManifoldConsoleBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(CryoManifoldConsoleBlockEntity animatable) {
        return ANIM;
    }
}
