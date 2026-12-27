package com.basenexus.compat.create;

import com.basenexus.BaseNexusMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class CreateKineticInputModel extends GeoModel<CreateKineticInputBlockEntity> {
    private static final ResourceLocation MODEL_T0 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/kinetic_input.geo.json");
    private static final ResourceLocation TEX_T0 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_input.png");
    private static final ResourceLocation ANIM_T0 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/kinetic_input.animation.json");

    private static final ResourceLocation MODEL_MK2 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/kinetic_input_mk2.geo.json");
    private static final ResourceLocation TEX_MK2 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_input_mk2.png");
    private static final ResourceLocation ANIM_MK2 = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/kinetic_input_mk2.animation.json");

    @Override
    public ResourceLocation getModelResource(CreateKineticInputBlockEntity animatable) {
        return animatable != null && animatable.getKineticTier() >= 1 ? MODEL_MK2 : MODEL_T0;
    }

    @Override
    public ResourceLocation getTextureResource(CreateKineticInputBlockEntity animatable) {
        return animatable != null && animatable.getKineticTier() >= 1 ? TEX_MK2 : TEX_T0;
    }

    @Override
    public ResourceLocation getAnimationResource(CreateKineticInputBlockEntity animatable) {
        return animatable != null && animatable.getKineticTier() >= 1 ? ANIM_MK2 : ANIM_T0;
    }
}
