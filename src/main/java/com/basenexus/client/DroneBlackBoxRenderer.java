package com.basenexus.client;

import com.basenexus.block.DroneBlackBoxBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class DroneBlackBoxRenderer extends GeoBlockRenderer<DroneBlackBoxBlockEntity> {
    public DroneBlackBoxRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new DroneBlackBoxModel());
    }

    @Override
    public RenderType getRenderType(DroneBlackBoxBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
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
}
