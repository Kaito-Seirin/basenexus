package com.basenexus.client;

import com.basenexus.block.TacticalLockerBlock;
import com.basenexus.block.TacticalLockerBlockEntity;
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

public class TacticalLockerRenderer extends GeoBlockRenderer<TacticalLockerBlockEntity> {
    public TacticalLockerRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new TacticalLockerModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(TacticalLockerBlockEntity animatable, ResourceLocation texture,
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
    protected Direction getFacing(TacticalLockerBlockEntity tile) {
        if (tile.getBlockState().hasProperty(TacticalLockerBlock.FACING)) {
            return tile.getBlockState().getValue(TacticalLockerBlock.FACING);
        }
        return Direction.NORTH;
    }

    @Override
    public AABB getRenderBoundingBox(TacticalLockerBlockEntity be) {
        // Covers 1x2x1 locker plus outward-swinging doors
        return new AABB(be.getBlockPos()).inflate(0.75D, 1.5D, 0.75D);
    }
}
