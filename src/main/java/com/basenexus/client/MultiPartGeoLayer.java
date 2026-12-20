package com.basenexus.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

public class MultiPartGeoLayer<T extends GeoAnimatable> extends GeoRenderLayer<T> {
    public record PartSpec<T extends GeoAnimatable>(
            List<String> bones,
            @Nullable String parentBone,
            Function<T, ResourceLocation> textureProvider,
            boolean fullBright,
            @Nullable Predicate<T> shouldRender
    ) {
        public static <T extends GeoAnimatable> PartSpec<T> of(ResourceLocation tex, String... bones) {
            return new PartSpec<>(List.of(bones), null, a -> tex, false, null);
        }

        public static <T extends GeoAnimatable> PartSpec<T> fullBright(ResourceLocation tex, String... bones) {
            return new PartSpec<>(List.of(bones), null, a -> tex, true, null);
        }

        public static <T extends GeoAnimatable> PartSpec<T> withParent(String parentBone, ResourceLocation tex, boolean fullBright, String... bones) {
            return new PartSpec<>(List.of(bones), parentBone, a -> tex, fullBright, null);
        }
    }

    private final List<String> baseBones;
    private final List<PartSpec<T>> parts;

    public MultiPartGeoLayer(GeoRenderer<T> renderer, List<String> baseBones, List<PartSpec<T>> parts) {
        super(renderer);
        this.baseBones = baseBones;
        this.parts = parts;
    }

    @Override
    public void render(PoseStack poseStack, T animatable, BakedGeoModel bakedModel, RenderType renderType,
                       MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick,
                       int packedLight, int packedOverlay) {
        Map<String, Boolean> prevHidden = new HashMap<>();
        List<String> allTracked = new ArrayList<>(baseBones);
        for (PartSpec<T> p : parts) {
            if (p.parentBone() != null) allTracked.add(p.parentBone());
            allTracked.addAll(p.bones());
        }
        for (String name : allTracked) {
            bakedModel.getBone(name).ifPresent(b -> prevHidden.put(name, b.isHidden()));
        }

        for (String name : allTracked) {
            bakedModel.getBone(name).ifPresent(b -> b.setHidden(true));
        }

        for (PartSpec<T> part : parts) {
            if (part.shouldRender() != null && !part.shouldRender().test(animatable)) continue;

            boolean anyBonePresent = false;
            for (String bName : part.bones()) {
                if (bakedModel.getBone(bName).isPresent()) {
                    anyBonePresent = true;
                    break;
                }
            }
            if (!anyBonePresent) continue;

            if (part.parentBone() != null) {
                bakedModel.getBone(part.parentBone()).ifPresent(b -> b.setHidden(false));
            }
            for (String bName : part.bones()) {
                bakedModel.getBone(bName).ifPresent(b -> b.setHidden(false));
            }

            ResourceLocation tex = part.textureProvider().apply(animatable);
            RenderType partType = RenderType.entityCutoutNoCull(tex);
            int light = part.fullBright() ? 0x00F000F0 : packedLight;
            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, partType,
                    bufferSource.getBuffer(partType), partialTick, light, packedOverlay, 0xFFFFFFFF);

            for (String bName : part.bones()) {
                bakedModel.getBone(bName).ifPresent(b -> b.setHidden(true));
            }
            if (part.parentBone() != null) {
                bakedModel.getBone(part.parentBone()).ifPresent(b -> b.setHidden(true));
            }
        }

        for (Map.Entry<String, Boolean> e : prevHidden.entrySet()) {
            bakedModel.getBone(e.getKey()).ifPresent(b -> b.setHidden(e.getValue()));
        }
    }
}
