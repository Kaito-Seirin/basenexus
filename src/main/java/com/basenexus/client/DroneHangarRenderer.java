package com.basenexus.client;

import com.basenexus.block.DroneHangarBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class DroneHangarRenderer extends GeoBlockRenderer<DroneHangarBlockEntity> {
    public DroneHangarRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new DroneHangarModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(DroneHangarBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public AABB getRenderBoundingBox(DroneHangarBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(3.0D);
    }
}
