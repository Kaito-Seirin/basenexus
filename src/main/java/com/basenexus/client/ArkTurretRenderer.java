package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.ArkTurretEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Procedural 3D sentry renderer for ArkTurretEntity (pedestal + rotating twin-barrel head).
 */
public class ArkTurretRenderer extends EntityRenderer<ArkTurretEntity> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/ark_turret.png");

    public ArkTurretRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.45F;
    }

    @Override
    public ResourceLocation getTextureLocation(ArkTurretEntity entity) {
        return TEX;
    }

    @Override
    public void render(ArkTurretEntity entity, float entityYaw, float partialTick,
                       PoseStack ps, MultiBufferSource buf, int packedLight) {
        super.render(entity, entityYaw, partialTick, ps, buf, packedLight);
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(TEX));

        ps.pushPose();
        PoseStack.Pose pose = ps.last();

        // Pedestal base
        drawBox(vc, pose, -0.32F, 0.0F, -0.32F, 0.32F, 0.14F, 0.32F, 0.25F, 0.30F, 0.36F, packedLight);
        // Center column
        drawBox(vc, pose, -0.14F, 0.14F, -0.14F, 0.14F, 0.62F, 0.14F, 0.30F, 0.35F, 0.42F, packedLight);

        // Rotating turret head
        float headYaw = Mth.lerp(partialTick, entity.yHeadRotO, entity.yHeadRot);
        float headPitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        ps.translate(0.0F, 0.72F, 0.0F);
        ps.mulPose(Axis.YP.rotationDegrees(-headYaw));
        ps.mulPose(Axis.XP.rotationDegrees(headPitch));
        pose = ps.last();

        // Turret housing
        drawBox(vc, pose, -0.24F, -0.14F, -0.24F, 0.24F, 0.18F, 0.24F, 0.20F, 0.26F, 0.34F, packedLight);
        // Twin energy barrels
        boolean flash = entity.getMuzzleFlashTicks() > 0;
        float br = flash ? 0.55F : 0.15F;
        float bg = flash ? 0.95F : 0.75F;
        float bb = 1.0F;
        drawBox(vc, pose, -0.18F, -0.02F, 0.22F, -0.08F, 0.08F, 0.62F, br, bg, bb, packedLight);
        drawBox(vc, pose, 0.08F, -0.02F, 0.22F, 0.18F, 0.08F, 0.62F, br, bg, bb, packedLight);

        if (flash) {
            VertexConsumer glowVc = buf.getBuffer(RenderType.eyes(TEX));
            drawBox(glowVc, pose, -0.20F, -0.04F, 0.62F, -0.06F, 0.10F, 0.76F, 0.45F, 0.98F, 1.0F, LightTexture.FULL_BRIGHT);
            drawBox(glowVc, pose, 0.06F, -0.04F, 0.62F, 0.20F, 0.10F, 0.76F, 0.45F, 0.98F, 1.0F, LightTexture.FULL_BRIGHT);
        }

        ps.popPose();
    }

    private static void drawBox(VertexConsumer vc, PoseStack.Pose pose,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                float r, float g, float b, int light) {
        // Top
        quad(vc, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, r, g, b, light);
        // Bottom
        quad(vc, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, r, g, b, light);
        // Front (+Z)
        quad(vc, pose, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, r, g, b, light);
        // Back (-Z)
        quad(vc, pose, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, r, g, b, light);
        // Left (-X)
        quad(vc, pose, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, r, g, b, light);
        // Right (+X)
        quad(vc, pose, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, r, g, b, light);
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float nx, float ny, float nz,
                             float r, float g, float b, int light) {
        vc.addVertex(pose, x0, y0, z0).setColor(r, g, b, 1.0F).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x1, y1, z1).setColor(r, g, b, 1.0F).setUv(0.0F, 0.25F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(r, g, b, 1.0F).setUv(0.25F, 0.25F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(r, g, b, 1.0F).setUv(0.25F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
