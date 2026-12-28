package com.basenexus.client.render;

import com.basenexus.block.CryoManifoldConsoleBlock;
import com.basenexus.block.CryoManifoldConsoleBlockEntity;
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

public class CryoManifoldConsoleRenderer extends GeoBlockRenderer<CryoManifoldConsoleBlockEntity> {
    public CryoManifoldConsoleRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new CryoManifoldConsoleModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(CryoManifoldConsoleBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucent(texture);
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
    protected Direction getFacing(CryoManifoldConsoleBlockEntity tile) {
        if (tile.getBlockState().hasProperty(CryoManifoldConsoleBlock.FACING)) {
            return tile.getBlockState().getValue(CryoManifoldConsoleBlock.FACING);
        }
        return Direction.NORTH;
    }

    @Override
    public AABB getRenderBoundingBox(CryoManifoldConsoleBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(0.4D, 0.5D, 0.4D);
    }
}
