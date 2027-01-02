package com.basenexus.client.render;

import com.basenexus.client.DropPodCinematicClient;
import com.basenexus.entity.DropPodEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/**
 * GeckoLib entity renderer for {@link DropPodEntity} supporting {@code aegis}, {@code rust},
 * and {@code supply} variants with emissive glowmasks, plus V28.1 {@code CAVERN_CHAIN} extras
 * aligned strictly to the {@code -Z}-front V28 {@code .geo.json} bone pivots:
 * <ul>
 *   <li>{@code winch_shackle}: {@code (0.0, 2.65, +0.1375)} -> tethered iron chain w/ whip wave</li>
 *   <li>{@code spotlight_left/right}: {@code (±0.475, 2.26, -0.575)} -> nested dual-cone forward-downward beams</li>
 *   <li>{@code lantern_hook}: {@code (0.0, 2.25, -0.6125)} -> real textured vanilla hanging lantern</li>
 * </ul>
 * Hides local rider's pod during {@code 0.0–1.12s} visor interior so steel never clips the camera!
 */
public class DropPodEntityRenderer extends GeoEntityRenderer<DropPodEntity> {
    private static final ResourceLocation BEAM_TEX =
            ResourceLocation.withDefaultNamespace("textures/entity/beacon_beam.png");
    private static final BlockState HANGING_LANTERN_STATE =
            Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    private static final int MAX_CHAIN_SEGMENTS = 96;

    // Exact V28 .geo.json bone pivots in meters (px / 16, front = -Z)
    private static final float WINCH_X = 0.0F;
    private static final float WINCH_Y = 2.65F;
    private static final float WINCH_Z = 0.1375F;
    private static final float SPOT_X = 0.475F;
    private static final float SPOT_Y = 2.26F;
    private static final float SPOT_Z = -0.575F;
    private static final float HOOK_X = 0.0F;
    private static final float HOOK_Y = 2.25F;
    private static final float HOOK_Z = -0.6125F;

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
        // Hide rider's own pod while camera sits inside visor glass behind the 5-bar HUD
        if (DropPodCinematicClient.isInsideVisorFor(entity.getId())) {
            return false;
        }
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
        if (DropPodCinematicClient.isInsideVisorFor(entity.getId())) return;
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        if (entity.getPodMode() != DropPodEntity.PodMode.CAVERN_CHAIN) return;

        float timeSec = (entity.tickCount + partialTick) / 20.0F;

