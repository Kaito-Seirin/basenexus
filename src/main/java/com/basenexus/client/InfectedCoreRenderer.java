package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlock;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.config.BaseNexusConfig;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class InfectedCoreRenderer extends GeoBlockRenderer<InfectedCoreBlockEntity> {
    private static final ResourceLocation SHIELD_INFECTED_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/shield_infected.png");
    private static final RenderType SHIELD_INFECTED_TYPE = InfectedShieldRenderTypes.create(SHIELD_INFECTED_TEX);

    private static final double SPORE_RENDER_DIST_SQ = 48.0D * 48.0D;
    private static final long RIPPLE_DURATION_MS = 600L;
    private static final List<ShieldRipple> ACTIVE_RIPPLES = new java.util.concurrent.CopyOnWriteArrayList<>();

    private record ShieldRipple(BlockPos corePos, Vec3 hitPos, long startMs) {}

    static {
        com.basenexus.event.InfectedCoreEvents.setClientRippleHook((corePos, hitPos) -> {
            long now = System.currentTimeMillis();
            ACTIVE_RIPPLES.removeIf(rp -> now - rp.startMs > RIPPLE_DURATION_MS);
            if (ACTIVE_RIPPLES.size() < 24) {
                ACTIVE_RIPPLES.add(new ShieldRipple(corePos.immutable(), hitPos, now));
            }
        });
    }

    // Crimson-amber atmospheric spore dust particles for Infected Core vents
    private static final DustParticleOptions SPORE_DUST_CRIMSON =
            new DustParticleOptions(new Vector3f(0.88F, 0.14F, 0.16F), 0.90F);
    private static final DustParticleOptions SPORE_DUST_AMBER =
            new DustParticleOptions(new Vector3f(0.98F, 0.44F, 0.12F), 0.85F);

    // Game-tick interval between spore bursts per tier (T0 unused, T1 rare -> T5 dense)
    private static final int[] SPORE_INTERVAL_TICKS = new int[]{0, 12, 8, 5, 3, 2};

    // Exact spore_vents coordinates (in block units = px / 16.0F) from v5.2 beam_coords.json
    private static final float[][][] SPORE_VENTS = new float[][][]{
            {}, // T0
            {}, // T1 (ambient crystal/pedestal spores only)
            {}, // T2 (ambient crystal/pedestal spores only)
            {   // T3
                    {-17.081F / 16.0F, 18.607F / 16.0F, -15.843F / 16.0F},
                    { 17.092F / 16.0F, 18.001F / 16.0F,  15.852F / 16.0F}
            },
            {   // T4
                    {-19.463F / 16.0F, 22.706F / 16.0F, -18.663F / 16.0F},
                    { 19.691F / 16.0F, 21.499F / 16.0F, -18.259F / 16.0F},
                    {-19.704F / 16.0F, 20.695F / 16.0F,  18.059F / 16.0F},
                    { 19.472F / 16.0F, 22.105F / 16.0F,  18.461F / 16.0F}
            },
            {   // T5
                    {-27.463F / 16.0F, 29.313F / 16.0F, -26.04F / 16.0F},
                    { 27.271F / 16.0F, 27.704F / 16.0F, -26.263F / 16.0F},
                    {-27.285F / 16.0F, 26.499F / 16.0F,  26.068F / 16.0F},
                    { 27.466F / 16.0F, 28.909F / 16.0F,  26.251F / 16.0F},
                    {-30.544F / 16.0F, 24.315F / 16.0F,   1.469F / 16.0F},
                    { 30.535F / 16.0F, 24.919F / 16.0F,  -1.467F / 16.0F}
            }
    };

    private float lastCrystalYOffset = 0.0F;
    private WeakReference<ClientLevel> lastSporeLevel = new WeakReference<>(null);
    private final Map<BlockPos, Long> lastSporeTick = new HashMap<>();

    public InfectedCoreRenderer(BlockEntityRendererProvider.Context ctx) {
        super(new InfectedCoreModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public RenderType getRenderType(InfectedCoreBlockEntity animatable, ResourceLocation texture,
                                    MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public void preRender(PoseStack poseStack, InfectedCoreBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            int tier = Mth.clamp(animatable.getTier(), 0, InfectedCoreBlockEntity.MAX_TIER);
            model.getBone("crystal").ifPresent(b ->
                    this.lastCrystalYOffset = (b.getPivotY() + b.getPosY()) / 16.0F - CoreBeamRenderHelper.getCrystalBaseY(tier));
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public void defaultRender(PoseStack poseStack, InfectedCoreBlockEntity animatable, MultiBufferSource bufferSource,
                              RenderType renderType, VertexConsumer buffer, float yaw, float partialTick, int packedLight) {
        int tier = Mth.clamp(animatable.getTier(), 0, InfectedCoreBlockEntity.MAX_TIER);
        this.lastCrystalYOffset = 0.0F;

        poseStack.pushPose();
        super.defaultRender(poseStack, animatable, bufferSource, renderType, buffer, yaw, partialTick, 0x00F000F0);

        if (BaseNexusConfig.RENDER_CORE_BEAMS.get() && RenderLodHelper.getLodTier(animatable.getBlockPos()) < 1) {
            long gameTime = animatable.getLevel() != null ? animatable.getLevel().getGameTime() : 0L;
            float timeTicks = gameTime + partialTick;
            boolean liquidating = animatable.isLiquidating();
            float pulse = 0.5F + 0.5F * (float) Math.sin(timeTicks * (liquidating ? 0.55F : 0.16F));
            float br = 1.0F;
            float bg = liquidating ? (0.18F + 0.24F * pulse) : (0.06F + 0.04F * pulse);
            float bb = liquidating ? (0.10F + 0.08F * pulse) : (0.14F + tier * 0.03F);
            float ba = liquidating ? (0.85F + 0.15F * pulse) : 0.78F;

            poseStack.pushPose();
            poseStack.translate(0.5D, 0.0D, 0.5D);
            CoreBeamRenderHelper.drawStabilizerBeams(
                    poseStack, bufferSource, tier, this.lastCrystalYOffset,
                    br, bg, bb, ba, timeTicks
            );
            if (liquidating || tier >= 4) {
                renderBioPulseArcs(bufferSource, poseStack, tier, timeTicks, liquidating);
            }
            poseStack.popPose();
        }
        poseStack.popPose();

        renderTierCoreAura(poseStack, bufferSource, animatable, tier);
        spawnAtmosphericSpores(animatable, tier, 1.0F);
    }

    private static void renderBioPulseArcs(MultiBufferSource bufferSource, PoseStack poseStack,
                                           int tier, float timeTicks, boolean liquidating) {
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_INFECTED_TYPE);
        PoseStack.Pose pose = poseStack.last();
        int arcs = liquidating ? 4 : 2;
        float span = tier >= 5 ? 1.85F : 1.15F;
        float yTop = CoreBeamRenderHelper.getCrystalBaseY(tier) + 0.45F;
        float r = 1.0F;
        float g = liquidating ? 0.34F : 0.08F;
        float b = liquidating ? 0.14F : 0.28F;
        int seed = (int) (timeTicks * 0.9F);
        for (int a = 0; a < arcs; a++) {
            double ang = (Math.PI * 2.0D * a) / arcs + timeTicks * 0.05D;
            float sx = (float) Math.cos(ang) * span;
            float sz = (float) Math.sin(ang) * span;
            float sy = 0.35F;
            float px = sx, py = sy, pz = sz;
            for (int s = 1; s <= 5; s++) {
                float t = s / 5.0F;
                float j = s == 5 ? 0.0F : ((((seed * 37 + a * 13 + s * 7) * 0x45d9f3b) >>> 16) & 0xFF) / 255.0F - 0.5F;
                float nx = sx * (1.0F - t) + j * 0.45F;
                float ny = sy + (yTop - sy) * t + j * 0.30F;
                float nz = sz * (1.0F - t) - j * 0.45F;
                float w = liquidating ? 0.06F : 0.038F;
                addQuad(vc, pose,
                        px - w, py, pz, 0.0F, t,
                        px + w, py, pz, 1.0F, t,
                        nx + w, ny, nz, 1.0F, t + 0.2F,
                        nx - w, ny, nz, 0.0F, t + 0.2F,
                        r, g, b, liquidating ? 0.85F : 0.55F, span);
                px = nx; py = ny; pz = nz;
            }
        }
    }

    /**
     * Spawns throttled client-side spore particles rising from v5.2 {@code spore_vents} (T3-T5)
     * and rare ambient spores around the crystal/pedestal (T1-T2).
     */
    private void spawnAtmosphericSpores(InfectedCoreBlockEntity core, int tier, float tierScale) {
        if (tier < 1) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || core.getLevel() != level) return;

        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        BlockPos bp = core.getBlockPos();
        if (bp.distToCenterSqr(cam.x, cam.y, cam.z) >= SPORE_RENDER_DIST_SQ) return;

        long gameTime = level.getGameTime();
        int interval = SPORE_INTERVAL_TICKS[Mth.clamp(tier, 0, SPORE_INTERVAL_TICKS.length - 1)];
        if (interval <= 0 || (gameTime % interval) != 0L) return;

        if (this.lastSporeLevel.get() != level) {
            this.lastSporeLevel = new WeakReference<>(level);
            this.lastSporeTick.clear();
        } else if (this.lastSporeTick.size() > 64) {
            this.lastSporeTick.clear();
        }
        Long prevTick = this.lastSporeTick.put(bp, gameTime);
        if (prevTick != null && prevTick == gameTime) return;

        RandomSource rand = level.random;
        double cx = bp.getX() + 0.5D;
        double cy = bp.getY();
        double cz = bp.getZ() + 0.5D;
        boolean liquidating = core.isLiquidating();

        float[][] vents = SPORE_VENTS[Mth.clamp(tier, 0, SPORE_VENTS.length - 1)];
        if (vents.length > 0) {
            Direction facing = core.getBlockState().hasProperty(InfectedCoreBlock.FACING)
                    ? core.getBlockState().getValue(InfectedCoreBlock.FACING)
                    : Direction.NORTH;

            for (float[] vent : vents) {
                float lx = vent[0] * tierScale;
                float ly = vent[1] * tierScale;
                float lz = vent[2] * tierScale;

                // Match rotateBlock(Direction, PoseStack) right-handed Y rotation
                double rx;
                double rz;
                switch (facing) {
                    case SOUTH -> {
                        rx = -lx;
                        rz = -lz;
                    }
                    case WEST -> {
                        rx = lz;
                        rz = -lx;
                    }
                    case EAST -> {
                        rx = -lz;
                        rz = lx;
                    }
                    default -> {
                        rx = lx;
                        rz = lz;
                    }
                }

                double vx = cx + rx;
                double vy = cy + ly;
                double vz = cz + rz;

                // Smoothly grow plume density from T3 -> T5
                int count = (tier >= 5) ? 2 : (rand.nextFloat() < (tier == 4 ? 0.85F : 0.65F) ? 1 : 0);
                if (liquidating && count < 2) count++;
                for (int i = 0; i < count; i++) {
                    double ox = (rand.nextDouble() - 0.5D) * 0.14D;
                    double oz = (rand.nextDouble() - 0.5D) * 0.14D;
                    double dx = (rand.nextDouble() - 0.5D) * 0.018D;
                    double dy = 0.032D + rand.nextDouble() * (0.030D + tier * 0.008D);
                    double dz = (rand.nextDouble() - 0.5D) * 0.018D;

                    float roll = rand.nextFloat();
                    if (roll < 0.45F) {
                        level.addParticle(ParticleTypes.CRIMSON_SPORE, vx + ox, vy, vz + oz, dx, dy, dz);
                    } else if (roll < 0.72F) {
                        level.addParticle(roll < 0.58F ? SPORE_DUST_CRIMSON : SPORE_DUST_AMBER,
                                vx + ox, vy, vz + oz, dx, dy * 1.15D, dz);
                    } else {
                        level.addParticle(ParticleTypes.ASH, vx + ox, vy, vz + oz, dx, dy * 0.9D, dz);
                    }
                }
            }
        }

        // Ambient spores around the crystal/pedestal (rare at T1-T2, building into a dense Hive Heart cloud by T5)
        double crystalY = cy + (CoreBeamRenderHelper.getCrystalBaseY(tier) + this.lastCrystalYOffset) * tierScale;
        int ambientCount = switch (tier) {
            case 1 -> (rand.nextFloat() < 0.55F ? 1 : 0);
            case 2 -> 1;
            case 3 -> 1;
            case 4 -> 2;
            default -> 4;
        };
        double spread = 0.42D + tier * 0.22D;
        for (int i = 0; i < ambientCount; i++) {
            double angle = rand.nextDouble() * Math.PI * 2.0D;
            double dist = (0.25D + rand.nextDouble() * 0.75D) * spread;
            double px = cx + Math.cos(angle) * dist;
            double py = crystalY + (rand.nextDouble() - 0.55D) * (0.55D + tier * 0.16D);
            double pz = cz + Math.sin(angle) * dist;
            double dy = 0.012D + rand.nextDouble() * (0.018D + tier * 0.005D);
            double dx = (rand.nextDouble() - 0.5D) * 0.012D;
            double dz = (rand.nextDouble() - 0.5D) * 0.012D;

            float roll = rand.nextFloat();
            if (roll < 0.50F) {
                level.addParticle(ParticleTypes.CRIMSON_SPORE, px, py, pz, dx, dy, dz);
            } else if (roll < 0.80F) {
                level.addParticle(rand.nextBoolean() ? SPORE_DUST_CRIMSON : SPORE_DUST_AMBER,
                        px, py, pz, dx, dy, dz);
            } else {
                level.addParticle(ParticleTypes.ASH, px, py, pz, dx, dy, dz);
            }
        }
    }

    /**
     * Renders tier-scaled (T0..T5) pulsing mycelium/crimson core aura & orbital bio-rings around the Infected Core.
     */
    private static void renderTierCoreAura(PoseStack poseStack, MultiBufferSource bufferSource,
                                           InfectedCoreBlockEntity core, int tier) {
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float speed = core.isLiquidating() ? 8.0F : (2.2F + tier * 0.55F);
        float pulse = 0.5F + 0.5F * (float) Math.sin(time * speed);

        float auraRadius = 0.78F + tier * 0.20F + pulse * (0.06F + tier * 0.02F);
        float r = core.isLiquidating() ? 1.0F : (0.82F + tier * 0.03F);
        float g = core.isLiquidating() ? (0.30F + 0.30F * pulse) : (0.07F + 0.03F * pulse);
        float b = core.isLiquidating() ? 0.20F : (0.16F + tier * 0.06F);
        float alpha = Mth.clamp(0.22F + tier * 0.06F + pulse * 0.12F, 0.20F, 0.72F);

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.85D + tier * 0.06D, 0.5D);
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_INFECTED_TYPE);

        // Inner pulsing crimson/mycelium bio-aura shell
        int slices = 14;
        int stacks = 8;
        PoseStack.Pose auraPose = poseStack.last();
        float uvShift = (time * 0.15F) % 1.0F;
        for (int i = 0; i < stacks; i++) {
            double phi0 = Math.PI * (-0.5D + (double) i / stacks);
            double phi1 = Math.PI * (-0.5D + (double) (i + 1) / stacks);
            float y0 = (float) Math.sin(phi0) * auraRadius;
            float y1 = (float) Math.sin(phi1) * auraRadius;
            float r0 = (float) Math.cos(phi0) * auraRadius;
            float r1 = (float) Math.cos(phi1) * auraRadius;
            float v0 = (float) i / stacks * 2.0F + uvShift;
            float v1 = (float) (i + 1) / stacks * 2.0F + uvShift;

            for (int j = 0; j < slices; j++) {
                double th0 = 2.0D * Math.PI * j / slices;
                double th1 = 2.0D * Math.PI * (j + 1) / slices;
                float u0 = (float) j / slices * 3.0F + uvShift;
                float u1 = (float) (j + 1) / slices * 3.0F + uvShift;
                addQuad(vc, auraPose,
                        (float) Math.cos(th0) * r0, y0, (float) Math.sin(th0) * r0, u0, v0,
                        (float) Math.cos(th1) * r0, y0, (float) Math.sin(th1) * r0, u1, v0,
                        (float) Math.cos(th1) * r1, y1, (float) Math.sin(th1) * r1, u1, v1,
                        (float) Math.cos(th0) * r1, y1, (float) Math.sin(th0) * r1, u0, v1,
                        r, g, b, alpha, auraRadius);
            }
        }

        // Orbital mycelium bio-rings scaling in count (1..5) and radius with Tier
        int ringCount = Math.min(5, tier);
        for (int ring = 0; ring < ringCount; ring++) {
            poseStack.pushPose();
            float dir = (ring % 2 == 0) ? 1.0F : -1.0F;
            poseStack.mulPose(Axis.YP.rotationDegrees(time * dir * (28.0F + ring * 14.0F + tier * 6.0F)));
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0F + ring * 22.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees((ring % 2 == 0 ? 1 : -1) * (12.0F + ring * 10.0F)));

            float ringR = 1.05F + ring * 0.24F + tier * 0.05F;
            float bandH = 0.06F + tier * 0.015F;
            int segs = 20;
            PoseStack.Pose ringPose = poseStack.last();
            float ringAlpha = Mth.clamp(0.42F + tier * 0.07F + pulse * 0.15F, 0.35F, 0.90F);
            for (int s = 0; s < segs; s++) {
                double a0 = 2.0D * Math.PI * s / segs;
                double a1 = 2.0D * Math.PI * (s + 1) / segs;
                float x0 = (float) Math.cos(a0) * ringR;
                float z0 = (float) Math.sin(a0) * ringR;
                float x1 = (float) Math.cos(a1) * ringR;
                float z1 = (float) Math.sin(a1) * ringR;
                float ru0 = (float) s / segs * 4.0F + uvShift;
                float ru1 = (float) (s + 1) / segs * 4.0F + uvShift;
                addQuad(vc, ringPose,
                        x0, -bandH, z0, ru0, 0.0F,
                        x1, -bandH, z1, ru1, 0.0F,
                        x1, bandH, z1, ru1, 0.4F,
                        x0, bandH, z0, ru0, 0.4F,
                        r, g * 1.2F, Math.min(1.0F, b + 0.12F), ringAlpha, ringR);
            }
            poseStack.popPose();
        }
        poseStack.popPose();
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
    public AABB getRenderBoundingBox(InfectedCoreBlockEntity be) {
        return AABB.INFINITE;
    }

    @Override
    public boolean shouldRenderOffScreen(InfectedCoreBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !BaseNexusConfig.RENDER_SHIELD_DOME.get()) return;

        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(mc.level);
        if (cores.isEmpty()) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

        boolean drewAny = false;
        for (InfectedCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            BlockPos bp = core.getBlockPos();
            int tier = Mth.clamp(core.getTier(), 0, InfectedCoreBlockEntity.MAX_TIER);
            float radius = core.getShieldRadius();
            double camDist = Math.sqrt(bp.distToCenterSqr(cam.x, cam.y, cam.z));
            int slices = camDist > 48.0D ? 24 : 36;
            int stacks = camDist > 48.0D ? 14 : 20;

            float pulseSpeed = core.isLiquidating() ? 10.0F : (2.4F + tier * 0.55F);
            float pulse = 0.62F + tier * 0.04F + 0.14F * (float) Math.sin(time * pulseSpeed);
            float uvU = (time * (0.04F + tier * 0.015F)) % 1.0F;
            float uvV = (time * (0.07F + tier * 0.02F)) % 1.0F;

            float r = core.isLiquidating() ? 1.0F : (0.86F + tier * 0.025F);
            float g = core.isLiquidating() ? (0.30F + 0.35F * (float) Math.abs(Math.sin(time * 10.0F))) : (0.08F + 0.04F * (float) Math.sin(time * 2.0F));
            float b = core.isLiquidating() ? 0.18F : (0.14F + tier * 0.045F);

            renderInfectedSphere(poseStack, bufferSource, bp, cam, radius,
                    r, g, b, pulse, slices, stacks, uvU, uvV, time, tier, core);
            drewAny = true;
        }
        if (drewAny) {
            bufferSource.endBatch(SHIELD_INFECTED_TYPE);
        }
    }

    private static void renderInfectedSphere(PoseStack poseStack, MultiBufferSource bufferSource,
                                             BlockPos center, Vec3 cam, float radius,
                                             float r, float g, float b, float alpha,
                                             int slices, int stacks, float uvU, float uvV,
                                             float time, int tier, InfectedCoreBlockEntity core) {
        poseStack.pushPose();
        poseStack.translate(center.getX() + 0.5D - cam.x, center.getY() + 0.5D - cam.y, center.getZ() + 0.5D - cam.z);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(SHIELD_INFECTED_TYPE);

        boolean hasBreach = core.hasActiveBreach();
        float breachAngle = core.getBreachAngle();
        long nowMs = System.currentTimeMillis();
        ACTIVE_RIPPLES.removeIf(rp -> nowMs - rp.startMs > RIPPLE_DURATION_MS);
        float uTile = Math.max(8.0F, radius * 0.65F);
        float vTile = Math.max(4.0F, radius * 0.35F);

        for (int i = 0; i < stacks; i++) {
            double phi0 = Math.PI * (-0.5D + (double) i / stacks);
            double phi1 = Math.PI * (-0.5D + (double) (i + 1) / stacks);
            float y0 = (float) Math.sin(phi0) * radius;
            float y1 = (float) Math.sin(phi1) * radius;
            float r0 = (float) Math.cos(phi0) * radius;
            float r1 = (float) Math.cos(phi1) * radius;
            float v0 = (float) i / stacks * vTile + uvV;
            float v1 = (float) (i + 1) / stacks * vTile + uvV;

            for (int j = 0; j < slices; j++) {
                double th0 = 2.0D * Math.PI * j / slices;
                double th1 = 2.0D * Math.PI * (j + 1) / slices;

                if (hasBreach) {
                    float midY = (y0 + y1) * 0.5F;
                    double midAngle = (th0 + th1) * 0.5D;
                    float diffDeg = Math.abs(Mth.wrapDegrees((float) Math.toDegrees(midAngle - breachAngle)));
                    if (diffDeg <= InfectedCoreBlockEntity.BREACH_HALF_ANGLE_DEG
                            && Math.abs(midY - 1.0F) <= 2.2F) {
                        continue; // Small crawl-hole portal breach in the crimson shield
                    }
                }

                float x00 = (float) Math.cos(th0) * r0;
                float z00 = (float) Math.sin(th0) * r0;
                float x10 = (float) Math.cos(th1) * r0;
                float z10 = (float) Math.sin(th1) * r0;
                float x01 = (float) Math.cos(th0) * r1;
                float z01 = (float) Math.sin(th0) * r1;
                float x11 = (float) Math.cos(th1) * r1;
                float z11 = (float) Math.sin(th1) * r1;

                float u0 = (float) j / slices * uTile + uvU;
                float u1 = (float) (j + 1) / slices * uTile + uvU;

                // Living mycelium pulse wave across the Spore organic hexes + contact ripple flash
                float wave = 0.80F + 0.20F * (float) Math.sin(phi0 * 6.0D - time * (2.5F + tier * 0.5F) + th0 * 2.0D);
                float rippleBoost = 0.0F;
                if (!ACTIVE_RIPPLES.isEmpty()) {
                    double wx = center.getX() + 0.5D + x00;
                    double wy = center.getY() + 0.5D + y0;
                    double wz = center.getZ() + 0.5D + z00;
                    for (ShieldRipple rp : ACTIVE_RIPPLES) {
                        if (!rp.corePos.equals(center)) continue;
                        float age = (nowMs - rp.startMs) / (float) RIPPLE_DURATION_MS;
                        double d = rp.hitPos.distanceTo(new Vec3(wx, wy, wz));
                        double ringR = 0.8D + age * 4.2D;
                        if (Math.abs(d - ringR) < 1.35D) {
                            rippleBoost = Math.max(rippleBoost, (1.0F - age) * 0.85F);
                        }
                    }
                }
                float vr = Mth.clamp(r * wave + rippleBoost, 0.0F, 1.0F);
                float vg = Mth.clamp(g * wave + rippleBoost * 0.65F, 0.0F, 1.0F);
                float vb = Mth.clamp(b * (wave + 0.08F) + rippleBoost * 0.70F, 0.0F, 1.0F);
                float va = Mth.clamp(alpha * wave + rippleBoost * 0.35F, 0.35F, 0.96F);

                addQuad(vc, pose,
                        x00, y0, z00, u0, v0,
                        x10, y0, z10, u1, v0,
                        x11, y1, z11, u1, v1,
                        x01, y1, z01, u0, v1,
                        vr, vg, vb, va, radius);
            }
        }
        poseStack.popPose();
    }

    private static void addQuad(VertexConsumer vc, PoseStack.Pose pose,
                                float x0, float y0, float z0, float u0, float v0,
                                float x1, float y1, float z1, float u1, float v1,
                                float x2, float y2, float z2, float u2, float v2,
                                float x3, float y3, float z3, float u3, float v3,
                                float r, float g, float b, float alpha, float radius) {
        float invR = 1.0F / Math.max(0.1F, radius);
        vc.addVertex(pose.pose(), x0, y0, z0).setColor(r, g, b, alpha).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x0 * invR, y0 * invR, z0 * invR);
        vc.addVertex(pose.pose(), x1, y1, z1).setColor(r, g, b, alpha).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x1 * invR, y1 * invR, z1 * invR);
        vc.addVertex(pose.pose(), x2, y2, z2).setColor(r, g, b, alpha).setUv(u2, v2)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x2 * invR, y2 * invR, z2 * invR);
        vc.addVertex(pose.pose(), x3, y3, z3).setColor(r, g, b, alpha).setUv(u3, v3)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, x3 * invR, y3 * invR, z3 * invR);
    }

    private static final class InfectedShieldRenderTypes extends RenderStateShard {
        private InfectedShieldRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType create(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_infected_shield",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    4096, false, true, state);
        }
    }
}
