package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.RelicGeneratorBlock;
import com.basenexus.block.RelicGeneratorBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

import java.util.EnumMap;
import java.util.Map;

public class RelicGeneratorModel extends GeoModel<RelicGeneratorBlockEntity> {
    private static final Map<RelicGeneratorBlock.RelicType, ResourceLocation> GEOS = new EnumMap<>(RelicGeneratorBlock.RelicType.class);
    private static final Map<RelicGeneratorBlock.RelicType, ResourceLocation> TEXS = new EnumMap<>(RelicGeneratorBlock.RelicType.class);
    private static final Map<RelicGeneratorBlock.RelicType, ResourceLocation> ANIMS = new EnumMap<>(RelicGeneratorBlock.RelicType.class);

    static {
        for (RelicGeneratorBlock.RelicType t : RelicGeneratorBlock.RelicType.values()) {
            GEOS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/" + t.id + ".geo.json"));
            TEXS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/" + t.id + ".png"));
            ANIMS.put(t, ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/" + t.id + ".animation.json"));
        }
    }

    @Override
    public ResourceLocation getModelResource(RelicGeneratorBlockEntity animatable) {
        return GEOS.getOrDefault(animatable.getRelicType(), GEOS.get(RelicGeneratorBlock.RelicType.RTG_CORE));
    }

    @Override
    public ResourceLocation getTextureResource(RelicGeneratorBlockEntity animatable) {
        return TEXS.getOrDefault(animatable.getRelicType(), TEXS.get(RelicGeneratorBlock.RelicType.RTG_CORE));
    }

    @Override
    public ResourceLocation getAnimationResource(RelicGeneratorBlockEntity animatable) {
        return ANIMS.getOrDefault(animatable.getRelicType(), ANIMS.get(RelicGeneratorBlock.RelicType.RTG_CORE));
    }
}
