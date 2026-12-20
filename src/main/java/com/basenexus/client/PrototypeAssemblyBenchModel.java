package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.PrototypeAssemblyBenchBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class PrototypeAssemblyBenchModel extends GeoModel<PrototypeAssemblyBenchBlockEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "geo/block/prototype_assembly_bench.geo.json");
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/prototype_assembly_bench.png");
    private static final ResourceLocation ANIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "animations/block/prototype_assembly_bench.animation.json");

    @Override
    public ResourceLocation getModelResource(PrototypeAssemblyBenchBlockEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(PrototypeAssemblyBenchBlockEntity animatable) {
        return TEX;
    }

    @Override
    public ResourceLocation getAnimationResource(PrototypeAssemblyBenchBlockEntity animatable) {
        return ANIM;
    }
}
