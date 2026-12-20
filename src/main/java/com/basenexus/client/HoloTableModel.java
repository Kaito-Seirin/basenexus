package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class HoloTableModel extends GeoModel<HoloTacticalTableBlockEntity> {
    private static final ResourceLocation GEO = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/holo_tactical_table.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/holo_tactical_table.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/holo_tactical_table.animation.json");

    @Override
    public ResourceLocation getModelResource(HoloTacticalTableBlockEntity animatable) {
        return GEO;
    }

    @Override
    public ResourceLocation getTextureResource(HoloTacticalTableBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(HoloTacticalTableBlockEntity animatable) {
        return ANIM;
    }
}
