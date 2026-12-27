package com.basenexus.client;

import com.basenexus.block.DecontaminationChamberBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class DecontaminationChamberRenderer extends GeoBlockRenderer<DecontaminationChamberBlockEntity> {
    public DecontaminationChamberRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new DecontaminationChamberModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(DecontaminationChamberBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    protected void rotateBlock(Direction facing, PoseStack poseStack) {
        float rot = switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(rot));
    }

    @Override
    public AABB getRenderBoundingBox(DecontaminationChamberBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D, 3.0D, 2.0D);
    }
}
