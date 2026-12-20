package com.basenexus.compat.create;

import com.basenexus.BaseNexusMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class CreateKineticInputModel extends GeoModel<CreateKineticInputBlockEntity> {
    @Override
    public ResourceLocation getModelResource(CreateKineticInputBlockEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/kinetic_input.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(CreateKineticInputBlockEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_chassis.png");
    }

    @Override
    public ResourceLocation getAnimationResource(CreateKineticInputBlockEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/kinetic_input.animation.json");
    }
}
