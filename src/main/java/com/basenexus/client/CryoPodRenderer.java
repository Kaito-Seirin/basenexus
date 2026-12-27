package com.basenexus.client;

import com.basenexus.block.CryoPodBlock;
import com.basenexus.block.CryoPodBlockEntity;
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

public class CryoPodRenderer extends GeoBlockRenderer<CryoPodBlockEntity> {
    public CryoPodRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new CryoPodModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(CryoPodBlockEntity animatable, ResourceLocation texture,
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
    protected Direction getFacing(CryoPodBlockEntity tile) {
        if (tile.getBlockState().hasProperty(CryoPodBlock.FACING)) {
            return tile.getBlockState().getValue(CryoPodBlock.FACING);
        }
        return Direction.NORTH;
    }

    @Override
    public AABB getRenderBoundingBox(CryoPodBlockEntity be) {
        // Covers monumental 3-block tall stasis chamber (24x48x24px) plus sliding door
        return new AABB(be.getBlockPos()).inflate(0.8D, 3.2D, 0.8D);
    }
}
