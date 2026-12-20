package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;

public class NexusGeoItemRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
    private final List<String> hiddenInBasePass;

    public NexusGeoItemRenderer(String modelPath, String texPath, String animPath) {
        this(modelPath, texPath, animPath, Collections.emptyList(), Collections.emptyList());
    }

    public NexusGeoItemRenderer(String modelPath, String texPath, String animPath,
                                List<String> baseBones, List<MultiPartGeoLayer.PartSpec<T>> partSpecs) {
        super(new SimpleItemGeoModel<>(
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, modelPath),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, texPath),
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, animPath)
        ));
        if (!partSpecs.isEmpty()) {
            this.hiddenInBasePass = partSpecs.stream()
                    .flatMap(p -> p.bones().stream())
                    .toList();
            addRenderLayer(new MultiPartGeoLayer<>(this, baseBones, partSpecs));
        } else {
            this.hiddenInBasePass = Collections.emptyList();
        }
    }

    @Override
    public RenderType getRenderType(T animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, T animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender && !hiddenInBasePass.isEmpty()) {
            for (String boneName : hiddenInBasePass) {
                model.getBone(boneName).ifPresent(b -> b.setHidden(true));
            }
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int light = (transformType == ItemDisplayContext.GUI || transformType == ItemDisplayContext.FIXED || packedLight == 0)
                ? 0x00F000F0
                : packedLight;
        super.renderByItem(stack, transformType, poseStack, bufferSource, light, packedOverlay);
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
