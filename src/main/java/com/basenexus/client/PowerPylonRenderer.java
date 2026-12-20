package com.basenexus.client;

import com.basenexus.block.PowerPylonBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class PowerPylonRenderer extends GeoBlockRenderer<PowerPylonBlockEntity> {
    public PowerPylonRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new PowerPylonModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(PowerPylonBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public AABB getRenderBoundingBox(PowerPylonBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 5.0D, 2.0D);
    }

    @Override
    // Sodium-friendly culling
    public boolean shouldRenderOffScreen(PowerPylonBlockEntity be) {
        return true;
    }
}
