package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class InfectedCoreModel extends GeoModel<InfectedCoreBlockEntity> {
    private static final ResourceLocation[] GEO_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t0.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t1.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t2.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t3.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t4.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/infected_core_t5.geo.json")
    };
    private static final ResourceLocation[] TEX_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t0.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t1.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t2.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t3.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t4.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/infected_core_t5.png")
    };
    private static final ResourceLocation[] ANIM_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t0.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t1.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t2.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t3.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t4.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/infected_core_t5.animation.json")
    };

    private static int clampTier(InfectedCoreBlockEntity animatable) {
        if (animatable == null) return 1;
        return Math.max(0, Math.min(InfectedCoreBlockEntity.MAX_TIER, animatable.getTier()));
    }

    @Override
    public ResourceLocation getModelResource(InfectedCoreBlockEntity animatable) {
        return GEO_TIERS[clampTier(animatable)];
    }

    @Override
    public ResourceLocation getTextureResource(InfectedCoreBlockEntity animatable) {
        return TEX_TIERS[clampTier(animatable)];
    }

    @Override
    public ResourceLocation getAnimationResource(InfectedCoreBlockEntity animatable) {
        return ANIM_TIERS[clampTier(animatable)];
    }
}