        // 180 - entityYaw aligns local -Z directly with the pod's world front (yaw=180 -> world -Z)
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - entityYaw));
        renderDropChain(entity, partialTick, timeSec, poseStack, bufferSource, packedLight);
        renderSpotlightCones(entity, poseStack, bufferSource);
        renderHangingLantern(entity, timeSec, poseStack, bufferSource);
        poseStack.popPose();
    }

    private void renderDropChain(DropPodEntity entity, float partialTick, float timeSec,
                                 PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        double podY = Mth.lerp(partialTick, entity.yo, entity.getY());
        double winchY = entity.getWinchY();
        double totalLen = winchY - (podY + WINCH_Y);
        if (totalLen <= 0.15D) return;

        int segments = Math.min(MAX_CHAIN_SEGMENTS, Math.max(1, (int) Math.ceil(totalLen / 0.5D)));
        double segH = totalLen / segments;
        int whipTicks = entity.getWhipTicks();
        double whipAge = whipTicks > 0 ? (18.0D - whipTicks) : 99.0D;
        double whipEnv = whipTicks > 0 ? Math.exp(-whipAge / 10.0D) : 0.0D;

        VertexConsumer vc = bufferSource.getBuffer(RenderType.entityCutoutNoCull(BEAM_TEX));
        poseStack.pushPose();
        poseStack.translate(WINCH_X, WINCH_Y, WINCH_Z);
        Matrix4f mat = poseStack.last().pose();

        for (int i = 0; i < segments; i++) {
            double y0 = i * segH;
            double y1 = y0 + segH;
            double x0 = Math.sin(y0 * 0.8D + timeSec * 14.0D) * 0.35D * whipEnv;
            double x1 = Math.sin(y1 * 0.8D + timeSec * 14.0D) * 0.35D * whipEnv;
            double z0 = Math.cos(y0 * 0.65D + timeSec * 11.0D) * 0.14D * whipEnv;
            double z1 = Math.cos(y1 * 0.65D + timeSec * 11.0D) * 0.14D * whipEnv;
            float hw = 0.085F;
            int r = (i % 2 == 0) ? 58 : 38;
            int g = (i % 2 == 0) ? 64 : 42;
            int b = (i % 2 == 0) ? 74 : 50;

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
            poseStack.translate(side * SPOT_X, SPOT_Y, SPOT_Z);
            // Outward horizontal splay (±25°) then XP(-125°) tilts +Y beam axis FORWARD (-Z) and DOWN (-Y, 35°)!
            poseStack.mulPose(Axis.YP.rotationDegrees(-side * 25.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(-125.0F));

            Matrix4f m = poseStack.last().pose();
            // Nested soft dual-cone (outer soft wash 42->0 + crisp inner core 72->0)
            emitConeQuad(vc, m, 0.16F, 2.40F, 10.0F, 1.0F, 0.0F, cr, cg, cb, 42);
            emitConeQuad(vc, m, 0.16F, 2.40F, 10.0F, 0.0F, 1.0F, cr, cg, cb, 42);
            emitConeQuad(vc, m, 0.08F, 1.05F, 8.2F, 1.0F, 0.0F, 225, 248, 255, 72);
            emitConeQuad(vc, m, 0.08F, 1.05F, 8.2F, 0.0F, 1.0F, 225, 248, 255, 72);

            // Subtle star-glare emitter flare
            float gs = 0.28F;
            vc.addVertex(m, -gs, 0.02F, -gs).setColor(255, 255, 255, 165).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, gs, 0.02F, -gs).setColor(cr, cg, cb, 140).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, gs, 0.02F, gs).setColor(255, 255, 255, 165).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -gs, 0.02F, gs).setColor(cr, cg, cb, 140).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            poseStack.popPose();
        }
    }

    private static void emitConeQuad(VertexConsumer vc, Matrix4f m, float r0, float r1, float len,
                                     float ax, float az, int r, int g, int b, int startAlpha) {
        vc.addVertex(m, -r0 * ax, 0.0F, -r0 * az).setColor(r, g, b, startAlpha).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, r0 * ax, 0.0F, r0 * az).setColor(r, g, b, startAlpha).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, r1 * ax, len, r1 * az).setColor(r, g, b, 0).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(m, -r1 * ax, len, -r1 * az).setColor(r, g, b, 0).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 0.0F, 1.0F);
    }

    private void renderHangingLantern(DropPodEntity entity, float timeSec, PoseStack poseStack, MultiBufferSource bufferSource) {
        float swingDecaySec = entity.getPodState() == DropPodEntity.PodState.OPENED
                ? (entity.getOpenedTimer() / 20.0F)
                : 0.0F;
        float swingDeg = (float) (8.0D * Math.sin(1.6D * timeSec) * Math.exp(-swingDecaySec / 6.0D));

        poseStack.pushPose();
        poseStack.translate(HOOK_X, HOOK_Y, HOOK_Z);
        poseStack.mulPose(Axis.ZP.rotationDegrees(swingDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(swingDeg * 0.45F));

        // Short iron tether link down to the lantern bail
        VertexConsumer vc = bufferSource.getBuffer(RenderType.entityCutoutNoCull(BEAM_TEX));
        Matrix4f m = poseStack.last().pose();
        emitChainQuad(vc, m, 0.0F, -0.14F, 0.0F, 0.0F, 0.0F, 0.0F, 0.025F, 0.0F, 48, 54, 62, LightTexture.FULL_BRIGHT);

        // Real textured vanilla hanging lantern scaled cleanly (0.42) under the hook
        float s = 0.42F;
        poseStack.translate(-0.5D * s, -0.14D - 0.56D * s, -0.5D * s);
        poseStack.scale(s, s, s);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                HANGING_LANTERN_STATE, poseStack, bufferSource, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
