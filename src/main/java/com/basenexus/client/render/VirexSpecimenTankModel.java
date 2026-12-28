package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.VirexSpecimenTankBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.model.GeoModel;

public class VirexSpecimenTankModel extends GeoModel<VirexSpecimenTankBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/virex_specimen_tank.geo.json");
    private static final ResourceLocation TEX_INTACT =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/virex_specimen_tank.png");
    private static final ResourceLocation TEX_BREACHED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/virex_specimen_tank_breached.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/virex_specimen_tank.animation.json");

    private static ResourceManager lastRm;
    private static boolean hasBreachedTex;

    @Override
    public ResourceLocation getModelResource(VirexSpecimenTankBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(VirexSpecimenTankBlockEntity animatable) {
        refreshTexCache();
        if (animatable != null && animatable.isBreached() && hasBreachedTex) {
            return TEX_BREACHED;
        }
        return TEX_INTACT;
    }

    @Override
    public ResourceLocation getAnimationResource(VirexSpecimenTankBlockEntity animatable) {
        return ANIM;
    }

    private static void refreshTexCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasBreachedTex = rm.getResource(TEX_BREACHED).isPresent();
        }
    }
}
