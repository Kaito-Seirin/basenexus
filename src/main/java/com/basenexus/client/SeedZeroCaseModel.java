package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.SeedZeroCaseItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class SeedZeroCaseModel extends GeoModel<SeedZeroCaseItem> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/item/seed_zero_case.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/item/seed_zero_case_3d.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/item/seed_zero_case.animation.json");

    @Override
    public ResourceLocation getModelResource(SeedZeroCaseItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SeedZeroCaseItem animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(SeedZeroCaseItem animatable) {
        return ANIM;
    }
}
