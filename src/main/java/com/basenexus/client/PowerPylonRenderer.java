package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.PowerPylonBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

import java.util.List;

public class PowerPylonRenderer extends GeoBlockRenderer<PowerPylonBlockEntity> {
    private static final ResourceLocation INSULATOR_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/pylon_insulator.png");

    public PowerPylonRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new PowerPylonModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                List.of("tower"),
                List.of(
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("insulators"), null,
                                a -> INSULATOR_TEX, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 2
                        )
                )
        ));
    }

    @Override
    public RenderType getRenderType(PowerPylonBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, PowerPylonBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("insulators").ifPresent(b -> b.setHidden(true));
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public AABB getRenderBoundingBox(PowerPylonBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 5.0D, 2.0D);
    }

    @Override
    // Sodium-friendly culling
    public boolean shouldRenderOffScreen(PowerPylonBlockEntity be) {
        return true;
    }
}
