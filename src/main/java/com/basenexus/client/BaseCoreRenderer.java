package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.ShieldShapeHelper;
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
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.List;

public class BaseCoreRenderer extends GeoBlockRenderer<BaseCoreBlockEntity> {
    private static final ResourceLocation SHIELD_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_glass.png");

    private static final RenderType SHIELD_DOME_TYPE = ShieldRenderTypes.createShieldType(SHIELD_TEX);
    private static final ResourceLocation SHIELD_STEALTH_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_stealth.png");
    private static final RenderType SHIELD_STEALTH_TYPE = ShieldRenderTypes.createShieldType(SHIELD_STEALTH_TEX);

    private static final ResourceLocation[] DAMAGE_STAGE_TEX = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/core_damage_stage1.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/core_damage_stage2.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/core_damage_stage3.png")
    };

    private float lastCrystalYOffset = 0.0F;

    public BaseCoreRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new BaseCoreModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        addRenderLayer(new CoreDamageOverlayLayer(this));
    }

    private static final class CoreDamageOverlayLayer extends GeoRenderLayer<BaseCoreBlockEntity> {
        CoreDamageOverlayLayer(GeoRenderer<BaseCoreBlockEntity> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, BaseCoreBlockEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            if (animatable.isDestroyed()) return;
            float hpLoss = 1.0F - (animatable.getCoreHp() / Math.max(1.0F, animatable.getMaxCoreHp()));
            float dmg = Math.max(animatable.getStabilizerDamage(), hpLoss);
            int stage = 0;
            if (animatable.isBroken() || dmg >= 0.72F) stage = 3;
            else if (dmg >= 0.42F) stage = 2;
            else if (dmg >= 0.15F) stage = 1;
            if (stage == 0) return;

            ResourceLocation tex = DAMAGE_STAGE_TEX[stage - 1];
            RenderType overlayType = RenderType.entityTranslucent(tex);
            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, overlayType,
                    bufferSource.getBuffer(overlayType), partialTick, packedLight, packedOverlay, 0xFFFFFFFF);
        }
    }

    @Override
    public RenderType getRenderType(BaseCoreBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, BaseCoreBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            int tier = animatable.getTier();
            model.getBone("crystal").ifPresent(b ->
                    this.lastCrystalYOffset = (b.getPivotY() + b.getPosY()) / 16.0F - CoreBeamRenderHelper.getCrystalBaseY(tier));
        }
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    @Override
    public void renderRecursively(PoseStack poseStack, BaseCoreBlockEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        int outColour = colour;
        if (animatable.isEmergencyBlackoutMode()) {
            int a = (colour >>> 24) & 0xFF;
            float dim = "crystal".equals(bone.getName()) ? 0.22F : 0.34F;
            int cr = Math.min(255, Math.round(((colour >>> 16) & 0xFF) * (dim + 0.08F)));
            int cg = Math.round(((colour >>> 8) & 0xFF) * dim);
            int cb = Math.round((colour & 0xFF) * (dim * 0.55F));
            outColour = (a << 24) | (cr << 16) | (cg << 8) | cb;
        } else if (animatable.isUpgrading() && "crystal".equals(bone.getName())) {
            int a = (colour >>> 24) & 0xFF;
            int cr = Math.round(((colour >>> 16) & 0xFF) * 0.62F);
            int cg = Math.round(((colour >>> 8) & 0xFF) * 0.65F);
            int cb = Math.round((colour & 0xFF) * 0.72F);
            outColour = (a << 24) | (cr << 16) | (cg << 8) | cb;
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                isReRender, partialTick, packedLight, packedOverlay, outColour);
    }

    private static float getScaffoldScaleForTier(int tier) {
        return switch (tier) {
            case 0 -> 1.00F;
            case 1 -> 1.85F;
            case 2 -> 2.00F;
            case 3 -> 2.15F;
            case 4 -> 2.50F;
            default -> 3.00F;
        };
    }

    @Override
    public void defaultRender(PoseStack poseStack, BaseCoreBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        this.lastCrystalYOffset = 0.0F;
        poseStack.pushPose();
        int tier = animatable.getTier();
        if (tier >= 1) {
            poseStack.translate(0.0D, -1.0D, 0.0D);
        }
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, safeLight);

        boolean upgrading = animatable.isUpgrading() && !animatable.isDestroyed();
        if (upgrading) {
            int totalTicks = animatable.getUpgradeTotalTicks();
            int remainingTicks = animatable.getUpgradeTicksRemaining();
            float progress01 = totalTicks > 0
                    ? Math.max(0.0F, Math.min(1.0F, 1.0F - (remainingTicks / (float) totalTicks)))
                    : 0.0F;
            float scaffoldScale = getScaffoldScaleForTier(tier);
            UpgradeScaffoldRenderer.renderOver(poseStack, bufferSource, safeLight, OverlayTexture.NO_OVERLAY,
                    partialTick, scaffoldScale, scaffoldScale, progress01);
        }

        if (animatable.isInoperable() || animatable.isBreachedRuin() || RenderLodHelper.getLodTier(animatable.getBlockPos()) >= 1) {
            poseStack.popPose();
            return;
        }

        // Dark Emergency Blackout Mode (0 FE -> dim amber beacons only)
        if (animatable.isEmergencyBlackoutMode()) {
            float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
            float beaconPulse = 0.25F + 0.75F * Math.max(0.0F, (float) Math.sin(time * 2.8F));
            renderBlackoutBeacons(poseStack, bufferSource, tier, beaconPulse);
            poseStack.popPose();
            return;
        }

        boolean sdActive = animatable.getSelfDestruct().isActive();
        if (!BaseNexusConfig.RENDER_CORE_BEAMS.get() && !sdActive) {
            poseStack.popPose();
            return;
        }

        long gameTime = animatable.getLevel() != null ? animatable.getLevel().getGameTime() : 0L;
        float sdBeat = sdActive ? animatable.getSelfDestruct().getBeatPulse(gameTime) : 0.0F;
        int color = sdActive
                ? (sdBeat > 0.45F ? 0xFF7700 : 0xFF2200)
                : (animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0xFFCC22 : animatable.getPaintColor());
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float powerMul = Math.max(0.0F, Math.min(1.0F, animatable.getPowerMultiplier()));
        if (upgrading && !sdActive) {
            float dim = 0.58F + 0.42F * powerMul;
            r *= dim;
            g *= dim;
            b *= dim;
        }
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float alpha = (sdActive ? (0.38F + sdBeat * 0.36F) : (animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0.34F : 0.20F))
                + 0.06F * (float) Math.sin(time * 3.5F);
        if (upgrading && !sdActive) {
            alpha *= (0.55F + 0.45F * powerMul);
        }
        float beamHalf = animatable.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.OVERDRIVE) ? 0.22F : 0.14F;
        float y0 = animatable.getTier() == 0 ? 0.82F : (animatable.getTier() >= 4 ? 1.35F : 1.00F);
        float y1 = animatable.getTier() == 0 ? 1.62F : (animatable.getTier() >= 5 ? 3.85F : (animatable.getTier() == 4 ? 3.15F : 2.50F));

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_DOME_TYPE);

        if (sdActive) {
            // 1. Beat-synced crimson meltdown sky-beam (y = 1..52)
            float beamY0 = 1.0F;
            float beamY1 = 52.0F;
            float pulseW = 0.22F + sdBeat * 0.26F;
            float outerW = pulseW * (2.0F + sdBeat * 0.6F);
            float vScroll = -(time * (2.2F + animatable.getSelfDestruct().getProgress() * 2.5F)) % 1.0F;
            int beamSides = 8;
            for (int layer = 0; layer < 2; layer++) {
                float rad = (layer == 0) ? outerW : pulseW;
                float bAlpha = (layer == 0) ? (0.30F + sdBeat * 0.28F) : (0.72F + sdBeat * 0.25F);
                float br = 1.0F;
                float bg = (layer == 0) ? (0.10F + sdBeat * 0.22F) : (0.36F + sdBeat * 0.38F);
                float bb = (layer == 0) ? 0.04F : (0.08F + sdBeat * 0.16F);
                for (int si = 0; si < beamSides; si++) {
                    double a0 = 2.0D * Math.PI * si / beamSides + time * (layer == 0 ? 1.2F : -2.4F);
                    double a1 = 2.0D * Math.PI * (si + 1) / beamSides + time * (layer == 0 ? 1.2F : -2.4F);
                    float x0 = (float) Math.cos(a0) * rad;
                    float z0 = (float) Math.sin(a0) * rad;
                    float x1 = (float) Math.cos(a1) * rad;
                    float z1 = (float) Math.sin(a1) * rad;
                    float u0 = (float) si / beamSides;
                    float u1 = (float) (si + 1) / beamSides;
                    vc.addVertex(pose.pose(), x0, beamY0, z0).setColor(br, bg, bb, bAlpha).setUv(u0, vScroll).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x0, 0, z0);
                    vc.addVertex(pose.pose(), x1, beamY0, z1).setColor(br, bg, bb, bAlpha).setUv(u1, vScroll).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x1, 0, z1);
                    vc.addVertex(pose.pose(), x1, beamY1, z1).setColor(br, bg * 0.4F, bb, bAlpha * 0.25F).setUv(u1, vScroll + 6.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x1, 0, z1);
                    vc.addVertex(pose.pose(), x0, beamY1, z0).setColor(br, bg * 0.4F, bb, bAlpha * 0.25F).setUv(u0, vScroll + 6.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x0, 0, z0);
                }
            }

            // 2. Beat-synced concentric meltdown shockwave rings around the core
            int ringCount = 3;
            int shockSegs = 24;
            for (int ri = 0; ri < ringCount; ri++) {
                float shockPhase = (time * (1.1F + animatable.getSelfDestruct().getProgress() * 1.4F) + ri / (float) ringCount) % 1.0F;
                float shockR = 0.8F + shockPhase * (4.8F + sdBeat * 1.6F);
                float shockAlpha = (1.0F - shockPhase) * (0.65F + sdBeat * 0.30F);
                float shockY = (y0 + y1) * 0.45F + (ri - 1) * 0.55F + shockPhase * 0.9F;
                float shockThick = 0.11F + sdBeat * 0.06F;
                for (int i = 0; i < shockSegs; i++) {
                    double a0 = 2.0D * Math.PI * i / shockSegs;
                    double a1 = 2.0D * Math.PI * (i + 1) / shockSegs;
                    float ix0 = (float) Math.cos(a0) * Math.max(0.2F, shockR - shockThick);
                    float iz0 = (float) Math.sin(a0) * Math.max(0.2F, shockR - shockThick);
                    float ox0 = (float) Math.cos(a0) * (shockR + shockThick);
                    float oz0 = (float) Math.sin(a0) * (shockR + shockThick);
                    float ix1 = (float) Math.cos(a1) * Math.max(0.2F, shockR - shockThick);
                    float iz1 = (float) Math.sin(a1) * Math.max(0.2F, shockR - shockThick);
                    float ox1 = (float) Math.cos(a1) * (shockR + shockThick);
                    float oz1 = (float) Math.sin(a1) * (shockR + shockThick);
                    vc.addVertex(pose.pose(), ix0, shockY, iz0).setColor(1.0F, 0.15F, 0.04F, shockAlpha).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                    vc.addVertex(pose.pose(), ox0, shockY, oz0).setColor(1.0F, 0.45F, 0.05F, shockAlpha).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                    vc.addVertex(pose.pose(), ox1, shockY, oz1).setColor(1.0F, 0.45F, 0.05F, shockAlpha).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                    vc.addVertex(pose.pose(), ix1, shockY, iz1).setColor(1.0F, 0.15F, 0.04F, shockAlpha).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
                }
            }
        }

        if (!BaseNexusConfig.RENDER_CORE_BEAMS.get()) {
            poseStack.popPose();
            poseStack.popPose();
            return;
        }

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

        // 3. Stabilizer energy beams (crossed perpendicular quads, additive, zero X-seams)
        float timeTicks = gameTime + partialTick;
        float beamAlpha = sdActive ? (0.85F + sdBeat * 0.15F) : (upgrading ? (0.52F + 0.48F * powerMul) : 1.0F);
        CoreBeamRenderHelper.drawStabilizerBeams(
                poseStack, bufferSource, tier, this.lastCrystalYOffset,
                r, g, b, beamAlpha, timeTicks
        );

        // 4. Electric overload arcs (>85% load / Overdrive / Overloaded)
        if (animatable.isOverloadArcActive()) {
            VertexConsumer arcVc = bufferSource.getBuffer(SHIELD_DOME_TYPE);
            renderOverloadArcs(arcVc, pose, tier, y0, y1, time, animatable.isOverdriveSiege() || animatable.getLoadPercent() > 95);
        }
        poseStack.popPose();
        poseStack.popPose();
    }

    private static void renderBlackoutBeacons(PoseStack poseStack, MultiBufferSource bufferSource, int tier, float pulse) {
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_DOME_TYPE);
        PoseStack.Pose pose = poseStack.last();
        float span = tier >= 5 ? 1.85F : (tier >= 1 ? 1.05F : 0.42F);
        float yBase = tier >= 1 ? 1.15F : 0.92F;
        float rad = 0.08F + 0.05F * pulse;
        float alpha = 0.35F + 0.48F * pulse;
        float[][] offsets = {{-span, -span}, {span, -span}, {span, span}, {-span, span}};
        for (float[] o : offsets) {
            float ox = o[0];
            float oz = o[1];
            vc.addVertex(pose.pose(), ox - rad, yBase, oz).setColor(1.0F, 0.52F, 0.08F, alpha).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), ox + rad, yBase, oz).setColor(1.0F, 0.52F, 0.08F, alpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), ox + rad, yBase + rad * 2.0F, oz).setColor(1.0F, 0.62F, 0.14F, alpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), ox - rad, yBase + rad * 2.0F, oz).setColor(1.0F, 0.62F, 0.14F, alpha).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), ox, yBase, oz - rad).setColor(1.0F, 0.52F, 0.08F, alpha).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
            vc.addVertex(pose.pose(), ox, yBase, oz + rad).setColor(1.0F, 0.52F, 0.08F, alpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
            vc.addVertex(pose.pose(), ox, yBase + rad * 2.0F, oz + rad).setColor(1.0F, 0.62F, 0.14F, alpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
            vc.addVertex(pose.pose(), ox, yBase + rad * 2.0F, oz - rad).setColor(1.0F, 0.62F, 0.14F, alpha).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 1, 0, 0);
        }
        poseStack.popPose();
    }

    private static void renderOverloadArcs(VertexConsumer vc, PoseStack.Pose pose, int tier,
                                           float y0, float y1, float time, boolean severe) {
        int arcCount = severe ? 4 : 2;
        int segs = 6;
        float span = tier >= 5 ? 1.80F : (tier >= 1 ? 1.05F : 0.45F);
        float halfW = severe ? 0.042F : 0.030F;
        float r = severe ? 1.0F : 0.65F;
        float g = severe ? 0.72F : 0.92F;
        float b = severe ? 0.25F : 1.0F;
        int seed = (int) (time * 18.0F);
        for (int a = 0; a < arcCount; a++) {
            float angle = (float) ((Math.PI * 2.0D * a) / arcCount) + time * 1.1F;
            float sx = (float) Math.cos(angle) * span;
            float sz = (float) Math.sin(angle) * span;
            float sy = y0 + 0.15F;
            float ex = 0.0F;
            float ey = (y0 + y1) * 0.62F + (a % 2 == 0 ? 0.15F : -0.15F);
            float ez = 0.0F;
            float px = sx, py = sy, pz = sz;
            for (int s = 1; s <= segs; s++) {
                float t = s / (float) segs;
                float jh = s == segs ? 0.0F : (quadFractureHash(seed * 31 + a * 13 + s * 7) - 0.5F) * 0.42F;
                float jv = s == segs ? 0.0F : (quadFractureHash(seed * 17 + a * 29 + s * 11) - 0.5F) * 0.36F;
                float nx = sx + (ex - sx) * t + jh;
                float ny = sy + (ey - sy) * t + jv;
                float nz = sz + (ez - sz) * t - jh * 0.8F;
                float alpha = 0.65F + 0.30F * (float) Math.sin(time * 32.0F + s + a);
                drawContourRib(vc, pose, px, py, pz, nx, ny, nz, halfW, r, g, b, alpha, t);
                px = nx; py = ny; pz = nz;
            }
        }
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
        List<OutpostNodeBlockEntity> outposts = InfectedCoreRegistry.getOutpostNodes(mc.level);
        if (cores.isEmpty() && outposts.isEmpty()) return;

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
            if (core.isInoperable() || core.isBreachedRuin()) continue;
            BlockPos bp = core.getBlockPos();

            if (core.isShieldActive() && core.getShieldHp() > 0.0F) {
                boolean stealth = core.isStealthActive();
                boolean isAlly = local != null && core.isOwnerOrAlly(local.getUUID());
                boolean prologueBreach = core.isFacilityLocked();
                boolean skyGateOpen = core.isSkyGateOpen();
                float radius = core.getShieldRadius();
                double camDist = Math.sqrt(bp.distToCenterSqr(cam.x, cam.y, cam.z));
                boolean enemyNearWall = stealth && !isAlly && Math.abs(camDist - radius) <= 8.0D;

                com.basenexus.block.SelfDestructSequence sd = core.getSelfDestruct();
                float shieldFrac = core.getShieldHp() / Math.max(1.0F, core.getMaxShieldHp());
                float integrity = sd.isActive() ? sd.getShieldIntegrity()
                        : (shieldFrac < 0.45F ? 0.85F + 0.15F * (shieldFrac / 0.45F) : 1.0F);
                float overcharge = sd.isActive() ? sd.getShieldOvercharge() : 1.0F;
                float beatPulse = sd.isActive() ? sd.getBeatPulse(mc.level.getGameTime()) : 0.0F;

                if (sd.isActive() && integrity < 0.98F && integrity > 0.02F && mc.level.random.nextFloat() < 0.35F) {
                    double th = mc.level.random.nextDouble() * Math.PI * 2.0D;
                    double ph = (mc.level.random.nextDouble() * 0.7D + 0.1D) * Math.PI * 0.5D;
                    double nx = Math.cos(ph) * Math.cos(th);
                    double ny = Math.sin(ph);
                    double nz = Math.cos(ph) * Math.sin(th);
                    ClientShieldShards.spawnShard(
                            bp.getX() + 0.5D + nx * radius,
                            bp.getY() + 0.5D + ny * radius,
                            bp.getZ() + 0.5D + nz * radius,
                            nx * 0.18D, 0.06D, nz * 0.18D,
                            1.0F, 0.55F, 0.15F, 0.55F, 75
                    );
                }

                if (integrity > 0.01F && (!stealth || isAlly || enemyNearWall || sd.isActive())) {
                    int color = core.getPaintColor();
                    float r = ((color >> 16) & 0xFF) / 255.0F;
                    float g = ((color >> 8) & 0xFF) / 255.0F;
                    float b = (color & 0xFF) / 255.0F;
                    float alpha = pulse;
                    float renderRadius = radius;
                    RenderType domeType = SHIELD_DOME_TYPE;
                    if (sd.isActive()) {
                        if (overcharge > 1.01F) {
                            // T-132s..T-60s: 2x Shield Power Overcharge (bright electric cyan->gold surge, ZERO breaking!)
                            float surge = Math.min(1.0F, overcharge - 1.0F);
                            r = Math.min(1.0F, r + (1.0F - r) * surge * 0.85F);
                            g = Math.min(1.0F, g * 0.90F + 0.10F + beatPulse * 0.15F);
                            b = Math.max(0.20F, b * (1.0F - surge * 0.55F));
                            alpha = Math.min(0.95F, 0.72F + surge * 0.18F + beatPulse * 0.12F);
                            renderRadius = radius * (1.0F + 0.022F * surge + 0.012F * beatPulse);
                        } else {
                            // Final 60s: Animated structural fracturing (amber -> crimson + flying glowing shards!)
                            float dmg = 1.0F - integrity;
                            r = Math.min(1.0F, 0.78F + dmg * 0.22F);
                            g = Math.max(0.14F, 0.68F * (1.0F - dmg * 0.75F) + beatPulse * 0.24F);
                            b = Math.max(0.06F, 0.28F * (1.0F - dmg * 0.85F));
                            alpha = Math.min(0.96F, 0.65F + beatPulse * 0.24F);
                        }
                    } else if (stealth) {
                        // Emerald stealth tint
                        domeType = SHIELD_STEALTH_TYPE;
                        r = 0.16F;
                        g = 0.88F;
                        b = 0.56F;
                        alpha = isAlly ? (0.28F + 0.06F * (float) Math.sin(time * 4.0F)) : 0.07F;
                    } else if (shieldFrac < 0.25F || core.isOverloaded()) {
                        // Crimson breach / critical alert
                        r = 1.0F;
                        g = 0.18F + 0.08F * (float) Math.sin(time * 7.0F);
                        b = 0.23F;
                        alpha = Math.min(0.92F, pulse + 0.12F);
                    } else if (core.isSiegeMode() || core.getOverheatProgress() >= 60.0F) {
                        // Amber heat / siege state
                        float blend = core.isSiegeMode() ? 0.75F : Math.min(1.0F, (core.getOverheatProgress() - 60.0F) / 40.0F);
                        r = r + (1.0F - r) * blend;
                        g = g + (0.69F - g) * blend;
                        b = b + (0.125F - b) * blend;
                    }

                    int shapeMode = core.getShieldShapeMode();
                    if (shapeMode == 1) {
                        renderCubeShield(poseStack, bufferSource, domeType, bp, cam, renderRadius,
                                r, g, b, alpha, uvScrollU, uvScrollV, gates, integrity, beatPulse);
                    } else if (shapeMode == 2) {
                        renderTerrainContourShield(mc, poseStack, bufferSource, domeType, bp, cam, renderRadius,
                                r, g, b, alpha, uvScrollU, uvScrollV, time, gates, integrity, beatPulse);
                    } else {
                        int slices = camDist > 48.0D ? 16 : 24;
                        int stacks = camDist > 48.0D ? 10 : 14;
                        renderSeamlessSphere(poseStack, bufferSource, domeType, bp, cam, renderRadius,
                                r, g, b, alpha, slices, stacks, uvScrollU, uvScrollV, gates,
                                integrity, beatPulse, time, skyGateOpen, prologueBreach);
                    }
                    if (prologueBreach && !mc.isPaused() && camDist <= 145.0D) {
                        spawnPrologueBreachAndExitParticles(mc, bp, renderRadius, time);
                    }
                    if (domeType == SHIELD_STEALTH_TYPE) drewStealth = true;
                    else drewNormal = true;
                }
            } else if (core.isMiniDomeActive() && !core.isBreachedRuin()) {
                float miniR = Math.min(6.0F, core.getShieldRadius() * 0.35F);
                renderSeamlessSphere(poseStack, bufferSource, SHIELD_DOME_TYPE, bp, cam, miniR,
                        1.0F, 0.62F, 0.12F, pulse * 0.85F, 16, 10, uvScrollU, uvScrollV, gates,
                        1.0F, 0.0F, time, core.isSkyGateOpen(), false);
                drewNormal = true;
            }


        }

        for (OutpostNodeBlockEntity node : outposts) {
            if (!node.isMiniShieldActive()) continue;
            BlockPos np = node.getBlockPos();
            if (np.distToCenterSqr(cam.x, cam.y, cam.z) > 160.0D * 160.0D) continue;
            float miniR = node.getMiniShieldRadius();
            boolean blackout = node.isBlackoutMode();
            float nr = blackout ? 1.0F : 0.18F;
            float ng = blackout ? 0.62F : 0.86F;
            float nb = blackout ? 0.12F : 1.0F;
            float na = blackout ? 0.28F : (0.42F + 0.06F * (float) Math.sin(time * 2.2F));
            renderSeamlessSphere(poseStack, bufferSource, SHIELD_DOME_TYPE, np, cam, miniR,
                    nr, ng, nb, na, 16, 10, uvScrollU, uvScrollV, List.of(),
                    1.0F, 0.0F, time, false, false);
            drewNormal = true;
        }

        if (drewNormal) {
            bufferSource.endBatch(SHIELD_DOME_TYPE);
        }
        if (drewStealth) {
            bufferSource.endBatch(SHIELD_STEALTH_TYPE);
        }

        ClientShieldShards.render(poseStack, bufferSource, cam, event.getPartialTick().getGameTimeDeltaPartialTick(true));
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

    private static float quadFractureHash(int idx) {
        int h = idx * 0x27D4EB2D ^ (idx >>> 15);
        h = (h ^ (h >>> 13)) * 0x165667B1;
        return ((h >>> 8) & 0xFFFF) / 65535.0F;
    }

    // -------------------------------------------------------------------------
    // V25 Site-01 Prologue Dome: West Breach Opening & East Exit Visual Cue
    // -------------------------------------------------------------------------

    private static float getWestBreachHalfWidth(float radius) {
        // Matches BaseCoreBlockEntity.isPrologueDomeBreachedAt (|dz| <= 22m on R=68m Site-01 dome)
        return Math.max(10.0F, Math.min(22.0F, radius * 0.324F));
    }

    private static float getWestBreachTopBase(float radius) {
        // Matches dy <= 16m ceiling (jagged teeth ~12.3..16.7m on R=68m)
        return Math.max(12.5F, Math.min(15.5F, 14.5F + (radius - 68.0F) * 0.05F));
    }

    private static float getWestBreachToothZ(float lz, float time) {
        return (float) Math.sin(lz * 0.55F + 1.3F) * 0.55F
                + (float) Math.sin(lz * 1.15F - time * 2.2F) * 0.30F
                + (float) Math.sin(lz * 2.05F + time * 4.3F) * 0.15F;
    }

    private static float getWestBreachToothY(float ly, float time) {
        return (float) Math.sin(ly * 0.62F + 0.7F) * 0.55F
                + (float) Math.sin(ly * 1.35F + time * 2.6F) * 0.30F
                + (float) Math.sin(ly * 2.40F - time * 3.9F) * 0.15F;
    }

    /**
     * Signed distance to the jagged flickering West (-X) breach aperture in local core meters.
     * Negative = strictly inside hole (skip hex face); 0..4.5 = molten amber/crimson rim.
     */
    private static float westBreachSignedDist(float lx, float ly, float lz, float radius, float time) {
        if (lx >= -0.15F * radius) return 999.0F;
        float topY = getWestBreachTopBase(radius) + getWestBreachToothZ(lz, time) * 2.2F;
        float heightFrac = Math.max(0.0F, Math.min(1.0F, (ly + 4.0F) / Math.max(1.0F, topY + 4.0F)));
        float edgeHalfW = getWestBreachHalfWidth(radius) * (1.0F - 0.18F * heightFrac * heightFrac)
                + getWestBreachToothY(ly, time) * 2.1F;
        float dZ = Math.abs(lz) - edgeHalfW;
        float dTop = ly - topY;
        float dBot = -10.0F - ly;
        return Math.max(Math.max(dZ, dTop), dBot);
    }

    private static float getEastExitHalfWidth(float radius) {
        // Matches BaseCoreBlockEntity.isPrologueEastExitAt (|dz| <= 20m on R=68m Site-01 dome)
        return Math.max(8.0F, Math.min(20.0F, radius * 0.295F));
    }

    /**
     * Signed distance to the calm cyan East (+X) passable exit shimmer arc in local core meters.
     * Negative = inside passable exit doorway; 0..2.4 = bright cyan guide arch border.
     */
    private static float eastExitSignedDist(float lx, float ly, float lz, float radius) {
        if (lx <= 0.15F * radius) return 999.0F;
        float halfW = getEastExitHalfWidth(radius);
        float normZ = Math.min(1.0F, Math.abs(lz) / Math.max(1.0F, halfW));
        float archTop = 10.5F * (float) Math.sqrt(Math.max(0.0F, 1.0F - normZ * normZ * 0.45F));
        float dZ = Math.abs(lz) - halfW;
        float dTop = ly - archTop;
        float dBot = -6.0F - ly;
        return Math.max(Math.max(dZ, dTop), dBot);
    }

    private static void spawnPrologueBreachAndExitParticles(Minecraft mc, BlockPos bp, float radius, float time) {
        if (mc.level == null) return;
        double cx = bp.getX() + 0.5D;
        double cy = bp.getY() + 0.5D;
        double cz = bp.getZ() + 0.5D;
        var rand = mc.level.random;

        // Glowing amber/crimson sparks along jagged West Breach rim
        if (rand.nextFloat() < 0.48F) {
            float halfW = getWestBreachHalfWidth(radius);
            float topBase = getWestBreachTopBase(radius);
            float lz;
            float ly;
            if (rand.nextBoolean()) {
                // Upper ragged arch
                lz = (rand.nextFloat() * 2.0F - 1.0F) * (halfW * 0.90F);
                ly = topBase + getWestBreachToothZ(lz, time) * 2.2F;
            } else {
                // Side torn pillar edge
                boolean northSide = rand.nextBoolean();
                ly = -1.0F + rand.nextFloat() * (topBase + 1.0F);
                float heightFrac = Math.max(0.0F, Math.min(1.0F, (ly + 4.0F) / Math.max(1.0F, topBase + 4.0F)));
                float edgeHalfW = halfW * (1.0F - 0.18F * heightFrac * heightFrac) + getWestBreachToothY(ly, time) * 2.1F;
                lz = (northSide ? -1.0F : 1.0F) * edgeHalfW;
            }
            double remSq = radius * radius - ly * ly - lz * lz;
            if (remSq > 4.0D) {
                double sx = cx - Math.sqrt(remSq);
                double sy = cy + ly;
                double sz = cz + lz;
                mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,
                        sx, sy, sz, (rand.nextDouble() - 0.5D) * 0.14D, -0.04D + rand.nextDouble() * 0.12D, (rand.nextDouble() - 0.5D) * 0.14D);
                if (rand.nextFloat() < 0.45F) {
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.FLAME,
                            sx, sy, sz, (rand.nextDouble() - 0.5D) * 0.05D, 0.04D, (rand.nextDouble() - 0.5D) * 0.05D);
                }
                if (rand.nextFloat() < 0.10F) {
                    ClientShieldShards.spawnShard(sx, sy, sz,
                            0.08D + rand.nextDouble() * 0.10D, 0.04D, (rand.nextDouble() - 0.5D) * 0.08D,
                            1.0F, 0.36F, 0.10F, 0.38F, 48);
                }
            }
        }

        // Subtle calm cyan shimmer motes framing East passable exit arc
        if (rand.nextFloat() < 0.22F) {
            float exitW = getEastExitHalfWidth(radius);
            float lz = (rand.nextFloat() * 2.0F - 1.0F) * exitW;
            float normZ = Math.min(1.0F, Math.abs(lz) / Math.max(1.0F, exitW));
            float archTop = 10.5F * (float) Math.sqrt(Math.max(0.0F, 1.0F - normZ * normZ * 0.45F));
            float ly = -1.0F + rand.nextFloat() * (archTop + 1.0F);
            double remSq = radius * radius - ly * ly - lz * lz;
            if (remSq > 4.0D) {
                double sx = cx + Math.sqrt(remSq);
                mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        sx, cy + ly, cz + lz, -0.01D, 0.03D, 0.0D);
            }
        }
    }

    private static void renderSeamlessSphere(PoseStack poseStack, MultiBufferSource bufferSource, RenderType domeType,
                                             BlockPos pos, Vec3 cam, float radius,
                                             float r, float g, float b, float a,
                                             int slices, int stacks,
                                             float uvOffU, float uvOffV,
                                             List<ShieldGateBlockEntity> gates,
                                             float integrity, float beatPulse,
                                             float time, boolean skyGateOpen, boolean prologueBreach) {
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
        float westHalfW = prologueBreach ? getWestBreachHalfWidth(radius) : 0.0F;
        float westTopBase = prologueBreach ? getWestBreachTopBase(radius) : 0.0F;
        float eastHalfW = prologueBreach ? getEastExitHalfWidth(radius) : 0.0F;

        for (int i = 0; i < m.quadCount; i++) {
            float qr = r, qg = g, qb = b, qa = a;
            float shardBreakT = 0.0F;
            boolean nearPrologueFeature = false;
            if (prologueBreach) {
                float minLx = Math.min(Math.min(m.nx00[i], m.nx01[i]), Math.min(m.nx10[i], m.nx11[i])) * radius;
                float maxLx = Math.max(Math.max(m.nx00[i], m.nx01[i]), Math.max(m.nx10[i], m.nx11[i])) * radius;
                float minLy = Math.min(Math.min(m.ny00[i], m.ny01[i]), Math.min(m.ny10[i], m.ny11[i])) * radius;
                float maxLy = Math.max(Math.max(m.ny00[i], m.ny01[i]), Math.max(m.ny10[i], m.ny11[i])) * radius;
                float minLz = Math.min(Math.min(m.nz00[i], m.nz01[i]), Math.min(m.nz10[i], m.nz11[i])) * radius;
                float maxLz = Math.max(Math.max(m.nz00[i], m.nz01[i]), Math.max(m.nz10[i], m.nz11[i])) * radius;
                boolean nearWest = minLx < -0.15F * radius
                        && maxLz >= -(westHalfW + 8.5F) && minLz <= (westHalfW + 8.5F)
                        && minLy <= (westTopBase + 8.5F) && maxLy >= -14.0F;
                boolean nearEast = maxLx > 0.15F * radius
                        && maxLz >= -(eastHalfW + 4.5F) && minLz <= (eastHalfW + 4.5F)
                        && minLy <= 14.5F && maxLy >= -10.0F;
                nearPrologueFeature = nearWest || nearEast;
            }

            if (integrity < 0.999F && !nearPrologueFeature) {
                float fh = quadFractureHash(i);
                float shatterWindow = 0.18F;
                if (integrity < fh - shatterWindow) continue; // Fully shattered & gone!
                if (integrity < fh) {
                    // Animated detaching & flying glowing shard (0.0 -> 1.0)!
                    shardBreakT = (fh - integrity) / shatterWindow;
                    qr = 1.0F;
                    qg = Math.max(0.22F, 0.85F - shardBreakT * 0.55F + beatPulse * 0.15F);
                    qb = Math.max(0.05F, 0.45F - shardBreakT * 0.40F);
                    qa = Math.max(0.05F, (1.0F - shardBreakT * 0.92F) * Math.min(1.0F, a + 0.30F));
                } else if (integrity < fh + 0.08F) {
                    // Molten glowing crack frontier right before detaching!
                    qr = 1.0F;
                    qg = Math.min(1.0F, 0.72F + beatPulse * 0.28F);
                    qb = 0.30F + beatPulse * 0.35F;
                    qa = Math.min(1.0F, a + 0.25F);
                }
            }

            float qu0 = m.u0[i] * tileU + uvOffU;
            float qu1 = m.u1[i] * tileU + uvOffU;
            float qv0 = m.v0[i] * tileV + uvOffV;
            float qv1 = m.v1[i] * tileV + uvOffV;

            if (shardBreakT > 0.001F) {
                // Render animated flying/shrinking/tilting detached hex glass shard!
                float mnx = (m.nx00[i] + m.nx01[i] + m.nx11[i] + m.nx10[i]) * 0.25F;
                float mny = (m.ny00[i] + m.ny01[i] + m.ny11[i] + m.ny10[i]) * 0.25F;
                float mnz = (m.nz00[i] + m.nz01[i] + m.nz11[i] + m.nz10[i]) * 0.25F;
                float pushOut = shardBreakT * shardBreakT * 4.2F;
                float dropY = -shardBreakT * shardBreakT * 1.6F;
                float shrink = 1.0F - shardBreakT * 0.42F;
                emitShardVertex(vc, pose, m.nx00[i], m.ny00[i], m.nz00[i], mnx, mny, mnz, radius, pushOut, dropY, shrink, qu0, qv0, qr, qg, qb, qa * m.f00[i]);
                emitShardVertex(vc, pose, m.nx01[i], m.ny01[i], m.nz01[i], mnx, mny, mnz, radius, pushOut, dropY, shrink, qu0, qv1, qr, qg, qb, qa * m.f01[i]);
                emitShardVertex(vc, pose, m.nx11[i], m.ny11[i], m.nz11[i], mnx, mny, mnz, radius, pushOut, dropY, shrink, qu1, qv1, qr, qg, qb, qa * m.f11[i]);
                emitShardVertex(vc, pose, m.nx10[i], m.ny10[i], m.nz10[i], mnx, mny, mnz, radius, pushOut, dropY, shrink, qu1, qv0, qr, qg, qb, qa * m.f10[i]);
                continue;
            }

            boolean nearOpenGate = false;
            if (skyGateOpen) {
                float avgNy = (m.ny00[i] + m.ny10[i] + m.ny01[i] + m.ny11[i]) * 0.25F;
                if (avgNy > 0.72F) {
                    continue;
                }
            }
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

            if (!nearOpenGate && !nearPrologueFeature) {
                emitSphereVertexFast(vc, pose, m.nx00[i], m.ny00[i], m.nz00[i], radius, qu0, qv0, qr, qg, qb, qa * m.f00[i]);
                emitSphereVertexFast(vc, pose, m.nx01[i], m.ny01[i], m.nz01[i], radius, qu0, qv1, qr, qg, qb, qa * m.f01[i]);
                emitSphereVertexFast(vc, pose, m.nx11[i], m.ny11[i], m.nz11[i], radius, qu1, qv1, qr, qg, qb, qa * m.f11[i]);
                emitSphereVertexFast(vc, pose, m.nx10[i], m.ny10[i], m.nz10[i], radius, qu1, qv0, qr, qg, qb, qa * m.f10[i]);
            } else {
                // Clean zero-allocation subdivision: 6x6 for jagged Site-01 West Breach / East Exit arcs, 4x4 for ShieldGates
                int subDiv = nearPrologueFeature ? 6 : 4;
                float invSub = 1.0F / subDiv;
                for (int sy = 0; sy < subDiv; sy++) {
                    float fy0 = sy * invSub, fy1 = (sy + 1) * invSub;
                    for (int sx = 0; sx < subDiv; sx++) {
                        float fx0 = sx * invSub, fx1 = (sx + 1) * invSub;
                        float fxm = (fx0 + fx1) * 0.5F, fym = (fy0 + fy1) * 0.5F;

                        float mx = bilerpCoord(m.nx00[i], m.nx10[i], m.nx01[i], m.nx11[i], fxm, fym);
                        float my = bilerpCoord(m.ny00[i], m.ny10[i], m.ny01[i], m.ny11[i], fxm, fym);
                        float mz = bilerpCoord(m.nz00[i], m.nz10[i], m.nz01[i], m.nz11[i], fxm, fym);
                        float minv = 1.0F / (float) Math.sqrt(mx * mx + my * my + mz * mz);
                        float mlx = mx * minv * radius;
                        float mly = my * minv * radius;
                        float mlz = mz * minv * radius;

                        float sr = qr, sg = qg, sb = qb, sa = qa;
                        if (nearPrologueFeature) {
                            float wsd = westBreachSignedDist(mlx, mly, mlz, radius, time);
                            if (wsd < 0.0F) {
                                continue; // Physically torn-open West Breach gap!
                            }
                            if (wsd <= 4.6F) {
                                float rimT = 1.0F - (wsd / 4.6F);
                                float flicker = 0.68F + 0.32F * (float) Math.sin(time * 16.0F + mlz * 1.4F + mly * 0.9F);
                                sr = 1.0F;
                                sg = 0.16F + 0.48F * (1.0F - rimT * 0.65F) * flicker;
                                sb = 0.05F + 0.10F * flicker;
                                sa = Math.min(0.96F, Math.max(qa, 0.45F) + rimT * 0.36F * flicker);
                            } else {
                                float esd = eastExitSignedDist(mlx, mly, mlz, radius);
                                if (esd < 0.0F) {
                                    // Calm cool cyan passable East exit shimmer curtain
                                    float wave = 0.5F + 0.5F * (float) Math.sin(time * 2.4F - mly * 0.55F);
                                    sr = 0.14F;
                                    sg = 0.88F;
                                    sb = 1.0F;
                                    sa = 0.24F + 0.14F * wave;
                                } else if (esd <= 2.4F) {
                                    // Bright cyan beacon arch framing the passable East exit
                                    float rimT = 1.0F - (esd / 2.4F);
                                    float pulseE = 0.78F + 0.22F * (float) Math.sin(time * 2.0F);
                                    sr = 0.22F;
                                    sg = 0.96F;
                                    sb = 1.0F;
                                    sa = Math.min(0.92F, 0.50F + 0.38F * rimT * pulseE);
                                }
                            }
                        }

                        if (nearOpenGate) {
                            double mwx = cx + mlx;
                            double mwy = cy + mly;
                            double mwz = cz + mlz;
                            boolean cut = false;
                            for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                                ShieldGateBlockEntity gate = gates.get(gi);
                                if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(mwx, mwy, mwz)) {
                                    cut = true;
                                    break;
                                }
                            }
                            if (cut) continue;
                        }

                        float su0 = qu0 + (qu1 - qu0) * fx0, su1 = qu0 + (qu1 - qu0) * fx1;
                        float sv0 = qv0 + (qv1 - qv0) * fy0, sv1 = qv0 + (qv1 - qv0) * fy1;
                        emitBilerpVertex(vc, pose, m, i, fx0, fy0, radius, su0, sv0, sr, sg, sb, sa);
                        emitBilerpVertex(vc, pose, m, i, fx0, fy1, radius, su0, sv1, sr, sg, sb, sa);
                        emitBilerpVertex(vc, pose, m, i, fx1, fy1, radius, su1, sv1, sr, sg, sb, sa);
                        emitBilerpVertex(vc, pose, m, i, fx1, fy0, radius, su1, sv0, sr, sg, sb, sa);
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

    private static void renderCubeShield(PoseStack poseStack, MultiBufferSource bufferSource, RenderType domeType,
                                         BlockPos pos, Vec3 cam, float radius,
                                         float r, float g, float b, float a,
                                         float uvOffU, float uvOffV,
                                         List<ShieldGateBlockEntity> gates,
                                         float integrity, float beatPulse) {
        poseStack.pushPose();
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        poseStack.translate(cx - cam.x, cy - cam.y, cz - cam.z);

        VertexConsumer vc = bufferSource.getBuffer(domeType);
        PoseStack.Pose pose = poseStack.last();
        int segs = 8;
        float tile = Math.max(4.0F, radius * 0.35F);

        // 6 cube faces: (normal, uAxis, vAxis)
        float[][][] faces = {
                {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}},
                {{0, 0, -1}, {-1, 0, 0}, {0, 1, 0}},
                {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}},
                {{-1, 0, 0}, {0, 0, 1}, {0, 1, 0}},
                {{0, 1, 0}, {1, 0, 0}, {0, 0, -1}},
                {{0, -1, 0}, {1, 0, 0}, {0, 0, 1}}
        };

        int cellIdx = 0;
        for (float[][] f : faces) {
            float nx = f[0][0], ny = f[0][1], nz = f[0][2];
            float ux = f[1][0], uy = f[1][1], uz = f[1][2];
            float vx = f[2][0], vy = f[2][1], vz = f[2][2];

            for (int iy = 0; iy < segs; iy++) {
                float v0f = -1.0F + 2.0F * iy / segs;
                float v1f = -1.0F + 2.0F * (iy + 1) / segs;
                float qv0 = ((float) iy / segs) * tile + uvOffV;
                float qv1 = ((float) (iy + 1) / segs) * tile + uvOffV;
                for (int ix = 0; ix < segs; ix++) {
                    int ci = cellIdx++;
                    float qr = r, qg = g, qb = b, qa = a;
                    if (integrity < 0.99F) {
                        float fh = quadFractureHash(ci);
                        if (fh > integrity) continue;
                        if (fh > integrity - 0.14F) {
                            qr = 1.0F;
                            qg = Math.min(1.0F, 0.65F + beatPulse * 0.35F);
                            qb = 0.25F + beatPulse * 0.35F;
                            qa = Math.min(1.0F, a + 0.28F);
                        }
                    }

                    float u0f = -1.0F + 2.0F * ix / segs;
                    float u1f = -1.0F + 2.0F * (ix + 1) / segs;
                    float um = (u0f + u1f) * 0.5F;
                    float vm = (v0f + v1f) * 0.5F;

                    double mwx = cx + (nx + ux * um + vx * vm) * radius;
                    double mwy = cy + (ny + uy * um + vy * vm) * radius;
                    double mwz = cz + (nz + uz * um + vz * vm) * radius;

                    boolean nearGate = false;
                    for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                        ShieldGateBlockEntity gate = gates.get(gi);
                        if (!pos.equals(gate.getCorePos())) continue;
                        BlockPos gp = gate.getBlockPos();
                        double gdx = mwx - (gp.getX() + 0.5D);
                        double gdy = mwy - (gp.getY() + gate.getGateHeight() * 0.5D);
                        double gdz = mwz - (gp.getZ() + 0.5D);
                        double bound = Math.max(gate.getGateWidth(), gate.getGateHeight()) + 6.0D;
                        if (gdx * gdx + gdy * gdy + gdz * gdz <= bound * bound) {
                            nearGate = true;
                            break;
                        }
                    }

                    float qu0 = ((float) ix / segs) * tile + uvOffU;
                    float qu1 = ((float) (ix + 1) / segs) * tile + uvOffU;

                    if (!nearGate) {
                        emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, u0f, v0f, radius, qu0, qv0, qr, qg, qb, qa);
                        emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, u0f, v1f, radius, qu0, qv1, qr, qg, qb, qa);
                        emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, u1f, v1f, radius, qu1, qv1, qr, qg, qb, qa);
                        emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, u1f, v0f, radius, qu1, qv0, qr, qg, qb, qa);
                    } else {
                        for (int sy = 0; sy < 4; sy++) {
                            float sy0 = sy * 0.25F, sy1 = (sy + 1) * 0.25F;
                            float sv0 = v0f + (v1f - v0f) * sy0, sv1 = v0f + (v1f - v0f) * sy1;
                            float sqm0 = qv0 + (qv1 - qv0) * sy0, sqm1 = qv0 + (qv1 - qv0) * sy1;
                            float svm = (sv0 + sv1) * 0.5F;
                            for (int sx = 0; sx < 4; sx++) {
                                float sx0 = sx * 0.25F, sx1 = (sx + 1) * 0.25F;
                                float su0 = u0f + (u1f - u0f) * sx0, su1 = u0f + (u1f - u0f) * sx1;
                                float sq0 = qu0 + (qu1 - qu0) * sx0, sq1 = qu0 + (qu1 - qu0) * sx1;
                                float sum = (su0 + su1) * 0.5F;
                                double swx = cx + (nx + ux * sum + vx * svm) * radius;
                                double swy = cy + (ny + uy * sum + vy * svm) * radius;
                                double swz = cz + (nz + uz * sum + vz * svm) * radius;
                                boolean cut = false;
                                for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                                    ShieldGateBlockEntity gate = gates.get(gi);
                                    if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(swx, swy, swz)) {
                                        cut = true;
                                        break;
                                    }
                                }
                                if (cut) continue;
                                emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, su0, sv0, radius, sq0, sqm0, qr, qg, qb, qa);
                                emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, su0, sv1, radius, sq0, sqm1, qr, qg, qb, qa);
                                emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, su1, sv1, radius, sq1, sqm1, qr, qg, qb, qa);
                                emitCubeVert(vc, pose, nx, ny, nz, ux, uy, uz, vx, vy, vz, su1, sv0, radius, sq1, sqm0, qr, qg, qb, qa);
                            }
                        }
                    }
                }
            }
        }
        poseStack.popPose();
    }

    private static void emitCubeVert(VertexConsumer vc, PoseStack.Pose pose,
                                     float nx, float ny, float nz,
                                     float ux, float uy, float uz,
                                     float vx, float vy, float vz,
                                     float u, float v, float radius,
                                     float texU, float texV, float r, float g, float b, float a) {
        vc.addVertex(pose.pose(), (nx + ux * u + vx * v) * radius, (ny + uy * u + vy * v) * radius, (nz + uz * u + vz * v) * radius)
                .setColor(r, g, b, a)
                .setUv(texU, texV)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(pose, nx, ny, nz);
    }

    private static void renderTerrainContourShield(Minecraft mc, PoseStack poseStack, MultiBufferSource bufferSource,
                                                   RenderType domeType, BlockPos pos, Vec3 cam, float radius,
                                                   float r, float g, float b, float a,
                                                   float uvOffU, float uvOffV, float time,
                                                   List<ShieldGateBlockEntity> gates,
                                                   float integrity, float beatPulse) {
        poseStack.pushPose();
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        poseStack.translate(cx - cam.x, cy - cam.y, cz - cam.z);

        VertexConsumer vc = bufferSource.getBuffer(domeType);
        PoseStack.Pose pose = poseStack.last();

        float halfH = (float) ShieldShapeHelper.getContourHalfHeight(radius);
        int slices = 24;
        float[] ringHeights = {-halfH * 0.65F, 0.0F, halfH * 0.65F, halfH};

        // Horizontal contour boundary rings + terrain-hugging energy panels
        for (int i = 0; i < slices; i++) {
            float qr = r, qg = g, qb = b, qa = a;
            if (integrity < 0.99F) {
                float fh = quadFractureHash(i * 7 + 3);
                if (fh > integrity) continue;
                if (fh > integrity - 0.16F) {
                    qr = 1.0F;
                    qg = Math.min(1.0F, 0.65F + beatPulse * 0.35F);
                    qb = 0.25F + beatPulse * 0.35F;
                    qa = Math.min(1.0F, a + 0.25F);
                }
            }

            double th0 = 2.0D * Math.PI * i / slices;
            double th1 = 2.0D * Math.PI * (i + 1) / slices;
            float x0 = (float) Math.cos(th0) * radius;
            float z0 = (float) Math.sin(th0) * radius;
            float x1 = (float) Math.cos(th1) * radius;
            float z1 = (float) Math.sin(th1) * radius;

            double mx = cx + (x0 + x1) * 0.5D;
            double mz = cz + (z0 + z1) * 0.5D;

            // Vertical wireframe contour rib every 2 slices
            if (i % 2 == 0) {
                boolean cutRib = false;
                for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                    ShieldGateBlockEntity gate = gates.get(gi);
                    if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(cx + x0, cy, cz + z0)) {
                        cutRib = true;
                        break;
                    }
                }
                if (!cutRib) {
                    drawContourRib(vc, pose, x0, -halfH, z0, x0, halfH, z0, 0.09F, qr, qg, qb, Math.min(0.95F, qa * 1.1F), uvOffV);
                }
            }

            // Horizontal rings
            for (float ry : ringHeights) {
                boolean cut = false;
                for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                    ShieldGateBlockEntity gate = gates.get(gi);
                    if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(mx, cy + ry, mz)) {
                        cut = true;
                        break;
                    }
                }
                if (!cut) {
                    drawContourRib(vc, pose, x0, ry, z0, x1, ry, z1, 0.08F, qr, qg, qb, Math.min(0.95F, qa * 1.15F), uvOffU);
                }
            }

            // Lightweight terrain-hugging energy panel where solid blocks are nearby (cleanly cut around Shield Gates!)
            if (mc.level != null) {
                BlockPos samplePos = BlockPos.containing(mx, cy, mz);
                if (mc.level.isLoaded(samplePos)) {
                    int surfY = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, samplePos.getX(), samplePos.getZ());
                    float relY = (float) (surfY - cy);
                    if (relY >= -halfH && relY <= halfH) {
                        boolean cutPanel = false;
                        for (int gi = 0, gn = gates.size(); gi < gn; gi++) {
                            ShieldGateBlockEntity gate = gates.get(gi);
                            if (pos.equals(gate.getCorePos()) && gate.isPointInOpening(mx, surfY + 0.5D, mz)) {
                                cutPanel = true;
                                break;
                            }
                        }
                        if (!cutPanel) {
                            float py0 = Math.max(-halfH, relY - 1.5F);
                            float py1 = Math.min(halfH, relY + 2.5F);
                            float nx = (x0 + x1) * 0.5F / radius;
                            float nz = (z0 + z1) * 0.5F / radius;
                            vc.addVertex(pose.pose(), x0, py0, z0).setColor(qr, qg, qb, qa * 0.55F).setUv(uvOffU, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, nx, 0.0F, nz);
                            vc.addVertex(pose.pose(), x0, py1, z0).setColor(qr, qg, qb, qa * 0.55F).setUv(uvOffU, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, nx, 0.0F, nz);
                            vc.addVertex(pose.pose(), x1, py1, z1).setColor(qr, qg, qb, qa * 0.55F).setUv(uvOffU + 1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, nx, 0.0F, nz);
                            vc.addVertex(pose.pose(), x1, py0, z1).setColor(qr, qg, qb, qa * 0.55F).setUv(uvOffU + 1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, nx, 0.0F, nz);
                        }
                    }
                }
            }
        }
        poseStack.popPose();
    }

    private static void emitShardVertex(VertexConsumer vc, PoseStack.Pose pose,
                                        float nx, float ny, float nz,
                                        float mnx, float mny, float mnz,
                                        float radius, float pushOut, float dropY, float shrink,
                                        float u, float v, float r, float g, float b, float a) {
        float px = (mnx + (nx - mnx) * shrink) * radius + mnx * pushOut;
        float py = (mny + (ny - mny) * shrink) * radius + mny * pushOut + dropY;
        float pz = (mnz + (nz - mnz) * shrink) * radius + mnz * pushOut;
        vc.addVertex(pose.pose(), px, py, pz)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(pose, mnx, mny, mnz);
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
