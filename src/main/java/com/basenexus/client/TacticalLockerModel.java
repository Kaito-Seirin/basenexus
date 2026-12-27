package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.TacticalLockerBlock;
import com.basenexus.block.TacticalLockerBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.model.GeoModel;

/**
 * GeckoLib model for 1x2x1 industrial Tactical Lockers.
 * Switches role LED texture cleanly:
 * - {@code RESEARCH_LEAD}: {@code tactical_locker.png} (cyan LED)
 * - {@code SITE_SECURITY}: {@code tactical_locker_lime.png} (lime LED, Ely.by s2022786 tribute)
 * - {@code SOLO_OVERRIDE}: {@code tactical_locker_amber.png} (amber LED if present, else cyan fallback)
 */
public class TacticalLockerModel extends GeoModel<TacticalLockerBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/tactical_locker.geo.json");
    private static final ResourceLocation TEX_CYAN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/tactical_locker.png");
    private static final ResourceLocation TEX_LIME =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/tactical_locker_lime.png");
    private static final ResourceLocation TEX_AMBER =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/tactical_locker_amber.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/tactical_locker.animation.json");

    private static ResourceManager lastRm;
    private static boolean hasLimeTex;
    private static boolean hasAmberTex;

    @Override
    public ResourceLocation getModelResource(TacticalLockerBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(TacticalLockerBlockEntity animatable) {
        if (animatable != null) {
            refreshVariantCache();
            TacticalLockerBlock.LockerRole role = animatable.getRole();
            if (role == TacticalLockerBlock.LockerRole.SITE_SECURITY && hasLimeTex) {
                return TEX_LIME;
            }
            if (role == TacticalLockerBlock.LockerRole.SOLO_OVERRIDE && hasAmberTex) {
                return TEX_AMBER;
            }
        }
        return TEX_CYAN;
    }

    @Override
    public ResourceLocation getAnimationResource(TacticalLockerBlockEntity animatable) {
        return ANIM;
    }

    private static void refreshVariantCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasLimeTex = rm.getResource(TEX_LIME).isPresent();
            hasAmberTex = rm.getResource(TEX_AMBER).isPresent();
        }
    }
}
