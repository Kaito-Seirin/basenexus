package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.create.CreateKineticInputBlock;
import com.basenexus.compat.create.CreateKineticInputBlockEntity;
import com.basenexus.compat.create.CreateKineticInputModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class CreateKineticInputRenderer extends GeoBlockRenderer<CreateKineticInputBlockEntity> {
    private static final ResourceLocation CREATE_SHAFT_ID =
            ResourceLocation.fromNamespaceAndPath("create", "shaft");

    public CreateKineticInputRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new CreateKineticInputModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    protected void rotateBlock(Direction facing, PoseStack poseStack) {
        switch (facing) {
            case SOUTH -> poseStack.mulPose(Axis.YP.rotationDegrees(180));
            case WEST -> poseStack.mulPose(Axis.YP.rotationDegrees(90));
            case EAST -> poseStack.mulPose(Axis.YP.rotationDegrees(-90));
            case UP -> {
                poseStack.translate(0.0D, 0.5D, 0.0D);
                poseStack.mulPose(Axis.XP.rotationDegrees(90));
                poseStack.translate(0.0D, -0.5D, 0.0D);
            }
            case DOWN -> {
                poseStack.translate(0.0D, 0.5D, 0.0D);
                poseStack.mulPose(Axis.XP.rotationDegrees(-90));
                poseStack.translate(0.0D, -0.5D, 0.0D);
            }
            default -> {}
        }
    }

    @Override
    public RenderType getRenderType(CreateKineticInputBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, CreateKineticInputBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            model.getBone("rotor_shaft").ifPresent(b -> b.setHidden(true));
        }
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    @Override
    public void defaultRender(PoseStack poseStack, CreateKineticInputBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int safeLight = (packedLight & 0xFFFF) < 0x80 ? 0x00D000D0 : packedLight;
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, safeLight);

        // Render genuine Create shaft aligned along the kinetic axis without Registrate BlockEntry dependency
        // Works for both T0 (1x1x1) and MK2 (3x2x1) because rotor_shaft bone is hidden on both models.
        BlockState state = animatable.getBlockState();
        if (state.hasProperty(CreateKineticInputBlock.FACING)) {
            Direction facing = state.getValue(CreateKineticInputBlock.FACING);
            Direction.Axis axis = facing.getAxis();
            Block shaftBlock = BuiltInRegistries.BLOCK.get(CREATE_SHAFT_ID);
            BlockState shaftState = shaftBlock.defaultBlockState();
            if (shaftState.hasProperty(BlockStateProperties.AXIS)) {
                shaftState = shaftState.setValue(BlockStateProperties.AXIS, axis);
            }
            float angle = KineticBlockEntityRenderer.getAngleForBe(animatable, animatable.getBlockPos(), axis);
            SuperByteBuffer shaft = CachedBuffers.block(shaftState);
            KineticBlockEntityRenderer.kineticRotationTransform(shaft, animatable, axis, angle, safeLight);
            shaft.renderInto(poseStack, bufferSource.getBuffer(RenderType.solid()));
        }

        if (animatable.isUpgrading()) {
            int totalTicks = animatable.getUpgradeTotalTicks();
            int remainingTicks = animatable.getUpgradeTicksRemaining();
            float progress01 = totalTicks > 0
                    ? Math.max(0.0F, Math.min(1.0F, 1.0F - (remainingTicks / (float) totalTicks)))
                    : 0.0F;
            UpgradeScaffoldRenderer.renderOver(poseStack, bufferSource, safeLight, OverlayTexture.NO_OVERLAY,
                    partialTick, 1.15F, 1.15F, progress01);
        }
    }

    @Override
    public AABB getRenderBoundingBox(CreateKineticInputBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2.0D);
    }
}
