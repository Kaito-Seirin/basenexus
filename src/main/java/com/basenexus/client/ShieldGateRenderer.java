package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

import java.util.List;

public class ShieldGateRenderer extends GeoBlockRenderer<ShieldGateBlockEntity> {
    private static ResourceLocation[] presetTex(String suffix) {
        return new ResourceLocation[]{
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_1x2_" + suffix + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_2x3_" + suffix + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_4x4_" + suffix + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_gate_6x5_" + suffix + ".png")
        };
    }

    private static final ResourceLocation[] POST_TEX = presetTex("post");
    private static final ResourceLocation[] ARCH_TEX = presetTex("arch");
    private static final ResourceLocation[] GLOW_TEX = presetTex("glowmask");
    private static final ResourceLocation ENERGY_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_glass.png");

    private static final RenderType GATE_ENERGY_TYPE = GateRenderTypes.createEnergyType(ENERGY_TEX);

    private static int presetIdx(ShieldGateBlockEntity gate) {
        int idx = gate != null ? gate.getPresetIndex() : 1;
        return Math.max(0, Math.min(3, idx));
    }

    public ShieldGateRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new ShieldGateModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                List.of("gate_plinth"),
                List.of(
                        new MultiPartGeoLayer.PartSpec<>(List.of("gate_posts"), null, a -> POST_TEX[presetIdx(a)], false, null),
                        new MultiPartGeoLayer.PartSpec<>(List.of("gate_arch"), null, a -> ARCH_TEX[presetIdx(a)], false, null),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("gate_emitters"), null,
                                a -> GLOW_TEX[presetIdx(a)], true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 2
                        )
                )
        ));
    }

    @Override
    protected void rotateBlock(net.minecraft.core.Direction facing, PoseStack poseStack) {
        // ShieldGateRenderer rotates both the GeoModel frame and the energy barrier uniformly by yaw-to-core
    }

    @Override
    public RenderType getRenderType(ShieldGateBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, ShieldGateBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("gate_posts").ifPresent(b -> b.setHidden(true));
            model.getBone("gate_arch").ifPresent(b -> b.setHidden(true));
            model.getBone("gate_emitters").ifPresent(b -> b.setHidden(true));
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public AABB getRenderBoundingBox(ShieldGateBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(10.0D);
    }

    @Override
    public boolean shouldRenderOffScreen(ShieldGateBlockEntity be) {
        return true;
    }

    @Override
    public void render(ShieldGateBlockEntity gate, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int lod = RenderLodHelper.getLodTier(gate.getBlockPos());
        if (lod >= 3) return;

        BaseCoreBlockEntity core = gate.getLinkedCore();
        int color = core != null ? core.getPaintColor() : 0x00E5FF;
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;

        float width = gate.getGateWidth();
        float height = gate.getGateHeight();
        boolean isArch = gate.getGateStyle() == ShieldGateBlockEntity.STYLE_ARCH && width >= 2.0F;
        float openProg = gate.getOpenProgress();

        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float uvScrollU = (time * 0.06F) % 1.0F;
        float uvScrollV = (time * 0.10F) % 1.0F;
        float pulse = 0.78F + 0.12F * (float) Math.sin(time * 2.6F);

        poseStack.pushPose();
        double yaw = gate.getYawToCore();

        // Align radial offset with the core shield sphere if linked
        if (core != null && core.isShieldActive()) {
            BlockPos gp = gate.getBlockPos();
            BlockPos cp = core.getBlockPos();
            double dx = (gp.getX() + 0.5D) - (cp.getX() + 0.5D);
            double dz = (gp.getZ() + 0.5D) - (cp.getZ() + 0.5D);
            double dy = (gp.getY() + height * 0.4D) - (cp.getY() + 0.5D);
            double horizDist = Math.sqrt(dx * dx + dz * dz);
            double targetR = core.getShieldRadius();
            double sphereHoriz = Math.sqrt(Math.max(1.0D, targetR * targetR - dy * dy));
            double radialOffset = sphereHoriz - horizDist;
            if (Math.abs(radialOffset) <= 3.5D) {
                poseStack.translate(Math.cos(yaw) * radialOffset, 0.0D, Math.sin(yaw) * radialOffset);
            }
        }

        // Render clean GeoBlockModel frame (gate_plinth + MultiPartGeoLayer: gate_posts, gate_arch, gate_emitters)
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        poseStack.mulPose(Axis.YP.rotation((float) (Math.PI * 0.5D - yaw)));
        poseStack.translate(-0.5D, 0.0D, -0.5D);
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.render(gate, partialTick, poseStack, bufferSource, safeLight, packedOverlay);
        poseStack.popPose();

        // Render clean dual-layer hex energy barrier inside opening
        boolean shieldUp = core == null || core.isShieldActive();
        boolean stealth = false;
        Minecraft mc = Minecraft.getInstance();
        boolean isAlly = core == null || mc.player == null || core.isOwnerOrAlly(mc.player.getUUID());
        float doorAlpha = shieldUp ? pulse * (1.0F - openProg * 0.85F) : 0.0F;
        float er = r, eg = g, eb = b;
        if (stealth) {
            er *= 0.40F;
            eg = Math.min(1.0F, eg * 0.85F + 0.10F);
            eb = Math.max(eb, 0.90F);
            doorAlpha *= isAlly ? 0.38F : 0.06F;
        }

        if (doorAlpha > 0.03F) {
            poseStack.pushPose();
            poseStack.translate(0.5D, 0.0D, 0.5D);
            poseStack.mulPose(Axis.YP.rotation((float) (Math.PI * 0.5D - yaw)));
            PoseStack.Pose pose = poseStack.last();

            float halfW = width * 0.5F;
            float slide = openProg * (halfW - 0.12F);
            float innerLeftEnd = -slide;
            float innerRightStart = slide;
            VertexConsumer energyVc = bufferSource.getBuffer(GATE_ENERGY_TYPE);

            for (float zOff : new float[]{-0.05F, 0.05F}) {
                if (isArch) {
                    int cols = 6;
                    float springY = height * 0.65F;
                    float archH = height - springY;
                    for (int c = 0; c < cols; c++) {
                        float lx0 = -halfW + (halfW * c) / cols;
                        float lx1 = -halfW + (halfW * (c + 1)) / cols;
                        if (lx1 > innerLeftEnd) lx1 = innerLeftEnd;
                        if (lx1 > lx0 + 0.01F) {
                            float mx = (lx0 + lx1) * 0.5F;
                            float topY = springY + archH * (float) Math.sqrt(Math.max(0.0D, 1.0D - (mx / halfW) * (mx / halfW)));
                            drawEnergyQuad(energyVc, pose, lx0, 0.125F, lx1, topY, zOff, er, eg, eb, doorAlpha, uvScrollU, uvScrollV);
                        }

                        float rx0 = halfW - (halfW * (c + 1)) / cols;
                        float rx1 = halfW - (halfW * c) / cols;
                        if (rx0 < innerRightStart) rx0 = innerRightStart;
                        if (rx1 > rx0 + 0.01F) {
                            float mx = (rx0 + rx1) * 0.5F;
                            float topY = springY + archH * (float) Math.sqrt(Math.max(0.0D, 1.0D - (mx / halfW) * (mx / halfW)));
                            drawEnergyQuad(energyVc, pose, rx0, 0.125F, rx1, topY, zOff, er, eg, eb, doorAlpha, uvScrollU, uvScrollV);
                        }
                    }
                } else {
                    if (innerLeftEnd > -halfW + 0.02F) {
                        drawEnergyQuad(energyVc, pose, -halfW, 0.125F, innerLeftEnd, height, zOff, er, eg, eb, doorAlpha, uvScrollU, uvScrollV);
                    }
                    if (halfW > innerRightStart + 0.02F) {
                        drawEnergyQuad(energyVc, pose, innerRightStart, 0.125F, halfW, height, zOff, er, eg, eb, doorAlpha, uvScrollU, uvScrollV);
                    }
                }
            }
            poseStack.popPose();
        }

        // Docking hex-energy collar (left/right side wings + top hood) sealing large gates into the curved dome
        if (shieldUp && core != null) {
            poseStack.pushPose();
            poseStack.translate(0.5D, 0.0D, 0.5D);
            poseStack.mulPose(Axis.YP.rotation((float) (Math.PI * 0.5D - yaw)));
            PoseStack.Pose collarPose = poseStack.last();
            float halfW = width * 0.5F;
            float rShield = Math.max(4.0F, core.getShieldRadius());
            float wingDepth = Math.min(3.5F, Math.max(0.85F, (halfW * halfW + height * height * 0.22F) / (2.0F * rShield) + 0.55F));
            float wingAlpha = pulse * 0.72F;
            VertexConsumer collarVc = bufferSource.getBuffer(GATE_ENERGY_TYPE);

            // Left wing (-halfW, z: 0 -> -wingDepth)
            drawSideWingQuad(collarVc, collarPose, -halfW, 0.125F, height, 0.0F, -wingDepth, er, eg, eb, wingAlpha, uvScrollU, uvScrollV);
            // Right wing (+halfW, z: 0 -> -wingDepth)
            drawSideWingQuad(collarVc, collarPose, halfW, 0.125F, height, 0.0F, -wingDepth, er, eg, eb, wingAlpha, uvScrollU, uvScrollV);
            // Top hood (y = height, x: -halfW -> +halfW, z: 0 -> -wingDepth)
            drawTopHoodQuad(collarVc, collarPose, -halfW, halfW, height, 0.0F, -wingDepth, er, eg, eb, wingAlpha, uvScrollU, uvScrollV);
            poseStack.popPose();
        }

        poseStack.popPose();
    }

    private static void drawSideWingQuad(VertexConsumer vc, PoseStack.Pose pose,
                                         float x, float y0, float y1, float z0, float z1,
                                         float r, float g, float b, float a,
                                         float uvScrollU, float uvScrollV) {
        float u0 = z0 * 0.55F + uvScrollU, u1 = z1 * 0.55F + uvScrollU;
        float v0 = y0 * 0.55F + uvScrollV, v1 = y1 * 0.55F + uvScrollV;
        vc.addVertex(pose.pose(), x, y0, z0).setColor(r, g, b, a).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
        vc.addVertex(pose.pose(), x, y0, z1).setColor(r, g, b, a).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
        vc.addVertex(pose.pose(), x, y1, z1).setColor(r, g, b, a).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
        vc.addVertex(pose.pose(), x, y1, z0).setColor(r, g, b, a).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
    }

    private static void drawTopHoodQuad(VertexConsumer vc, PoseStack.Pose pose,
                                        float x0, float x1, float y, float z0, float z1,
                                        float r, float g, float b, float a,
                                        float uvScrollU, float uvScrollV) {
        float u0 = x0 * 0.55F + uvScrollU, u1 = x1 * 0.55F + uvScrollU;
        float v0 = z0 * 0.55F + uvScrollV, v1 = z1 * 0.55F + uvScrollV;
        vc.addVertex(pose.pose(), x0, y, z0).setColor(r, g, b, a).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1, y, z0).setColor(r, g, b, a).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1, y, z1).setColor(r, g, b, a).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x0, y, z1).setColor(r, g, b, a).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
    }

    private static void drawEnergyQuad(VertexConsumer vc, PoseStack.Pose pose,
                                       float x0, float y0, float x1, float y1, float z,
                                       float r, float g, float b, float a,
                                       float uvScrollU, float uvScrollV) {
        float u0 = x0 * 0.55F + uvScrollU;
        float u1 = x1 * 0.55F + uvScrollU;
        float v0 = y0 * 0.55F + uvScrollV;
        float v1 = y1 * 0.55F + uvScrollV;
        vc.addVertex(pose.pose(), x0, y0, z).setColor(r, g, b, a).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
        vc.addVertex(pose.pose(), x1, y0, z).setColor(r, g, b, a).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
        vc.addVertex(pose.pose(), x1, y1, z).setColor(r, g, b, a).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
        vc.addVertex(pose.pose(), x0, y1, z).setColor(r, g, b, a).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
    }

    private static final class GateRenderTypes extends RenderStateShard {
        private GateRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType createEnergyType(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_gate_energy",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    1024, false, true, state);
        }
    }
}
