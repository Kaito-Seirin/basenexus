package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ControlTerminalBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class ControlTerminalModel extends GeoModel<ControlTerminalBlockEntity> {
    private static final ResourceLocation GEO = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/control_terminal.geo.json");
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/control_terminal.png");
    private static final ResourceLocation ANIM = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/control_terminal.animation.json");

    @Override
    public ResourceLocation getModelResource(ControlTerminalBlockEntity animatable) {
        return GEO;
    }

    @Override
    public ResourceLocation getTextureResource(ControlTerminalBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(ControlTerminalBlockEntity animatable) {
        return ANIM;
    }
}
