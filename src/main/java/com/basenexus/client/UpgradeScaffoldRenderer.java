package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Renders the animated GeckoLib upgrade scaffold overlay (frame + welding claws)
 * around an upgrading BaseCore or CreateKineticInput block.
 */
public final class UpgradeScaffoldRenderer {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/upgrade_scaffold.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/upgrade_scaffold.png");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/upgrade_scaffold.animation.json");

    private static final RawAnimation ANIM_ASSEMBLE =
            RawAnimation.begin().thenLoop("animation.upgrade_scaffold.assemble");

    private static final UpgradeScaffoldAnimatable ANIMATABLE = new UpgradeScaffoldAnimatable();
    private static ScaffoldGeoRenderer renderer;

    private UpgradeScaffoldRenderer() {}

    /**
     * Renders the upgrade scaffold centered on the current block space [0..1] in X/Z with base at Y=0.
     * Safely skips rendering without crashing if the model asset has not yet been loaded.
     */
    public static void renderOver(PoseStack poseStack, MultiBufferSource bufferSource,
                                  int packedLight, int packedOverlay, float partialTick,
                                  float scaleXZ, float scaleY, float progress01) {
        if (!GeckoLibCache.getBakedModels().containsKey(MODEL)) {
            return;
        }
        if (renderer == null) {
            renderer = new ScaffoldGeoRenderer();
        }

        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        float clampedProgress = Mth.clamp(progress01, 0.0F, 1.0F);
        double animTick = (System.currentTimeMillis() % 1_000_000L) / 50.0D;

        ANIMATABLE.setState(animTick, clampedProgress);
        renderer.setCurrentOverlay(packedOverlay);

        RenderType rt = RenderType.entityCutoutNoCull(TEXTURE);
        poseStack.pushPose();
        // GeoObjectRenderer.preRender internally translates by (+0.5F, +0.51F, +0.5F);
        // applying the exact inverse inside scaled space keeps the scaffold base seated at Y = 0.
        poseStack.translate(0.5D, 0.0D, 0.5D);
        poseStack.scale(scaleXZ, scaleY, scaleXZ);
        poseStack.translate(-0.5D, -0.51D, -0.5D);
        renderer.render(poseStack, ANIMATABLE, bufferSource, rt, bufferSource.getBuffer(rt), safeLight, partialTick);
        poseStack.popPose();
    }

    public static final class UpgradeScaffoldAnimatable implements GeoAnimatable {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
        private double animTick = 0.0D;
        private float progress01 = 0.0F;

        void setState(double animTick, float progress01) {
            this.animTick = animTick;
            this.progress01 = progress01;
        }

        public float getProgress01() {
            return progress01;
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<>(this, "scaffold_controller", 0, state -> {
                if (GeckoLibCache.getBakedAnimations().containsKey(ANIMATION)) {
                    return state.setAndContinue(ANIM_ASSEMBLE);
                }
                return PlayState.STOP;
            }));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public double getTick(Object object) {
            return animTick;
        }
    }

    private static final class UpgradeScaffoldGeoModel extends GeoModel<UpgradeScaffoldAnimatable> {
        @Override
        public ResourceLocation getModelResource(UpgradeScaffoldAnimatable animatable) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(UpgradeScaffoldAnimatable animatable) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(UpgradeScaffoldAnimatable animatable) {
            return ANIMATION;
        }
    }

    private static final class ScaffoldGeoRenderer extends GeoObjectRenderer<UpgradeScaffoldAnimatable> {
        private int currentOverlay = OverlayTexture.NO_OVERLAY;

        ScaffoldGeoRenderer() {
            super(new UpgradeScaffoldGeoModel());
            addRenderLayer(new AutoGlowingGeoLayer<>(this));
        }

        void setCurrentOverlay(int overlay) {
            this.currentOverlay = overlay;
        }

        @Override
        public RenderType getRenderType(UpgradeScaffoldAnimatable animatable, ResourceLocation texture,
                                        MultiBufferSource bufferSource, float partialTick) {
            return RenderType.entityCutoutNoCull(texture);
        }

        @Override
        public int getPackedOverlay(UpgradeScaffoldAnimatable animatable, float u, float partialTick) {
            return currentOverlay;
        }
    }
}
