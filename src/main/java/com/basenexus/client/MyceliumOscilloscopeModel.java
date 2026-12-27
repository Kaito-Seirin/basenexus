package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.MyceliumOscilloscopeItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class MyceliumOscilloscopeModel extends GeoModel<MyceliumOscilloscopeItem> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/item/mycelium_oscilloscope.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/item/mycelium_oscilloscope_3d.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/item/mycelium_oscilloscope.animation.json");

    @Override
    public ResourceLocation getModelResource(MyceliumOscilloscopeItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(MyceliumOscilloscopeItem animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(MyceliumOscilloscopeItem animatable) {
        return ANIM;
    }
}
