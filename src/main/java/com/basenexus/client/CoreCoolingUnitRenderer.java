package com.basenexus.client;

import com.basenexus.block.CoreCoolingUnitBlock;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class CoreCoolingUnitRenderer extends GeoBlockRenderer<CoreCoolingUnitBlockEntity> {
    public CoreCoolingUnitRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new CoreCoolingUnitModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(CoreCoolingUnitBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, CoreCoolingUnitBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        model.getBone("water_level").ifPresent(bone -> {
            float lvl = animatable.getWaterLevelFraction();
            bone.setHidden(lvl <= 0.01F);
            bone.setScaleY(Math.max(0.05F, lvl));
        });
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    @Override
    protected void rotateBlock(Direction facing, PoseStack poseStack) {
        poseStack.translate(0.5D, 0.0D, 0.5D);
        float rot = switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(rot));
        poseStack.translate(-0.5D, 0.0D, -0.5D);
    }

    @Override
    public AABB getRenderBoundingBox(CoreCoolingUnitBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(3.0D);
    }
}
