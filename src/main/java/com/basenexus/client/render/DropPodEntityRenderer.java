package com.basenexus.client.render;

import com.basenexus.client.DropPodCinematicClient;
import com.basenexus.entity.DropPodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/**
 * GeckoLib entity renderer for {@link DropPodEntity} supporting {@code aegis}, {@code rust},
 * and {@code supply} variants with emissive glowmasks, plus V28 {@code CAVERN_CHAIN} extras:
 * <ul>
 *   <li>Vertical tethered iron chain up to {@code DATA_WINCH_Y} (cap 96 segments) w/ whip wave</li>
 *   <li>Dual fake-volumetric downward spotlight cones (10m, 35° down, ±25° splay) + star-glare quads</li>
 *   <li>Hanging amber work lantern under the front hatch swinging with damped pendulum physics</li>
 * </ul>
 * ZERO block light edits!
 */
public class DropPodEntityRenderer extends GeoEntityRenderer<DropPodEntity> {
    private static final ResourceLocation BEAM_TEX =
            ResourceLocation.withDefaultNamespace("textures/entity/beacon_beam.png");
    private static final int MAX_CHAIN_SEGMENTS = 96;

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
        if (entity.getPodState() == DropPodEntity.PodState.FALLING
                || entity.getPodMode() == DropPodEntity.PodMode.CAVERN_CHAIN
                || DropPodCinematicClient.isTracking(entity.getId())) {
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

    @Override
    public void render(DropPodEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        if (entity.getPodMode() != DropPodEntity.PodMode.CAVERN_CHAIN) return;

        float timeSec = (entity.tickCount + partialTick) / 20.0F;
        renderDropChain(entity, partialTick, timeSec, poseStack, bufferSource, packedLight);

        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-entityYaw));
        renderSpotlightCones(entity, poseStack, bufferSource);
        renderHangingLantern(entity, timeSec, poseStack, bufferSource);
        poseStack.popPose();
    }

    private void renderDropChain(DropPodEntity entity, float partialTick, float timeSec,
                                 PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        double podY = Mth.lerp(partialTick, entity.yo, entity.getY());
        double winchY = entity.getWinchY();
        double totalLen = winchY - (podY + 2.95D);
        if (totalLen <= 0.25D) return;

        int segments = Math.min(MAX_CHAIN_SEGMENTS, Math.max(1, (int) Math.ceil(totalLen / 0.5D)));
        double segH = totalLen / segments;
        int whipTicks = entity.getWhipTicks();
        double whipAge = whipTicks > 0 ? (18.0D - whipTicks) : 99.0D;
        double whipEnv = whipTicks > 0 ? Math.exp(-whipAge / 10.0D) : 0.0D;

        VertexConsumer vc = bufferSource.getBuffer(RenderType.entityCutoutNoCull(BEAM_TEX));
        poseStack.pushPose();
        Matrix4f mat = poseStack.last().pose();

        for (int i = 0; i < segments; i++) {
            double y0 = 2.95D + i * segH;
            double y1 = y0 + segH;
            double x0 = Math.sin(y0 * 0.8D + timeSec * 14.0D) * 0.35D * whipEnv;
            double x1 = Math.sin(y1 * 0.8D + timeSec * 14.0D) * 0.35D * whipEnv;
            double z0 = Math.cos(y0 * 0.65D + timeSec * 11.0D) * 0.14D * whipEnv;
            double z1 = Math.cos(y1 * 0.65D + timeSec * 11.0D) * 0.14D * whipEnv;
            float hw = 0.09F;
            int r = (i % 2 == 0) ? 58 : 38;
            int g = (i % 2 == 0) ? 64 : 42;
            int b = (i % 2 == 0) ? 74 : 50;

            // Crossed dark-iron chain link quads (alternating planes!)
            emitChainQuad(vc, mat, (float) x0, (float) y0, (float) z0, (float) x1, (float) y1, (float) z1, hw, 0.0F, r, g, b, packedLight);
            emitChainQuad(vc, mat, (float) x0, (float) y0, (float) z0, (float) x1, (float) y1, (float) z1, 0.0F, hw, r, g, b, packedLight);
        }
        poseStack.popPose();
    }

    private static void emitChainQuad(VertexConsumer vc, Matrix4f mat,
                                      float x0, float y0, float z0, float x1, float y1, float z1,
                                      float ox, float oz, int r, int g, int b, int light) {
        vc.addVertex(mat, x0 - ox, y0, z0 - oz).setColor(r, g, b, 255).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(mat, x0 + ox, y0, z0 + oz).setColor(r, g, b, 255).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(mat, x1 + ox, y1, z1 + oz).setColor(r, g, b, 255).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(mat, x1 - ox, y1, z1 - oz).setColor(r, g, b, 255).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
    }

    private void renderSpotlightCones(DropPodEntity entity, PoseStack poseStack, MultiBufferSource bufferSource) {
        String v = entity.getVariant();
        int rgb = "rust".equals(v) ? 0xFFB030 : ("supply".equals(v) ? 0xA6FF4D : 0x35D0FF);
        int cr = (rgb >> 16) & 0xFF;
        int cg = (rgb >> 8) & 0xFF;
        int cb = rgb & 0xFF;

        VertexConsumer vc = bufferSource.getBuffer(RenderType.beaconBeam(BEAM_TEX, true));
        for (int side = -1; side <= 1; side += 2) {
            poseStack.pushPose();
            poseStack.translate(side * 0.72D, 2.15D, 0.68D);
            poseStack.mulPose(Axis.YP.rotationDegrees(side * 25.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(55.0F)); // 35° pitched downward from horizontal!

            Matrix4f m = poseStack.last().pose();
            float len = 10.0F;
            float r0 = 0.14F;
            float r1 = 2.05F;
            // Crossed additive cone planes for crisp fake-volumetric beam from all camera angles
            emitConeQuad(vc, m, r0, r1, len, 1.0F, 0.0F, cr, cg, cb);
            emitConeQuad(vc, m, r0, r1, len, 0.0F, 1.0F, cr, cg, cb);

            // Bright star-glare quad right at emitter lens
            float gs = 0.42F;
            vc.addVertex(m, -gs, 0.02F, -gs).setColor(255, 255, 255, 200).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, gs, 0.02F, -gs).setColor(cr, cg, cb, 180).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, gs, 0.02F, gs).setColor(255, 255, 255, 200).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -gs, 0.02F, gs).setColor(cr, cg, cb, 180).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            poseStack.popPose();
        }
    }

    private static void emitConeQuad(VertexConsumer vc, Matrix4f m, float r0, float r1, float len,
                                     float ax, float az, int r, int g, int b) {
        vc.addVertex(m, -r0 * ax, 0.0F, -r0 * az).setColor(r, g, b, 110).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, r0 * ax, 0.0F, r0 * az).setColor(r, g, b, 110).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, r1 * ax, len, r1 * az).setColor(r, g, b, 0).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, -r1 * ax, len, -r1 * az).setColor(r, g, b, 0).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
    }

    private void renderHangingLantern(DropPodEntity entity, float timeSec, PoseStack poseStack, MultiBufferSource bufferSource) {
        float swingDecaySec = entity.getPodState() == DropPodEntity.PodState.OPENED
                ? (entity.getOpenedTimer() / 20.0F)
                : 0.0F;
        float swingDeg = (float) (8.0D * Math.sin(1.6D * timeSec) * Math.exp(-swingDecaySec / 6.0D));

        poseStack.pushPose();
        poseStack.translate(0.0D, 1.92D, 0.88D);
        poseStack.mulPose(Axis.ZP.rotationDegrees(swingDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(swingDeg * 0.45F));

        VertexConsumer vc = bufferSource.getBuffer(RenderType.entityCutoutNoCull(BEAM_TEX));
        Matrix4f m = poseStack.last().pose();
        // Short chain drop
        emitChainQuad(vc, m, 0.0F, -0.26F, 0.0F, 0.0F, 0.0F, 0.0F, 0.03F, 0.0F, 45, 50, 58, LightTexture.FULL_BRIGHT);
        // Compact glowing amber lantern body
        float hw = 0.11F;
        float yTop = -0.26F;
        float yBot = -0.52F;
        emitBoxSide(vc, m, -hw, yBot, hw, hw, yTop, hw, 255, 192, 68);
        emitBoxSide(vc, m, hw, yBot, -hw, -hw, yTop, -hw, 255, 192, 68);
        emitBoxSide(vc, m, -hw, yBot, -hw, -hw, yTop, hw, 240, 170, 50);
        emitBoxSide(vc, m, hw, yBot, hw, hw, yTop, -hw, 240, 170, 50);
        poseStack.popPose();
    }

    private static void emitBoxSide(VertexConsumer vc, Matrix4f m,
                                    float x0, float y0, float z0, float x1, float y1, float z1,
                                    int r, int g, int b) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, 255).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, x1, y0, z1).setColor(r, g, b, 255).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, 255).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, x0, y1, z0).setColor(r, g, b, 255).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
    }
}
