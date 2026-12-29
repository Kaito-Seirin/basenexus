package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.DropPodEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * Shared GeckoLib model for all 3 V26 Drop-Pod variants ({@code aegis}, {@code rust}, {@code supply}).
 * All variants share the same bone hierarchy and animation clip keys ({@code idle_closed},
 * {@code descent}, {@code impact}, {@code open_hold}).
 */
public class DropPodEntityModel extends GeoModel<DropPodEntity> {
    private static String sanitizeVariant(DropPodEntity entity) {
        if (entity == null) return "aegis";
        String v = entity.getVariant();
        if ("rust".equals(v) || "supply".equals(v)) return v;
        return "aegis";
    }

    @Override
    public ResourceLocation getModelResource(DropPodEntity animatable) {
        String v = sanitizeVariant(animatable);
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/entity/drop_pod_" + v + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(DropPodEntity animatable) {
        String v = sanitizeVariant(animatable);
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/drop_pod_" + v + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(DropPodEntity animatable) {
        String v = sanitizeVariant(animatable);
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/entity/drop_pod_" + v + ".animation.json");
    }
}
