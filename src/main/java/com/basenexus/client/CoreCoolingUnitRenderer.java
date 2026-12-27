package com.basenexus.client;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import java.util.Map;
import java.util.WeakHashMap;

public class CoreCoolingUnitRenderer extends GeoBlockRenderer<CoreCoolingUnitBlockEntity> {
    private static final double STEAM_DIST_SQ = 48.0D * 48.0D;
    private static final float LOW_WATER_THRESHOLD = 0.25F;
    private static final float OVERHEAT_THRESHOLD = 65.0F;

    private final Map<CoreCoolingUnitBlockEntity, Long> lastSteamTick = new WeakHashMap<>();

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
        float lvl = animatable.getWaterLevelFraction();
        model.getBone("water_level").ifPresent(bone -> {
            bone.setHidden(lvl <= 0.01F);
            bone.setScaleY(Math.max(0.05F, lvl));
        });
        if (!isReRender && animatable.isCoolingActive()) {
            applyStressEffects(poseStack, animatable, lvl, partialTick);
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, safeLight, packedOverlay, colour);
    }

    private void applyStressEffects(PoseStack poseStack, CoreCoolingUnitBlockEntity animatable,
                                    float waterLvl, float partialTick) {
        BaseCoreBlockEntity core = animatable.getLinkedCore();
        boolean lowWater = waterLvl < LOW_WATER_THRESHOLD;
        boolean overheating = core != null && (core.getOverheatCooldownTicks() > 0 || core.getOverheatProgress() >= OVERHEAT_THRESHOLD);
        if (!lowWater && !overheating) return;

        Level level = animatable.getLevel();
        if (level == null) return;

        // Subtle body-only vibration (no camera shake so TaCZ aiming is unaffected).
        long gameTime = level.getGameTime();
        float amp = overheating ? 0.018F : 0.010F;
        float t = (gameTime + partialTick) * 2.4F;
        poseStack.translate(
                Mth.sin(t * 1.7F) * amp,
                Mth.sin(t * 3.1F) * (amp * 0.4F),
                Mth.cos(t * 2.1F) * amp
        );

        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.player == null) return;

        BlockPos pos = animatable.getBlockPos();
        if (pos.distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ()) >= STEAM_DIST_SQ) return;

        long interval = overheating ? 10L : 18L;
        Long prev = lastSteamTick.get(animatable);
        if (prev != null && gameTime >= prev && gameTime - prev < interval) return;
        lastSteamTick.put(animatable, gameTime);

        RandomSource rand = level.random;
        ParticleOptions particle = overheating && (lowWater || rand.nextFloat() < 0.35F)
                ? ParticleTypes.SMOKE
                : ParticleTypes.CLOUD;
        double px = pos.getX() + 0.5D + (rand.nextDouble() - 0.5D) * 0.9D;
        double py = pos.getY() + 1.85D;
        double pz = pos.getZ() + 0.5D + (rand.nextDouble() - 0.5D) * 0.5D;
        level.addParticle(
                particle,
                px, py, pz,
                (rand.nextDouble() - 0.5D) * 0.02D,
                0.045D + rand.nextDouble() * 0.025D,
                (rand.nextDouble() - 0.5D) * 0.02D
        );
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
    public AABB getRenderBoundingBox(CoreCoolingUnitBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(3.0D);
    }
}
