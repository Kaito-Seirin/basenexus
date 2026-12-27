package com.basenexus.client;

import com.basenexus.block.SporeVivariumBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class SporeVivariumRenderer extends GeoBlockRenderer<SporeVivariumBlockEntity> {
    public SporeVivariumRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new SporeVivariumModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(SporeVivariumBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    @Override
    public AABB getRenderBoundingBox(SporeVivariumBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1.5D, 3.5D, 1.5D);
    }
}
