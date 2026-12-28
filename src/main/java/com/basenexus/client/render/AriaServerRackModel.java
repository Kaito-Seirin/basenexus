package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.AriaServerRackBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.model.GeoModel;

public class AriaServerRackModel extends GeoModel<AriaServerRackBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/aria_server_rack.geo.json");
    private static final ResourceLocation TEX_INTACT =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/aria_server_rack.png");
    private static final ResourceLocation TEX_DAMAGED =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/aria_server_rack_damaged.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/aria_server_rack.animation.json");

    private static ResourceManager lastRm;
    private static boolean hasDamagedTex;

    @Override
    public ResourceLocation getModelResource(AriaServerRackBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(AriaServerRackBlockEntity animatable) {
        refreshTexCache();
        if (animatable != null && animatable.isDamaged() && hasDamagedTex) {
            return TEX_DAMAGED;
        }
        return TEX_INTACT;
    }

    @Override
    public ResourceLocation getAnimationResource(AriaServerRackBlockEntity animatable) {
        return ANIM;
    }

    private static void refreshTexCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasDamagedTex = rm.getResource(TEX_DAMAGED).isPresent();
        }
    }
}
