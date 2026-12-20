package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ControlTerminalBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

import java.util.List;

public class ControlTerminalRenderer extends GeoBlockRenderer<ControlTerminalBlockEntity> {
    private static final ResourceLocation BASE_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/control_terminal.png");
    private static final ResourceLocation GLOW_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/control_terminal_glowmask.png");

    public ControlTerminalRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new ControlTerminalModel());
        addRenderLayer(new MultiPartGeoLayer<>(
                this,
                List.of("base", "pedestal"),
                List.of(
                        MultiPartGeoLayer.PartSpec.fullBright(BASE_TEX, "emitters", "holo_screen"),
                        new MultiPartGeoLayer.PartSpec<>(
                                List.of("emitters", "holo_screen"), null,
                                a -> GLOW_TEX, true,
                                a -> RenderLodHelper.getLodTier(a.getBlockPos()) < 2
                        )
                )
        ));
    }

    @Override
    public RenderType getRenderType(ControlTerminalBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, ControlTerminalBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("emitters").ifPresent(b -> b.setHidden(true));
            model.getBone("holo_screen").ifPresent(b -> b.setHidden(true));
        }
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    @Override
    public void defaultRender(PoseStack poseStack, ControlTerminalBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, safeLight);
    }
}
