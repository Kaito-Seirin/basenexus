package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.PoleTier;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

import java.util.EnumMap;
import java.util.Map;

public class PowerRelayPoleModel extends GeoModel<PowerRelayPoleBlockEntity> {
    private static final Map<PoleTier, ResourceLocation> GEOS = new EnumMap<>(PoleTier.class);
    private static final Map<PoleTier, ResourceLocation> TEXS = new EnumMap<>(PoleTier.class);
    private static final Map<PoleTier, ResourceLocation> ANIMS = new EnumMap<>(PoleTier.class);

    static {
        for (PoleTier t : PoleTier.values()) {
            GEOS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/" + t.id + ".geo.json"));
            TEXS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/" + t.id + ".png"));
            ANIMS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/" + t.id + ".animation.json"));
        }
    }

    @Override
    public ResourceLocation getModelResource(PowerRelayPoleBlockEntity animatable) {
        return GEOS.getOrDefault(animatable.getTier(), GEOS.get(PoleTier.MV));
    }

    @Override
    public ResourceLocation getTextureResource(PowerRelayPoleBlockEntity animatable) {
        return TEXS.getOrDefault(animatable.getTier(), TEXS.get(PoleTier.MV));
    }

    @Override
    public ResourceLocation getAnimationResource(PowerRelayPoleBlockEntity animatable) {
        return ANIMS.getOrDefault(animatable.getTier(), ANIMS.get(PoleTier.MV));
    }
}
