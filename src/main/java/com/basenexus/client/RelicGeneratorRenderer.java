package com.basenexus.client;

import com.basenexus.block.RelicGeneratorBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class RelicGeneratorRenderer extends GeoBlockRenderer<RelicGeneratorBlockEntity> {
    public RelicGeneratorRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new RelicGeneratorModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(RelicGeneratorBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public AABB getRenderBoundingBox(RelicGeneratorBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.5D, 3.5D, 2.5D);
    }

    @Override
    public boolean shouldRenderOffScreen(RelicGeneratorBlockEntity be) {
        return true;
    }
}
