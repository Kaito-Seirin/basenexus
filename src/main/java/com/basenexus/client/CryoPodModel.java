package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.CryoPodBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

/**
 * GeckoLib model for monumental 3-block tall Cryo-Pod stasis chambers.
 * - Live sealed: cryo_pod.png
 * - Live open/opening: cryo_pod_cyan.png (fallback cryo_pod.png)
 * - Deceased occupant: cryo_pod_dead.png (red 0 BPM monitor) + dead_occupant bone visible!
 */
public class CryoPodModel extends GeoModel<CryoPodBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/cryo_pod.geo.json");
    private static final ResourceLocation TEX_AMBER =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/cryo_pod.png");
    private static final ResourceLocation TEX_CYAN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/cryo_pod_cyan.png");
    private static final ResourceLocation TEX_DEAD =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/cryo_pod_dead.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/cryo_pod.animation.json");

    private static ResourceManager lastRm;
    private static boolean hasCyanTex;
    private static boolean hasDeadTex;

    @Override
    public ResourceLocation getModelResource(CryoPodBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(CryoPodBlockEntity animatable) {
        refreshTexCache();
        if (animatable != null && animatable.isDeceased() && hasDeadTex) {
            return TEX_DEAD;
        }
        if (animatable != null && (animatable.isOpen() || animatable.isOpening()) && hasCyanTex) {
            return TEX_CYAN;
        }
        return TEX_AMBER;
    }

    @Override
    public ResourceLocation getAnimationResource(CryoPodBlockEntity animatable) {
        return ANIM;
    }

    @Override
    public void setCustomAnimations(CryoPodBlockEntity animatable, long instanceId,
                                    AnimationState<CryoPodBlockEntity> state) {
        super.setCustomAnimations(animatable, instanceId, state);
        GeoBone deadBone = getAnimationProcessor().getBone("dead_occupant");
        if (deadBone != null && animatable != null) {
            deadBone.setHidden(!animatable.isDeceased());
        }
    }

    private static void refreshTexCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasCyanTex = rm.getResource(TEX_CYAN).isPresent();
            hasDeadTex = rm.getResource(TEX_DEAD).isPresent();
        }
    }
}
