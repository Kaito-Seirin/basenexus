package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.PocketAegisGeneratorItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class PocketAegisGeneratorModel extends GeoModel<PocketAegisGeneratorItem> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/item/pocket_aegis_generator.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/item/pocket_aegis_generator_3d.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/item/pocket_aegis_generator.animation.json");

    @Override
    public ResourceLocation getModelResource(PocketAegisGeneratorItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(PocketAegisGeneratorItem animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(PocketAegisGeneratorItem animatable) {
        return ANIM;
    }
}
