package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SporeVivariumBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class SporeVivariumModel extends GeoModel<SporeVivariumBlockEntity> {
    private static final ResourceLocation GEO = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/spore_vivarium.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/spore_vivarium.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/spore_vivarium.animation.json");

    @Override
    public ResourceLocation getModelResource(SporeVivariumBlockEntity animatable) {
        return GEO;
    }

    @Override
    public ResourceLocation getTextureResource(SporeVivariumBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(SporeVivariumBlockEntity animatable) {
        return ANIM;
    }
}
