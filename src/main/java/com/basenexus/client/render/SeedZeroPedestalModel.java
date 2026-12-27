package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SeedZeroPedestalBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

public class SeedZeroPedestalModel extends GeoModel<SeedZeroPedestalBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/seed_zero_pedestal.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/seed_zero_pedestal.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/seed_zero_pedestal.animation.json");

    @Override
    public ResourceLocation getModelResource(SeedZeroPedestalBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SeedZeroPedestalBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(SeedZeroPedestalBlockEntity animatable) {
        return ANIM;
    }

    @Override
    public void setCustomAnimations(SeedZeroPedestalBlockEntity animatable, long instanceId,
                                    AnimationState<SeedZeroPedestalBlockEntity> state) {
        super.setCustomAnimations(animatable, instanceId, state);
        GeoBone caseBone = getAnimationProcessor().getBone("mounted_case");
        if (caseBone != null && animatable != null) {
            caseBone.setHidden(!animatable.hasCase() && !animatable.isUnclamping());
        }
    }
}
