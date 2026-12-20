package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.config.BaseNexusConfig;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.state.BlockState;

public class BaseCoreRenderer extends GeoBlockRenderer<BaseCoreBlockEntity> {
    private static final ResourceLocation SHIELD_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_glass.png");

    private static final RenderType SHIELD_DOME_TYPE = ShieldRenderTypes.createShieldType(SHIELD_TEX);
    private static final ResourceLocation SHIELD_STEALTH_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_stealth.png");
    private static final RenderType SHIELD_STEALTH_TYPE = ShieldRenderTypes.createShieldType(SHIELD_STEALTH_TEX);

    private static ResourceLocation[] tierTex(String part) {
        return new ResourceLocation[]{
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t0_" + part + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t1_" + part + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t2_" + part + ".png"),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t3_" + part + ".png")
        };
    }

    private static final ResourceLocation[] PYLON_TIER_TEX = tierTex("pylon");
    private static final ResourceLocation[] STABILIZER_TIER_TEX = tierTex("stabilizer");
    private static final ResourceLocation[] RING_TIER_TEX = tierTex("ring");
    private static final ResourceLocation[] CRYSTAL_TIER_TEX = tierTex("crystal");

    private static final ResourceLocation PYLON_BROKEN_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken_pylon.png");
    private static final ResourceLocation STABILIZER_BROKEN_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken_stabilizer.png");
    private static final ResourceLocation RING_BROKEN_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken_ring.png");
    private static final ResourceLocation CRYSTAL_BROKEN_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken_crystal.png");

    private static ResourceLocation getPylonTex(BaseCoreBlockEntity core) {
        return core.isBroken() ? PYLON_BROKEN_TEX : PYLON_TIER_TEX[Math.max(0, Math.min(3, core.getTier()))];
    }

    private static ResourceLocation getStabilizerTex(BaseCoreBlockEntity core) {
        return core.isBroken() ? STABILIZER_BROKEN_TEX : STABILIZER_TIER_TEX[Math.max(0, Math.min(3, core.getTier()))];
    }

    private static ResourceLocation getRingTex(BaseCoreBlockEntity core) {
        return core.isBroken() ? RING_BROKEN_TEX : RING_TIER_TEX[Math.max(0, Math.min(3, core.getTier()))];
    }

    private static ResourceLocation getCrystalTex(BaseCoreBlockEntity core) {
        return core.isBroken() ? CRYSTAL_BROKEN_TEX : CRYSTAL_TIER_TEX[Math.max(0, Math.min(3, core.getTier()))];
    }

    public BaseCoreRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new BaseCoreModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                List.of("pedestal", "root"),
                List.of(
                        new MultiPartGeoLayer.PartSpec<>(List.of("pylons"), null, BaseCoreRenderer::getPylonTex, true, a -> true),
                        new MultiPartGeoLayer.PartSpec<>(List.of("stabilizers"), null, BaseCoreRenderer::getStabilizerTex, true, a -> true),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("ring_inner", "ring_outer", "ring_apex"), null,
                                BaseCoreRenderer::getRingTex, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 1
                        ),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("crystal"), null,
                                BaseCoreRenderer::getCrystalTex, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 2
                        ),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("crystal_shards"), null,
                                BaseCoreRenderer::getCrystalTex, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 1
                        )
                )
        ));

    }

    @Override
    public void preRender(PoseStack poseStack, BaseCoreBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("pylons").ifPresent(b -> b.setHidden(true));
            model.getBone("stabilizers").ifPresent(b -> b.setHidden(true));
            model.getBone("crystal_shards").ifPresent(b -> b.setHidden(true));
            model.getBone("ring_inner").ifPresent(b -> b.setHidden(true));
            model.getBone("ring_outer").ifPresent(b -> b.setHidden(true));
            model.getBone("ring_apex").ifPresent(b -> b.setHidden(true));
            model.getBone("crystal").ifPresent(b -> b.setHidden(true));
        }
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    @Override
    public void defaultRender(PoseStack poseStack, BaseCoreBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        poseStack.pushPose();
        if (animatable.getTier() >= 1) {
            poseStack.translate(0.0D, -1.0D, 0.0D);
        }
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, safeLight);
        if (animatable.isBroken() || RenderLodHelper.getLodTier(animatable.getBlockPos()) >= 1) {
            poseStack.popPose();
            return;
        }

        int color = animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0xFFCC22 : animatable.getPaintColor();
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float alpha = (animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0.34F : 0.20F) + 0.06F * (float) Math.sin(time * 3.5F);
        float beamHalf = animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0.22F : 0.14F;
        float y0 = animatable.getTier() == 0 ? 0.60F : 1.00F;
        float y1 = animatable.getTier() == 0 ? 1.95F : 2.50F;

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_DOME_TYPE);

        // 1. Helical plasma vortex ribbons spiraling up around the crystal center
        int helixArms = 2;
        int helixSegs = 6;
        float helixRBase = animatable.getTier() == 0 ? 0.38F : 0.54F;
        float ribbonHalfW = animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0.075F : 0.048F;
        for (int arm = 0; arm < helixArms; arm++) {
            double armPhase = (Math.PI * 2.0D * arm) / helixArms + time * (animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 3.2F : 1.6F);
            for (int s = 0; s < helixSegs; s++) {
                float t0 = (float) s / helixSegs;
                float t1 = (float) (s + 1) / helixSegs;
                float sy0 = y0 + (y1 - y0) * t0;
                float sy1 = y0 + (y1 - y0) * t1;
                float rad0 = helixRBase * (1.0F - 0.55F * t0);
                float rad1 = helixRBase * (1.0F - 0.55F * t1);
                double a0 = armPhase + t0 * Math.PI * 2.5D;
                double a1 = armPhase + t1 * Math.PI * 2.5D;
                float cx0 = (float) Math.cos(a0) * rad0;
                float cz0 = (float) Math.sin(a0) * rad0;
                float cx1 = (float) Math.cos(a1) * rad1;
                float cz1 = (float) Math.sin(a1) * rad1;
                float px0 = (float) -Math.sin(a0) * ribbonHalfW;
                float pz0 = (float) Math.cos(a0) * ribbonHalfW;
                float px1 = (float) -Math.sin(a1) * ribbonHalfW;
                float pz1 = (float) Math.cos(a1) * ribbonHalfW;
                float al0 = alpha * (1.0F - 0.72F * t0);
                float al1 = alpha * (1.0F - 0.72F * t1);
                vc.addVertex(pose.pose(), cx0 - px0, sy0, cz0 - pz0).setColor(r, g, b, al0).setUv(0.0F, t0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                vc.addVertex(pose.pose(), cx0 + px0, sy0, cz0 + pz0).setColor(r, g, b, al0).setUv(1.0F, t0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                vc.addVertex(pose.pose(), cx1 + px1, sy1, cz1 + pz1).setColor(r, g, b, al1).setUv(1.0F, t1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                vc.addVertex(pose.pose(), cx1 - px1, sy1, cz1 - pz1).setColor(r, g, b, al1).setUv(0.0F, t1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
            }
        }

        // 2. Pulsing harmonic energy halo around crystal equator
        float haloY = (y0 + y1) * 0.48F;
        float haloR = (animatable.getTier() == 0 ? 0.46F : 0.72F) + 0.05F * (float) Math.sin(time * 3.0F);
        float haloThick = 0.045F;
        int haloSegs = 12;
        for (int i = 0; i < haloSegs; i++) {
            double h0 = 2.0D * Math.PI * i / haloSegs + time * 0.9F;
            double h1 = 2.0D * Math.PI * (i + 1) / haloSegs + time * 0.9F;
            float ix0 = (float) Math.cos(h0) * (haloR - haloThick), iz0 = (float) Math.sin(h0) * (haloR - haloThick);
            float ox0 = (float) Math.cos(h0) * (haloR + haloThick), oz0 = (float) Math.sin(h0) * (haloR + haloThick);
            float ix1 = (float) Math.cos(h1) * (haloR - haloThick), iz1 = (float) Math.sin(h1) * (haloR - haloThick);
            float ox1 = (float) Math.cos(h1) * (haloR + haloThick), oz1 = (float) Math.sin(h1) * (haloR + haloThick);
            vc.addVertex(pose.pose(), ix0, haloY, iz0).setColor(r, g, b, alpha * 0.85F).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
            vc.addVertex(pose.pose(), ox0, haloY, oz0).setColor(r, g, b, alpha * 0.85F).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
            vc.addVertex(pose.pose(), ox1, haloY, oz1).setColor(r, g, b, alpha * 0.85F).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
            vc.addVertex(pose.pose(), ix1, haloY, iz1).setColor(r, g, b, alpha * 0.85F).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        }

        // 3. Energy arcs/beams between crystal & stabilizer towers / pylons
        float crystalCenterY = (y0 + y1) * 0.50F;
        int tier = animatable.getTier();
        float[][] targets;
        if (tier >= 1) {
            targets = new float[][]{
                    {0.85F, 1.55F, 0.85F}, {-0.85F, 1.55F, 0.85F}, {0.85F, 1.55F, -0.85F}, {-0.85F, 1.55F, -0.85F}
            };
        } else {
            targets = new float[][]{
                    {0.42F, 0.72F, 0.42F}, {-0.42F, 0.72F, 0.42F}, {0.42F, 0.72F, -0.42F}, {-0.42F, 0.72F, -0.42F}
            };
        }
        int arcSegs = 2;
        float arcHalfW = beamHalf * 0.26F;
        for (int ti = 0; ti < targets.length; ti++) {
            float tx = targets[ti][0];
            float ty = targets[ti][1];
            float tz = targets[ti][2];
            for (int s = 0; s < arcSegs; s++) {
                float f0 = (float) s / arcSegs;
                float f1 = (float) (s + 1) / arcSegs;
                float j0 = (s == 0 || s == arcSegs) ? 0.0F : 0.06F * (float) Math.sin(time * 9.0F + ti * 1.7F + s * 2.1F);
                float j1 = (s + 1 == arcSegs) ? 0.0F : 0.06F * (float) Math.sin(time * 9.0F + ti * 1.7F + (s + 1) * 2.1F);
                float ax0 = tx * f0;
                float ay0 = crystalCenterY + (ty - crystalCenterY) * f0 + j0;
                float az0 = tz * f0;
                float ax1 = tx * f1;
                float ay1 = crystalCenterY + (ty - crystalCenterY) * f1 + j1;
                float az1 = tz * f1;
                drawContourRib(vc, pose, ax0, ay0, az0, ax1, ay1, az1,
                        arcHalfW, r, g, b, Math.min(0.95F, alpha * 2.4F), (time * 0.6F + f0) % 1.0F);
            }
        }
        poseStack.popPose();
        poseStack.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(BaseCoreBlockEntity be) {
        return AABB.INFINITE;
    }

    @Override
    public boolean shouldRenderOffScreen(BaseCoreBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    /**
     * World-space dome rendering in AFTER_TRANSLUCENT_BLOCKS so Sodium never culls the shield
     * when the player looks away from the core block, and water behind/inside is never erased.
     */
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !BaseNexusConfig.RENDER_SHIELD_DOME.get()) return;

        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(mc.level);
        if (cores.isEmpty()) return;

        List<ShieldGateBlockEntity> gates = BaseCoreRegistry.getGates(mc.level);
        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        Player local = mc.player;

        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float uvScrollU = (time * 0.06F) % 1.0F;
        float uvScrollV = (time * 0.10F) % 1.0F;
        float pulse = 0.68F + 0.10F * (float) Math.sin(time * 2.4F);

        boolean drewNormal = false;
        boolean drewStealth = false;
        for (BaseCoreBlockEntity core : cores) {
            if (core.isBroken()) continue;
            BlockPos bp = core.getBlockPos();

            if (core.isShieldActive()) {
                boolean stealth = false;
                boolean isAlly = local != null && core.isOwnerOrAlly(local.getUUID());
                float radius = core.getShieldRadius();
                double camDist = Math.sqrt(bp.distToCenterSqr(cam.x, cam.y, cam.z));
                boolean enemyNearWall = stealth && !isAlly && Math.abs(camDist - radius) <= 8.0D;

                if (!stealth || isAlly || enemyNearWall) {
                    int color = core.getPaintColor();
                    float r = ((color >> 16) & 0xFF) / 255.0F;
                    float g = ((color >> 8) & 0xFF) / 255.0F;
                    float b = (color & 0xFF) / 255.0F;
                    float alpha = pulse;
                    RenderType domeType = SHIELD_DOME_TYPE;
                    if (stealth) {
                        domeType = SHIELD_STEALTH_TYPE;
                        r *= 0.42F;
                        g = Math.min(1.0F, g * 0.85F + 0.10F);
                        b = Math.max(b, 0.90F);
                        alpha = isAlly ? (0.26F + 0.05F * (float) Math.sin(time * 4.0F)) : 0.07F;
                    }

                    int slices = camDist > 48.0D ? 16 : 24;
                    int stacks = camDist > 48.0D ? 10 : 14;
                    renderSeamlessSphere(poseStack, bufferSource, domeType, bp, cam, radius,
                            r, g, b, alpha, slices, stacks, uvScrollU, uvScrollV, gates);
                    if (stealth) drewStealth = true;
                    else drewNormal = true;
                }
            }


        }

        if (drewNormal) {
            bufferSource.endBatch(SHIELD_DOME_TYPE);
        }
        if (drewStealth) {
            bufferSource.endBatch(SHIELD_STEALTH_TYPE);
        }

    }

    private static void drawContourRib(VertexConsumer vc, PoseStack.Pose pose,
                                       float x0, float y0, float z0,
                                       float x1, float y1, float z1,
                                       float halfW, float r, float g, float b, float a, float uvOff) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4F) return;
        // Outward normal approx from midpoint
        float mx = (x0 + x1) * 0.5F;
        float my = (y0 + y1) * 0.5F;
        float mz = (z0 + z1) * 0.5F;
        float px = dy * mz - dz * my;
        float py = dz * mx - dx * mz;
        float pz = dx * my - dy * mx;
        float plen = (float) Math.sqrt(px * px + py * py + pz * pz);
        if (plen < 1e-4F) return;
        px = px / plen * halfW;
        py = py / plen * halfW;
        pz = pz / plen * halfW;

        vc.addVertex(pose.pose(), x0 - px, y0 - py, z0 - pz).setColor(r, g, b, a).setUv(uvOff, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x0 + px, y0 + py, z0 + pz).setColor(r, g, b, a).setUv(uvOff, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1 + px, y1 + py, z1 + pz).setColor(r, g, b, a).setUv(uvOff + 1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), x1 - px, y1 - py, z1 - pz).setColor(r, g, b, a).setUv(uvOff + 1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
    }

    private static final class SphereMesh {
        final int slices;
        final int stacks;
        final int quadCount;
        final float[] nx00, ny00, nz00, nx01, ny01, nz01, nx11, ny11, nz11, nx10, ny10, nz10;
        final float[] u0, u1, v0, v1;
        final float[] f00, f01, f11, f10;

        SphereMesh(int slices, int stacks) {
            this.slices = slices;
            this.stacks = stacks;
            this.quadCount = slices * stacks;
            nx00 = new float[quadCount]; ny00 = new float[quadCount]; nz00 = new float[quadCount];
            nx01 = new float[quadCount]; ny01 = new float[quadCount]; nz01 = new float[quadCount];
            nx11 = new float[quadCount]; ny11 = new float[quadCount]; nz11 = new float[quadCount];
            nx10 = new float[quadCount]; ny10 = new float[quadCount]; nz10 = new float[quadCount];
            u0 = new float[quadCount]; u1 = new float[quadCount];
            v0 = new float[quadCount]; v1 = new float[quadCount];
            f00 = new float[quadCount]; f01 = new float[quadCount];
            f11 = new float[quadCount]; f10 = new float[quadCount];

            int idx = 0;
            for (int iy = 0; iy < stacks; iy++) {
                double phi0 = Math.PI * iy / stacks;
                double phi1 = Math.PI * (iy + 1) / stacks;
                float sinPhi0 = (float) Math.sin(phi0), cosPhi0 = (float) Math.cos(phi0);
                float sinPhi1 = (float) Math.sin(phi1), cosPhi1 = (float) Math.cos(phi1);
                float tv0 = (float) iy / stacks;
                float tv1 = (float) (iy + 1) / stacks;
                float sf0 = cosPhi0 >= -0.85F ? 1.0F : Math.max(0.20F, (1.0F + cosPhi0) * 5.0F);
                float sf1 = cosPhi1 >= -0.85F ? 1.0F : Math.max(0.20F, (1.0F + cosPhi1) * 5.0F);
                for (int ix = 0; ix < slices; ix++) {
                    double th0 = 2.0D * Math.PI * ix / slices;
                    double th1 = 2.0D * Math.PI * (ix + 1) / slices;
                    float cosTh0 = (float) Math.cos(th0), sinTh0 = (float) Math.sin(th0);
                    float cosTh1 = (float) Math.cos(th1), sinTh1 = (float) Math.sin(th1);
                    nx00[idx] = sinPhi0 * cosTh0; ny00[idx] = cosPhi0; nz00[idx] = sinPhi0 * sinTh0;
                    nx01[idx] = sinPhi1 * cosTh0; ny01[idx] = cosPhi1; nz01[idx] = sinPhi1 * sinTh0;
                    nx11[idx] = sinPhi1 * cosTh1; ny11[idx] = cosPhi1; nz11[idx] = sinPhi1 * sinTh1;
                    nx10[idx] = sinPhi0 * cosTh1; ny10[idx] = cosPhi0; nz10[idx] = sinPhi0 * sinTh1;
                    u0[idx] = (float) ix / slices;
                    u1[idx] = (float) (ix + 1) / slices;
                    v0[idx] = tv0;
                    v1[idx] = tv1;
                    f00[idx] = sf0; f01[idx] = sf1; f11[idx] = sf1; f10[idx] = sf0;
                    idx++;
                }
            }
        }
    }

    private static final SphereMesh MESH_NEAR = new SphereMesh(24, 14);
    private static final SphereMesh MESH_FAR = new SphereMesh(16, 10);

    private static void renderSeamlessSphere(PoseStack poseStack, MultiBufferSource bufferSource, RenderType domeType,
                                             BlockPos pos, Vec3 cam, float radius,
                                             float r, float g, float b, float a,
                                             int slices, int stacks,
                                             float uvOffU, float uvOffV,
                                             List<ShieldGateBlockEntity> gates) {
        SphereMesh m = slices <= 16 ? MESH_FAR : MESH_NEAR;
        poseStack.pushPose();
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        poseStack.translate(cx - cam.x, cy - cam.y, cz - cam.z);

        VertexConsumer vc = bufferSource.getBuffer(domeType);
        PoseStack.Pose pose = poseStack.last();

        int tileU = Math.max(8, Math.round(radius * 0.72F));
        int tileV = Math.max(4, Math.round(radius * 0.36F));
        boolean hasGates = !gates.isEmpty();

        for (int i = 0; i < m.quadCount; i++) {
            float qu0 = m.u0[i] * tileU + uvOffU;
            float qu1 = m.u1[i] * tileU + uvOffU;
            float qv0 = m.v0[i] * tileV + uvOffV;
            float qv1 = m.v1[i] * tileV + uvOffV;

            boolean nearOpenGate = false;
            if (hasGates) {
                double wx = cx + ((m.nx00[i] + m.nx11[i]) * 0.5D) * radius;
                double wy = cy + ((m.ny00[i] + m.ny11[i]) * 0.5D) * radius;
                double wz = cz + ((m.nz00[i] + m.nz11[i]) * 0.5D) * radius;
                for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                    ShieldGateBlockEntity gate = gates.get(gi);
                    if (!pos.equals(gate.getCorePos())) continue;
                    BlockPos gp = gate.getBlockPos();
                    double dx = wx - (gp.getX() + 0.5D);
                    double dy = wy - (gp.getY() + gate.getGateHeight() * 0.5D);
                    double dz = wz - (gp.getZ() + 0.5D);
                    double bound = Math.max(gate.getGateWidth(), gate.getGateHeight()) + 4.5D;
                    if (dx * dx + dy * dy + dz * dz <= bound * bound) {
                        nearOpenGate = true;
                        break;
                    }
                }
            }

            if (!nearOpenGate) {
                emitSphereVertexFast(vc, pose, m.nx00[i], m.ny00[i], m.nz00[i], radius, qu0, qv0, r, g, b, a * m.f00[i]);
                emitSphereVertexFast(vc, pose, m.nx01[i], m.ny01[i], m.nz01[i], radius, qu0, qv1, r, g, b, a * m.f01[i]);
                emitSphereVertexFast(vc, pose, m.nx11[i], m.ny11[i], m.nz11[i], radius, qu1, qv1, r, g, b, a * m.f11[i]);
                emitSphereVertexFast(vc, pose, m.nx10[i], m.ny10[i], m.nz10[i], radius, qu1, qv0, r, g, b, a * m.f10[i]);
            } else {
                // Lightweight 2x2 subdivision with zero heap allocations
                for (int sy = 0; sy < 2; sy++) {
                    float fy0 = sy * 0.5F, fy1 = (sy + 1) * 0.5F;
                    for (int sx = 0; sx < 2; sx++) {
                        float fx0 = sx * 0.5F, fx1 = (sx + 1) * 0.5F;
                        float fxm = (fx0 + fx1) * 0.5F, fym = (fy0 + fy1) * 0.5F;

                        float mx = bilerpCoord(m.nx00[i], m.nx10[i], m.nx01[i], m.nx11[i], fxm, fym);
                        float my = bilerpCoord(m.ny00[i], m.ny10[i], m.ny01[i], m.ny11[i], fxm, fym);
                        float mz = bilerpCoord(m.nz00[i], m.nz10[i], m.nz01[i], m.nz11[i], fxm, fym);
                        float minv = 1.0F / (float) Math.sqrt(mx * mx + my * my + mz * mz);
                        double mwx = cx + mx * minv * radius;
                        double mwy = cy + my * minv * radius;
                        double mwz = cz + mz * minv * radius;

                        boolean cut = false;
                        for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                            ShieldGateBlockEntity gate = gates.get(gi);
                            if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(mwx, mwy, mwz)) {
                                cut = true;
                                break;
                            }
                        }
                        if (cut) continue;

                        float su0 = qu0 + (qu1 - qu0) * fx0, su1 = qu0 + (qu1 - qu0) * fx1;
                        float sv0 = qv0 + (qv1 - qv0) * fy0, sv1 = qv0 + (qv1 - qv0) * fy1;
                        emitBilerpVertex(vc, pose, m, i, fx0, fy0, radius, su0, sv0, r, g, b, a);
                        emitBilerpVertex(vc, pose, m, i, fx0, fy1, radius, su0, sv1, r, g, b, a);
                        emitBilerpVertex(vc, pose, m, i, fx1, fy1, radius, su1, sv1, r, g, b, a);
                        emitBilerpVertex(vc, pose, m, i, fx1, fy0, radius, su1, sv0, r, g, b, a);
                    }
                }
            }
        }
        poseStack.popPose();
    }

    private static float bilerpCoord(float c00, float c10, float c01, float c11, float fx, float fy) {
        float top = c00 + (c10 - c00) * fx;
        float bot = c01 + (c11 - c01) * fx;
        return top + (bot - top) * fy;
    }

    private static void emitBilerpVertex(VertexConsumer vc, PoseStack.Pose pose, SphereMesh m, int i,
                                         float fx, float fy, float radius,
                                         float u, float v, float r, float g, float b, float a) {
        float nx = bilerpCoord(m.nx00[i], m.nx10[i], m.nx01[i], m.nx11[i], fx, fy);
        float ny = bilerpCoord(m.ny00[i], m.ny10[i], m.ny01[i], m.ny11[i], fx, fy);
        float nz = bilerpCoord(m.nz00[i], m.nz10[i], m.nz01[i], m.nz11[i], fx, fy);
        float inv = 1.0F / (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        nx *= inv; ny *= inv; nz *= inv;
        float fade = ny >= -0.85F ? 1.0F : Math.max(0.20F, (1.0F + ny) * 5.0F);
        emitSphereVertexFast(vc, pose, nx, ny, nz, radius, u, v, r, g, b, a * fade);
    }

    private static void emitSphereVertexFast(VertexConsumer vc, PoseStack.Pose pose,
                                             float nx, float ny, float nz, float radius,
                                             float u, float v, float r, float g, float b, float a) {
        vc.addVertex(pose.pose(), nx * radius, ny * radius, nz * radius)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(pose, nx, ny, nz);
    }

    private static final class ShieldRenderTypes extends RenderStateShard {
        private ShieldRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType createShieldType(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_shield_dome",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    4096, false, true, state);
        }
    }
}
