package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class BaseCoreModel extends GeoModel<BaseCoreBlockEntity> {
    private static final ResourceLocation[] PEDESTAL_TEX = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t0_pedestal.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t1_pedestal.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t2_pedestal.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t3_pedestal.png")
    };
    private static final ResourceLocation PEDESTAL_BROKEN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken_pedestal.png");

    private static final ResourceLocation[] ANIMS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t0.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t1.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t2.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t3.animation.json")
    };
    private static final ResourceLocation ANIM_BROKEN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_broken.animation.json");

    private static final ResourceLocation GEO_T0 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t0.geo.json");
    private static final ResourceLocation GEO_T1 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t1.geo.json");
    private static final ResourceLocation GEO_T2 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t2.geo.json");
    private static final ResourceLocation GEO_T3 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t3.geo.json");
    private static final ResourceLocation GEO_BROKEN = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_broken.geo.json");

    @Override
    public ResourceLocation getModelResource(BaseCoreBlockEntity animatable) {
        if (animatable.isBroken()) return GEO_BROKEN;
        return switch (animatable.getTier()) {
            case 0 -> GEO_T0;
            case 1 -> GEO_T1;
            case 2 -> GEO_T2;
            default -> GEO_T3;
        };
    }

    @Override
    public ResourceLocation getTextureResource(BaseCoreBlockEntity animatable) {
        if (animatable.isBroken()) return PEDESTAL_BROKEN;
        int t = Math.max(0, Math.min(3, animatable.getTier()));
        return PEDESTAL_TEX[t];
    }

    @Override
    public ResourceLocation getAnimationResource(BaseCoreBlockEntity animatable) {
        if (animatable.isBroken()) return ANIM_BROKEN;
        int t = Math.max(0, Math.min(3, animatable.getTier()));
        return ANIMS[t];
    }
}
