package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class HoloTableRenderer extends GeoBlockRenderer<HoloTacticalTableBlockEntity> {
    private static final ResourceLocation HOLO_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/ind_cyan.png");

    private static final ResourceLocation TABLE_TOP_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/table_top.png");

    public HoloTableRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new HoloTableModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                java.util.List.of("table_base"),
                java.util.List.of(
                        MultiPartGeoLayer.PartSpec.fullBright(TABLE_TOP_TEX, "table_top")
                )
        ));
    }

    @Override
    public RenderType getRenderType(HoloTacticalTableBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, HoloTacticalTableBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("table_top").ifPresent(b -> b.setHidden(true));
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public AABB getRenderBoundingBox(HoloTacticalTableBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 3.0D, 2.0D);
    }

    @Override
    // Sodium-friendly culling
    public boolean shouldRenderOffScreen(HoloTacticalTableBlockEntity be) {
        return true;
    }

    @Override
    public void render(HoloTacticalTableBlockEntity animatable, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        super.render(animatable, partialTick, poseStack, bufferSource, packedLight, packedOverlay);

        int lod = RenderLodHelper.getLodTier(animatable.getBlockPos());
        if (lod >= 2 || animatable.getLevel() == null) return;

        BaseCoreBlockEntity core = ShieldGateBlockEntity.findNearestCore(animatable.getLevel(), animatable.getBlockPos(), 64.0D);
        float r = 0.05F;
        float g = 0.92F;
        float b = 1.00F;

        float angle = (System.currentTimeMillis() % 8000L) / 8000.0F * 360.0F;
        poseStack.pushPose();
        poseStack.translate(0.5D, 1.32D, 0.5D);
        poseStack.mulPose(Axis.YP.rotationDegrees(angle));

        VertexConsumer vc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(HOLO_TEX));
        PoseStack.Pose pose = poseStack.last();

        float gridR = 0.90F;
        int gridSteps = lod == 0 ? 4 : 2;
        for (int i = -gridSteps; i <= gridSteps; i++) {
            float off = i * (gridR / gridSteps);
            drawHoloLine(vc, pose, -gridR, 0.0F, off, gridR, 0.0F, off, 0.012F, r, g, b, 0.68F);
            drawHoloLine(vc, pose, off, 0.0F, -gridR, off, 0.0F, gridR, 0.012F, r, g, b, 0.68F);
        }

        float domeR = 0.82F;
        int shapeMode = core != null ? core.getShieldShapeMode() : 0;
        if (shapeMode == 1) {
            float h = domeR * 0.85F;
            drawHoloLine(vc, pose, -h, 0, -h, h, 0, -h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, 0, -h, h, 0, h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, 0, h, -h, 0, h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, -h, 0, h, -h, 0, -h, 0.014F, r, g, b, 0.82F);

            drawHoloLine(vc, pose, -h, h, -h, h, h, -h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, h, -h, h, h, h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, h, h, -h, h, h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, -h, h, h, -h, h, -h, 0.014F, r, g, b, 0.82F);

            drawHoloLine(vc, pose, -h, 0, -h, -h, h, -h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, 0, -h, h, h, -h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, h, 0, h, h, h, h, 0.014F, r, g, b, 0.82F);
            drawHoloLine(vc, pose, -h, 0, h, -h, h, h, 0.014F, r, g, b, 0.82F);
        } else {
            int rings = lod == 0 ? 4 : 2;
            int slices = lod == 0 ? 16 : 8;
            for (int st = 0; st < rings; st++) {
                double phi0 = (Math.PI * 0.5D) * st / rings;
                double phi1 = (Math.PI * 0.5D) * (st + 1) / rings;
                float y0 = (float) Math.sin(phi0) * domeR;
                float y1 = (float) Math.sin(phi1) * domeR;
                float r0 = (float) Math.cos(phi0) * domeR;
                float r1 = (float) Math.cos(phi1) * domeR;
                for (int sl = 0; sl < slices; sl++) {
                    double th0 = (Math.PI * 2.0D) * sl / slices;
                    double th1 = (Math.PI * 2.0D) * (sl + 1) / slices;
                    float x00 = (float) Math.cos(th0) * r0, z00 = (float) Math.sin(th0) * r0;
                    float x10 = (float) Math.cos(th1) * r0, z10 = (float) Math.sin(th1) * r0;
                    float x01 = (float) Math.cos(th0) * r1, z01 = (float) Math.sin(th0) * r1;
                    drawHoloLine(vc, pose, x00, y0, z00, x10, y0, z10, 0.012F, r, g, b, 0.88F);
                    if (shapeMode == 0) {
                        drawHoloLine(vc, pose, x00, y0, z00, x01, y1, z01, 0.012F, r, g, b, 0.88F);
                    }
                }
            }
        }

        // Miniature Base Core energy spire in center (no chunky cube)
        drawHoloLine(vc, pose, 0.0F, 0.02F, 0.0F, 0.0F, 0.28F, 0.0F, 0.014F, 0.15F, 0.95F, 1.0F, 0.92F);
        drawHoloLine(vc, pose, -0.06F, 0.08F, 0.0F, 0.06F, 0.08F, 0.0F, 0.010F, 0.20F, 0.95F, 1.0F, 0.85F);
        drawHoloLine(vc, pose, 0.0F, 0.08F, -0.06F, 0.0F, 0.08F, 0.06F, 0.010F, 0.20F, 0.95F, 1.0F, 0.85F);
        poseStack.popPose();

        // Live moving blips (full detail LOD 0 only)
        if (lod == 0 && core != null) {
            poseStack.pushPose();
            poseStack.translate(0.5D, 1.38D, 0.5D);
            PoseStack.Pose bPose = poseStack.last();
            int scanR = Math.max(16, core.getShieldRadius() + 16);
            AABB box = new AABB(core.getBlockPos()).inflate(scanR);
            int drawn = 0;
            for (Entity e : animatable.getLevel().getEntities(null, box)) {
                if (!(e instanceof Enemy) && !(e instanceof Player)) continue;
                float bx = (float) ((e.getX() - (core.getBlockPos().getX() + 0.5D)) / scanR) * domeR;
                float bz = (float) ((e.getZ() - (core.getBlockPos().getZ() + 0.5D)) / scanR) * domeR;
                if (bx * bx + bz * bz > gridR * gridR) continue;
                if (e instanceof Player) {
                    drawHoloBlip(vc, bPose, bx, 0.04F, bz, 0.035F, 0.1F, 0.95F, 1.0F);
                } else {
                    drawHoloBlip(vc, bPose, bx, 0.04F, bz, 0.03F, 1.0F, 0.22F, 0.28F);
                }
                if (++drawn >= 32) break;
            }
            poseStack.popPose();
        }
    }

    private static void drawHoloLine(VertexConsumer vc, PoseStack.Pose pose,
                                     float x0, float y0, float z0, float x1, float y1, float z1,
                                     float w, float r, float g, float b, float a) {
        vc.addVertex(pose.pose(), x0, y0 - w, z0).setColor(r, g, b, a).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1, y1 - w, z1).setColor(r, g, b, a).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1, y1 + w, z1).setColor(r, g, b, a).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x0, y0 + w, z0).setColor(r, g, b, a).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
    }

    private static void drawHoloBlip(VertexConsumer vc, PoseStack.Pose pose,
                                     float x, float y, float z, float s,
                                     float r, float g, float b) {
        drawHoloLine(vc, pose, x - s, y, z, x + s, y, z, s, r, g, b, 0.92F);
        drawHoloLine(vc, pose, x, y, z - s, x, y, z + s, s, r, g, b, 0.92F);
    }
}
