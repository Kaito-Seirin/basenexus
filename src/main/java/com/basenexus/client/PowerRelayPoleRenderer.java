package com.basenexus.client;

import com.basenexus.block.PoleTier;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class PowerRelayPoleRenderer extends GeoBlockRenderer<PowerRelayPoleBlockEntity> {
    public PowerRelayPoleRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new PowerRelayPoleModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(PowerRelayPoleBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public AABB getRenderBoundingBox(PowerRelayPoleBlockEntity be) {
        PoleTier tier = be.getTier();
        double rx = tier.baseRadiusXZ + 2.0D;
        double h = tier.maxYOffset + 2.0D;
        return new AABB(be.getBlockPos()).inflate(rx, h, rx);
    }

    @Override
    public boolean shouldRenderOffScreen(PowerRelayPoleBlockEntity be) {
        return true;
    }
}
