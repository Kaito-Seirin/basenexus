package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.OrbitalSupplyPodBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class OrbitalSupplyPodModel extends GeoModel<OrbitalSupplyPodBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/orbital_supply_pod.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/orbital_supply_pod.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/orbital_supply_pod.animation.json");

    @Override
    public ResourceLocation getModelResource(OrbitalSupplyPodBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(OrbitalSupplyPodBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(OrbitalSupplyPodBlockEntity animatable) {
        return ANIM;
    }
}
