package com.basenexus.client.render;

import com.basenexus.client.DropPodCinematicClient;
import com.basenexus.entity.DropPodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/**
 * GeckoLib entity renderer for {@link DropPodEntity} supporting {@code aegis}, {@code rust},
 * and {@code supply} variants with emissive glowmasks via {@link AutoGlowingGeoLayer}.
 */
public class DropPodEntityRenderer extends GeoEntityRenderer<DropPodEntity> {
    public DropPodEntityRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new DropPodEntityModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        this.shadowRadius = 0.85F;
    }

    @Override
    public RenderType getRenderType(DropPodEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    @Override
    public boolean shouldRender(DropPodEntity entity, Frustum camera, double camX, double camY, double camZ) {
        // Never cull plunging pods or active cinematic target pods during orbit pullback
        if (entity.getPodState() == DropPodEntity.PodState.FALLING || DropPodCinematicClient.isTracking(entity.getId())) {
            return true;
        }
        return super.shouldRender(entity, camera, camX, camY, camZ);
    }

    @Override
    public void preRender(PoseStack poseStack, DropPodEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        this.shadowRadius = animatable.getPodState() == DropPodEntity.PodState.FALLING ? 0.55F : 0.90F;
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }
}
