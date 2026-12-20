package com.basenexus.client;

import com.basenexus.block.SensorRadarBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class SensorRadarRenderer extends GeoBlockRenderer<SensorRadarBlockEntity> {
    public SensorRadarRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new SensorRadarModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(SensorRadarBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public AABB getRenderBoundingBox(SensorRadarBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 3.0D, 2.0D);
    }

    @Override
    // Sodium-friendly culling
    public boolean shouldRenderOffScreen(SensorRadarBlockEntity be) {
        return true;
    }
}
