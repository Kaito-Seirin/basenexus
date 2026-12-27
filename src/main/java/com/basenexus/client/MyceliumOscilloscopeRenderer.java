package com.basenexus.client;

import com.basenexus.item.MyceliumOscilloscopeItem;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import javax.annotation.Nullable;

public class MyceliumOscilloscopeRenderer extends GeoItemRenderer<MyceliumOscilloscopeItem> {
    public MyceliumOscilloscopeRenderer() {
        super(new MyceliumOscilloscopeModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(MyceliumOscilloscopeItem animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
