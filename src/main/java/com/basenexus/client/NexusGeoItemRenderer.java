package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import javax.annotation.Nullable;

public class NexusGeoItemRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
    private final float guiScale;
    private final float yCenter;

    public NexusGeoItemRenderer(String modelPath, String texPath, String animPath) {
        super(new SimpleItemGeoModel<>(
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, modelPath),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, texPath),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, animPath)
        ));
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        float[] dims = resolveModelScale(modelPath);
        this.guiScale = dims[0];
        this.yCenter = dims[1];
    }

    private static float[] resolveModelScale(String modelPath) {
        if (modelPath.contains("hv_transmission_tower")) return new float[]{0.095F, 7.0F};
        if (modelPath.contains("power_relay_pole")) return new float[]{0.16F, 4.0F};
        if (modelPath.contains("power_pole_wooden")) return new float[]{0.24F, 2.5F};
        if (modelPath.contains("spore_vivarium")) return new float[]{0.27F, 2.2F};
        if (modelPath.contains("shield_gate")) return new float[]{0.27F, 2.0F};
        if (modelPath.contains("sensor_radar")) return new float[]{0.28F, 2.2F};
        if (modelPath.contains("decon_chamber_controller")) return new float[]{0.30F, 2.0F};
        if (modelPath.contains("power_pylon")) return new float[]{0.30F, 2.0F};
        if (modelPath.contains("drone_hangar")) return new float[]{0.33F, 1.4F};
        if (modelPath.contains("quantum_core_tap")) return new float[]{0.38F, 1.5F};
        if (modelPath.contains("relic_solar_array")) return new float[]{0.38F, 1.3F};
        if (modelPath.contains("base_core")) return new float[]{0.38F, 1.25F};
        if (modelPath.contains("core_cooling_unit")) return new float[]{0.38F, 1.1F};
        if (modelPath.contains("holo_tactical_table")) return new float[]{0.40F, 0.9F};
        if (modelPath.contains("decoy_beacon")) return new float[]{0.52F, 1.15F};
        if (modelPath.contains("infected_core")) return new float[]{0.54F, 1.1F};
        if (modelPath.contains("outpost_node")) return new float[]{0.54F, 1.1F};
        if (modelPath.contains("relic_rtg_core")) return new float[]{0.54F, 1.1F};
        if (modelPath.contains("ark_beacon")) return new float[]{0.56F, 1.05F};
        if (modelPath.contains("sky_gate_controller")) return new float[]{0.62F, 0.95F};
        if (modelPath.contains("diesel_ats_controller")
                || modelPath.contains("drone_black_box")
                || modelPath.contains("prototype_assembly_bench")
                || modelPath.contains("orbital_supply_pod")) {
            return new float[]{0.68F, 0.85F};
        }
        return new float[]{1.0F, 0.5F};
    }

    @Override
    public RenderType getRenderType(T animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int light = (transformType == ItemDisplayContext.GUI || transformType == ItemDisplayContext.FIXED || packedLight == 0)
                ? 0x00F000F0
                : packedLight;
        if (guiScale < 0.99F) {
            float scale;
            float yOff;
            switch (transformType) {
                case GUI, FIXED -> {
                    scale = guiScale;
                    yOff = yCenter;
                }
                case FIRST_PERSON_LEFT_HAND, FIRST_PERSON_RIGHT_HAND -> {
                    scale = guiScale * 0.55F;
                    yOff = yCenter * 0.5F;
                }
                case THIRD_PERSON_LEFT_HAND, THIRD_PERSON_RIGHT_HAND -> {
                    scale = guiScale * 0.50F;
                    yOff = yCenter * 0.5F;
                }
                case GROUND -> {
                    scale = guiScale * 0.45F;
                    yOff = 0.0F;
                }
                default -> {
                    scale = guiScale * 0.60F;
                    yOff = yCenter * 0.5F;
                }
            }
            poseStack.pushPose();
            poseStack.translate(0.5F, 0.5F, 0.5F);
            poseStack.scale(scale, scale, scale);
            poseStack.translate(-0.5F, -yOff, -0.5F);
            super.renderByItem(stack, transformType, poseStack, bufferSource, light, packedOverlay);
            poseStack.popPose();
        } else {
            super.renderByItem(stack, transformType, poseStack, bufferSource, light, packedOverlay);
        }
    }

    private static final class SimpleItemGeoModel<T extends Item & GeoAnimatable> extends GeoModel<T> {
        private final ResourceLocation model;
        private final ResourceLocation tex;
        private final ResourceLocation anim;

        SimpleItemGeoModel(ResourceLocation model, ResourceLocation tex, ResourceLocation anim) {
            this.model = model;
            this.tex = tex;
            this.anim = anim;
        }

        @Override
        public ResourceLocation getModelResource(T animatable) {
            return model;
        }

        @Override
        public ResourceLocation getTextureResource(T animatable) {
            return tex;
        }

        @Override
        public ResourceLocation getAnimationResource(T animatable) {
            return anim;
        }
    }
}
