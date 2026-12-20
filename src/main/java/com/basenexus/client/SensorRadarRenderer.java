package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SensorRadarBlockEntity;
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

public class SensorRadarRenderer extends GeoBlockRenderer<SensorRadarBlockEntity> {
    private static final ResourceLocation CONSOLE_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/table_top.png");
    private static final ResourceLocation DISH_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/radar_dish.png");
    private static final ResourceLocation TIP_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/radar_tip.png");

    public SensorRadarRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new SensorRadarModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                List.of("base_tripod"),
                List.of(
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("terminal_console"), null,
                                a -> CONSOLE_TEX, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 1
                        ),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("radar_dish"), "radar_head",
                                a -> DISH_TEX, false,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 3
                        ),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("antenna_tip"), "radar_head",
                                a -> TIP_TEX, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 3
                        )
                )
        ));
    }

    @Override
    public RenderType getRenderType(SensorRadarBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, SensorRadarBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("terminal_console").ifPresent(b -> b.setHidden(true));
            model.getBone("radar_dish").ifPresent(b -> b.setHidden(true));
            model.getBone("antenna_tip").ifPresent(b -> b.setHidden(true));
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public AABB getRenderBoundingBox(SensorRadarBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 3.0D, 2.0D);
    }

    @Override
    // Sodium-friendly culling
    public boolean shouldRenderOffScreen(SensorRadarBlockEntity be) {
        return true;
    }
}
