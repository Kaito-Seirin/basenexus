package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.DecontaminationChamberBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class DecontaminationChamberModel extends GeoModel<DecontaminationChamberBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/decon_chamber_controller.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/decon_chamber_controller.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/decon_chamber_controller.animation.json");

    @Override
    public ResourceLocation getModelResource(DecontaminationChamberBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(DecontaminationChamberBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(DecontaminationChamberBlockEntity animatable) {
        return ANIM;
    }
}
