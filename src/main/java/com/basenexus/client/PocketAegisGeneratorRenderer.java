package com.basenexus.client;

import com.basenexus.item.PocketAegisGeneratorItem;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import javax.annotation.Nullable;

public class PocketAegisGeneratorRenderer extends GeoItemRenderer<PocketAegisGeneratorItem> {
    public PocketAegisGeneratorRenderer() {
        super(new PocketAegisGeneratorModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(PocketAegisGeneratorItem animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
