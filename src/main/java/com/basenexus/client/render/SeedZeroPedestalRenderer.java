package com.basenexus.client.render;

import com.basenexus.block.SeedZeroPedestalBlock;
import com.basenexus.block.SeedZeroPedestalBlockEntity;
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

public class SeedZeroPedestalRenderer extends GeoBlockRenderer<SeedZeroPedestalBlockEntity> {
    public SeedZeroPedestalRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new SeedZeroPedestalModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(SeedZeroPedestalBlockEntity animatable, ResourceLocation texture,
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
    protected Direction getFacing(SeedZeroPedestalBlockEntity tile) {
        if (tile.getBlockState().hasProperty(SeedZeroPedestalBlock.FACING)) {
            return tile.getBlockState().getValue(SeedZeroPedestalBlock.FACING);
        }
        return Direction.NORTH;
    }

    @Override
    public AABB getRenderBoundingBox(SeedZeroPedestalBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(0.6D, 1.5D, 0.6D);
    }
}
