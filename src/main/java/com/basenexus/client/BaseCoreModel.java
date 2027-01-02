package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.model.GeoModel;

public class BaseCoreModel extends GeoModel<BaseCoreBlockEntity> {
    private static final ResourceLocation[] GEO_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t0.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t1.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t2.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t3.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t4.geo.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t5.geo.json")
    };
    private static final ResourceLocation GEO_BREACHED_T5 =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_t5_breached.geo.json");
    private static final ResourceLocation GEO_BROKEN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_broken.geo.json");
    private static final ResourceLocation GEO_DESTROYED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/base_core_destroyed.geo.json");

    private static final ResourceLocation[] TEX_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t0.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t1.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t2.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t3.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t4.png"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t5.png")
    };
    private static final ResourceLocation TEX_BREACHED_T5 =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_t5_breached.png");
    private static final ResourceLocation TEX_BROKEN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_broken.png");
    private static final ResourceLocation TEX_DESTROYED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/base_core_destroyed.png");

    private static final ResourceLocation[] ANIM_TIERS = new ResourceLocation[]{
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t0.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t1.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t2.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t3.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t4.animation.json"),
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t5.animation.json")
    };
    private static final ResourceLocation ANIM_BREACHED_T5 =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_t5_breached.animation.json");
    private static final ResourceLocation ANIM_BROKEN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_broken.animation.json");
    private static final ResourceLocation ANIM_DESTROYED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/base_core_destroyed.animation.json");

    private static ResourceManager lastRm;
    private static boolean hasBreachedGeo;
    private static boolean hasBreachedTex;
    private static boolean hasBreachedAnim;

    @Override
    public ResourceLocation getModelResource(BaseCoreBlockEntity animatable) {
        if (animatable.isDestroyed()) return GEO_DESTROYED;
        if (animatable.isBreachedRuin()) {
            refreshBreachedCache();
            if (hasBreachedGeo) return GEO_BREACHED_T5;
        }
        if (animatable.isBroken()) return GEO_BROKEN;
        int t = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, animatable.getTier()));
        return GEO_TIERS[t];
    }

    @Override
    public ResourceLocation getTextureResource(BaseCoreBlockEntity animatable) {
        if (animatable.isDestroyed()) return TEX_DESTROYED;
        if (animatable.isBreachedRuin()) {
            refreshBreachedCache();
            if (hasBreachedTex) return TEX_BREACHED_T5;
        }
        if (animatable.isBroken()) return TEX_BROKEN;
        int t = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, animatable.getTier()));
        return TEX_TIERS[t];
    }

    @Override
    public ResourceLocation getAnimationResource(BaseCoreBlockEntity animatable) {
        if (animatable.isDestroyed()) return ANIM_DESTROYED;
        if (animatable.isBreachedRuin()) {
            refreshBreachedCache();
            if (hasBreachedAnim) return ANIM_BREACHED_T5;
            return ANIM_TIERS[BaseCoreBlockEntity.MAX_TIER];
        }
        if (animatable.isBroken()) return ANIM_BROKEN;
        int t = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, animatable.getTier()));
        return ANIM_TIERS[t];
    }

    private static void refreshBreachedCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasBreachedGeo = rm.getResource(GEO_BREACHED_T5).isPresent();
            hasBreachedTex = rm.getResource(TEX_BREACHED_T5).isPresent();
            hasBreachedAnim = rm.getResource(ANIM_BREACHED_T5).isPresent();
        }
    }
}
