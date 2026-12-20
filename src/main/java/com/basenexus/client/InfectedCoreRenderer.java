package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.config.BaseNexusConfig;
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
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import java.util.List;

public class InfectedCoreRenderer extends GeoBlockRenderer<InfectedCoreBlockEntity> {
    private static final ResourceLocation SHIELD_INFECTED_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/shield_infected.png");
    private static final RenderType SHIELD_INFECTED_TYPE = InfectedShieldRenderTypes.create(SHIELD_INFECTED_TEX);

    public InfectedCoreRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new InfectedCoreModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(InfectedCoreBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void defaultRender(PoseStack poseStack, InfectedCoreBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int tier = Mth.clamp(animatable.getTier(), 0, InfectedCoreBlockEntity.MAX_TIER);
        float tierScale = 0.88F + tier * 0.08F;

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        poseStack.scale(tierScale, tierScale, tierScale);
        poseStack.translate(-0.5D, 0.0D, -0.5D);
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, 0x00F000F0);
        poseStack.popPose();

        renderTierCoreAura(poseStack, bufferSource, animatable, tier);
    }

    /**
     * Renders tier-scaled (T0..T5) pulsing mycelium/crimson core aura & orbital bio-rings around the Infected Core.
     */
    private static void renderTierCoreAura(PoseStack poseStack, MultiBufferSource bufferSource,
                                           InfectedCoreBlockEntity core, int tier) {
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float speed = core.isLiquidating() ? 8.0F : (2.2F + tier * 0.55F);
        float pulse = 0.5F + 0.5F * (float) Math.sin(time * speed);

        float auraRadius = 0.78F + tier * 0.20F + pulse * (0.06F + tier * 0.02F);
        float r = core.isLiquidating() ? 1.0F : (0.82F + tier * 0.03F);
        float g = core.isLiquidating() ? (0.30F + 0.30F * pulse) : (0.07F + 0.03F * pulse);
        float b = core.isLiquidating() ? 0.20F : (0.16F + tier * 0.06F);
        float alpha = Mth.clamp(0.22F + tier * 0.06F + pulse * 0.12F, 0.20F, 0.72F);

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.85D + tier * 0.06D, 0.5D);
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_INFECTED_TYPE);

        // Inner pulsing crimson/mycelium bio-aura shell
        int slices = 14;
        int stacks = 8;
        PoseStack.Pose auraPose = poseStack.last();
        float uvShift = (time * 0.15F) % 1.0F;
        for (int i = 0; i < stacks; i++) {
            double phi0 = Math.PI * (-0.5D + (double) i / stacks);
            double phi1 = Math.PI * (-0.5D + (double) (i + 1) / stacks);
            float y0 = (float) Math.sin(phi0) * auraRadius;
            float y1 = (float) Math.sin(phi1) * auraRadius;
            float r0 = (float) Math.cos(phi0) * auraRadius;
            float r1 = (float) Math.cos(phi1) * auraRadius;
            float v0 = (float) i / stacks * 2.0F + uvShift;
            float v1 = (float) (i + 1) / stacks * 2.0F + uvShift;

            for (int j = 0; j < slices; j++) {
                double th0 = 2.0D * Math.PI * j / slices;
                double th1 = 2.0D * Math.PI * (j + 1) / slices;
                float u0 = (float) j / slices * 3.0F + uvShift;
                float u1 = (float) (j + 1) / slices * 3.0F + uvShift;
                addQuad(vc, auraPose,
                        (float) Math.cos(th0) * r0, y0, (float) Math.sin(th0) * r0, u0, v0,
                        (float) Math.cos(th1) * r0, y0, (float) Math.sin(th1) * r0, u1, v0,
                        (float) Math.cos(th1) * r1, y1, (float) Math.sin(th1) * r1, u1, v1,
                        (float) Math.cos(th0) * r1, y1, (float) Math.sin(th0) * r1, u0, v1,
                        r, g, b, alpha, auraRadius);
            }
        }

        // Orbital mycelium bio-rings scaling in count (1..5) and radius with Tier
        int ringCount = Math.min(5, tier);
        for (int ring = 0; ring < ringCount; ring++) {
            poseStack.pushPose();
            float dir = (ring % 2 == 0) ? 1.0F : -1.0F;
            poseStack.mulPose(Axis.YP.rotationDegrees(time * dir * (28.0F + ring * 14.0F + tier * 6.0F)));
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0F + ring * 22.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees((ring % 2 == 0 ? 1 : -1) * (12.0F + ring * 10.0F)));

            float ringR = 1.05F + ring * 0.24F + tier * 0.05F;
            float bandH = 0.06F + tier * 0.015F;
            int segs = 20;
            PoseStack.Pose ringPose = poseStack.last();
            float ringAlpha = Mth.clamp(0.42F + tier * 0.07F + pulse * 0.15F, 0.35F, 0.90F);
            for (int s = 0; s < segs; s++) {
                double a0 = 2.0D * Math.PI * s / segs;
                double a1 = 2.0D * Math.PI * (s + 1) / segs;
                float x0 = (float) Math.cos(a0) * ringR;
                float z0 = (float) Math.sin(a0) * ringR;
                float x1 = (float) Math.cos(a1) * ringR;
                float z1 = (float) Math.sin(a1) * ringR;
                float ru0 = (float) s / segs * 4.0F + uvShift;
                float ru1 = (float) (s + 1) / segs * 4.0F + uvShift;
                addQuad(vc, ringPose,
                        x0, -bandH, z0, ru0, 0.0F,
                        x1, -bandH, z1, ru1, 0.0F,
                        x1, bandH, z1, ru1, 0.4F,
                        x0, bandH, z0, ru0, 0.4F,
                        r, g * 1.2F, Math.min(1.0F, b + 0.12F), ringAlpha, ringR);
            }
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    @Override
    protected void rotateBlock(Direction facing, PoseStack poseStack) {
        float rot = switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(rot));
    }

    @Override
    public AABB getRenderBoundingBox(InfectedCoreBlockEntity be) {
        return AABB.INFINITE;
    }

    @Override
    public boolean shouldRenderOffScreen(InfectedCoreBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !BaseNexusConfig.RENDER_SHIELD_DOME.get()) return;

        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(mc.level);
        if (cores.isEmpty()) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

        boolean drewAny = false;
        for (InfectedCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            BlockPos bp = core.getBlockPos();
            int tier = Mth.clamp(core.getTier(), 0, InfectedCoreBlockEntity.MAX_TIER);
            float radius = core.getShieldRadius();
            double camDist = Math.sqrt(bp.distToCenterSqr(cam.x, cam.y, cam.z));
            int slices = camDist > 48.0D ? 24 : 36;
            int stacks = camDist > 48.0D ? 14 : 20;

            float pulseSpeed = core.isLiquidating() ? 10.0F : (2.4F + tier * 0.55F);
            float pulse = 0.62F + tier * 0.04F + 0.14F * (float) Math.sin(time * pulseSpeed);
            float uvU = (time * (0.04F + tier * 0.015F)) % 1.0F;
            float uvV = (time * (0.07F + tier * 0.02F)) % 1.0F;

            float r = core.isLiquidating() ? 1.0F : (0.86F + tier * 0.025F);
            float g = core.isLiquidating() ? (0.30F + 0.35F * (float) Math.abs(Math.sin(time * 10.0F))) : (0.08F + 0.04F * (float) Math.sin(time * 2.0F));
            float b = core.isLiquidating() ? 0.18F : (0.14F + tier * 0.045F);

            renderInfectedSphere(poseStack, bufferSource, bp, cam, radius,
                    r, g, b, pulse, slices, stacks, uvU, uvV, time, tier, core);
            drewAny = true;
        }
        if (drewAny) {
            bufferSource.endBatch(SHIELD_INFECTED_TYPE);
        }
    }

    private static void renderInfectedSphere(PoseStack poseStack, MultiBufferSource bufferSource,
                                             BlockPos center, Vec3 cam, float radius,
                                             float r, float g, float b, float alpha,
                                             int slices, int stacks, float uvU, float uvV,
                                             float time, int tier, InfectedCoreBlockEntity core) {
        poseStack.pushPose();
        poseStack.translate(center.getX() + 0.5D - cam.x, center.getY() + 0.5D - cam.y, center.getZ() + 0.5D - cam.z);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_INFECTED_TYPE);

        boolean hasBreach = core.hasActiveBreach();
        float breachAngle = core.getBreachAngle();
        float uTile = Math.max(8.0F, radius * 0.65F);
        float vTile = Math.max(4.0F, radius * 0.35F);

        for (int i = 0; i < stacks; i++) {
            double phi0 = Math.PI * (-0.5D + (double) i / stacks);
            double phi1 = Math.PI * (-0.5D + (double) (i + 1) / stacks);
            float y0 = (float) Math.sin(phi0) * radius;
            float y1 = (float) Math.sin(phi1) * radius;
            float r0 = (float) Math.cos(phi0) * radius;
            float r1 = (float) Math.cos(phi1) * radius;
            float v0 = (float) i / stacks * vTile + uvV;
            float v1 = (float) (i + 1) / stacks * vTile + uvV;

            for (int j = 0; j < slices; j++) {
                double th0 = 2.0D * Math.PI * j / slices;
                double th1 = 2.0D * Math.PI * (j + 1) / slices;

                if (hasBreach) {
                    float midY = (y0 + y1) * 0.5F;
                    double midAngle = (th0 + th1) * 0.5D;
                    float diffDeg = Math.abs(Mth.wrapDegrees((float) Math.toDegrees(midAngle - breachAngle)));
                    if (diffDeg <= InfectedCoreBlockEntity.BREACH_HALF_ANGLE_DEG
                            && Math.abs(midY - 1.0F) <= 2.2F) {
                        continue; // Small crawl-hole portal breach in the crimson shield
                    }
                }

                float x00 = (float) Math.cos(th0) * r0;
                float z00 = (float) Math.sin(th0) * r0;
                float x10 = (float) Math.cos(th1) * r0;
                float z10 = (float) Math.sin(th1) * r0;
                float x01 = (float) Math.cos(th0) * r1;
                float z01 = (float) Math.sin(th0) * r1;
                float x11 = (float) Math.cos(th1) * r1;
                float z11 = (float) Math.sin(th1) * r1;

                float u0 = (float) j / slices * uTile + uvU;
                float u1 = (float) (j + 1) / slices * uTile + uvU;

                // Living mycelium pulse wave across the Spore organic hexes
                float wave = 0.80F + 0.20F * (float) Math.sin(phi0 * 6.0D - time * (2.5F + tier * 0.5F) + th0 * 2.0D);
                float vr = Mth.clamp(r * wave, 0.0F, 1.0F);
                float vg = Mth.clamp(g * wave, 0.0F, 1.0F);
                float vb = Mth.clamp(b * (wave + 0.08F), 0.0F, 1.0F);
                float va = Mth.clamp(alpha * wave, 0.35F, 0.92F);

                addQuad(vc, pose,
                        x00, y0, z00, u0, v0,
                        x10, y0, z10, u1, v0,
                        x11, y1, z11, u1, v1,
                        x01, y1, z01, u0, v1,
                        vr, vg, vb, va, radius);
            }
        }
        poseStack.popPose();
    }

    private static void addQuad(VertexConsumer vc, PoseStack.Pose pose,
                                float x0, float y0, float z0, float u0, float v0,
                                float x1, float y1, float z1, float u1, float v1,
                                float x2, float y2, float z2, float u2, float v2,
                                float x3, float y3, float z3, float u3, float v3,
                                float r, float g, float b, float alpha, float radius) {
        float invR = 1.0F / Math.max(0.1F, radius);
        vc.addVertex(pose.pose(), x0, y0, z0).setColor(r, g, b, alpha).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x0 * invR, y0 * invR, z0 * invR);
        vc.addVertex(pose.pose(), x1, y1, z1).setColor(r, g, b, alpha).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x1 * invR, y1 * invR, z1 * invR);
        vc.addVertex(pose.pose(), x2, y2, z2).setColor(r, g, b, alpha).setUv(u2, v2)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x2 * invR, y2 * invR, z2 * invR);
        vc.addVertex(pose.pose(), x3, y3, z3).setColor(r, g, b, alpha).setUv(u3, v3)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x3 * invR, y3 * invR, z3 * invR);
    }

    private static final class InfectedShieldRenderTypes extends RenderStateShard {
        private InfectedShieldRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType create(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_infected_shield",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    4096, false, true, state);
        }
    }
}
