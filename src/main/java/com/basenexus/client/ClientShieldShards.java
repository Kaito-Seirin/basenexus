package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-side physical glass shard system for shield breaches and self-destruct dome collapse.
 * Shards detach from the shield, fall with gravity, spin in 3D, and shatter on ground impact with glass sound.
 */
public final class ClientShieldShards {
    private static final ResourceLocation SHARD_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/shield_shard.png");
    private static final RenderType SHARD_RENDER_TYPE = ShardRenderTypes.createShardType(SHARD_TEX);
    private static final int MAX_SHARDS = 64;

    private static final List<Shard> SHARDS = new ArrayList<>();

    private ClientShieldShards() {}

    private static final class Shard {
        double x, y, z;
        double xo, yo, zo;
        double vx, vy, vz;
        float rx, ry, rz;
        float rxo, ryo, rzo;
        float vrx, vry, vrz;
        float scale;
        float r, g, b;
        int age;
        final int maxAge;

        Shard(double x, double y, double z, double vx, double vy, double vz,
              float vrx, float vry, float vrz, float scale, float r, float g, float b, int maxAge) {
            this.x = this.xo = x;
            this.y = this.yo = y;
            this.z = this.zo = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.vrx = vrx;
            this.vry = vry;
            this.vrz = vrz;
            this.scale = scale;
            this.r = r;
            this.g = g;
            this.b = b;
            this.maxAge = maxAge;
        }
    }

    public static void handleBreachPacket(NexusPackets.ShieldBreachPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        spawnBreachBurst(payload.corePos(), payload.radius(), payload.colorRgb(), payload.isSelfDestruct());
    }

    public static void spawnBreachBurst(BlockPos corePos, float radius, int colorRgb, boolean isSelfDestruct) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        RandomSource rand = mc.level.random;
        double cx = corePos.getX() + 0.5D;
        double cy = corePos.getY() + 0.5D;
        double cz = corePos.getZ() + 0.5D;

        float r = ((colorRgb >> 16) & 0xFF) / 255.0F;
        float g = ((colorRgb >> 8) & 0xFF) / 255.0F;
        float b = (colorRgb & 0xFF) / 255.0F;
        if (isSelfDestruct) {
            r = 1.0F;
            g = 0.42F;
            b = 0.14F;
        }

        int count = isSelfDestruct ? MAX_SHARDS : Math.min(56, MAX_SHARDS);
        for (int i = 0; i < count; i++) {
            double theta = rand.nextDouble() * Math.PI * 2.0D;
            double phi = (rand.nextDouble() * 0.72D + 0.08D) * Math.PI * 0.5D;
            double nx = Math.cos(phi) * Math.cos(theta);
            double ny = Math.sin(phi) * (rand.nextBoolean() ? 1.0D : -0.35D);
            double nz = Math.cos(phi) * Math.sin(theta);

            double sx = cx + nx * radius;
            double sy = cy + ny * radius;
            double sz = cz + nz * radius;

            double speed = 0.14D + rand.nextDouble() * (isSelfDestruct ? 0.36D : 0.24D);
            double vx = nx * speed + (rand.nextDouble() - 0.5D) * 0.12D;
            double vy = ny * speed * 0.5D + 0.10D + rand.nextDouble() * 0.18D;
            double vz = nz * speed + (rand.nextDouble() - 0.5D) * 0.12D;

            spawnShard(sx, sy, sz, vx, vy, vz, r, g, b, 0.45F + rand.nextFloat() * 0.55F, 70 + rand.nextInt(45));
        }

        mc.level.playLocalSound(cx, cy, cz, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.8F, 0.72F, false);
    }

    public static void spawnShard(double x, double y, double z, double vx, double vy, double vz,
                                  float r, float g, float b, float scale, int maxAge) {
        while (SHARDS.size() >= MAX_SHARDS) {
            SHARDS.remove(0);
        }
        Minecraft mc = Minecraft.getInstance();
        RandomSource rand = mc.level != null ? mc.level.random : RandomSource.create();
        SHARDS.add(new Shard(
                x, y, z, vx, vy, vz,
                (rand.nextFloat() - 0.5F) * 26.0F,
                (rand.nextFloat() - 0.5F) * 26.0F,
                (rand.nextFloat() - 0.5F) * 26.0F,
                scale, r, g, b, maxAge
        ));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused() || SHARDS.isEmpty()) return;

        int soundsThisTick = 0;
        Iterator<Shard> it = SHARDS.iterator();
        while (it.hasNext()) {
            Shard s = it.next();
            s.xo = s.x;
            s.yo = s.y;
            s.zo = s.z;
            s.rxo = s.rx;
            s.ryo = s.ry;
            s.rzo = s.rz;

            s.vy -= 0.045D; // Gravity
            s.vx *= 0.985D;
            s.vz *= 0.985D;

            s.x += s.vx;
            s.y += s.vy;
            s.z += s.vz;

            s.rx += s.vrx;
            s.ry += s.vry;
            s.rz += s.vrz;
            s.age++;

            BlockPos bp = BlockPos.containing(s.x, s.y - 0.05D, s.z);
            boolean hitGround = mc.level.isLoaded(bp) && mc.level.getBlockState(bp).isSolidRender(mc.level, bp);
            if (hitGround || s.age >= s.maxAge) {
                if (hitGround) {
                    if (soundsThisTick < 3) {
                        mc.level.playLocalSound(s.x, s.y, s.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS,
                                0.35F, 0.95F + mc.level.random.nextFloat() * 0.45F, false);
                        soundsThisTick++;
                    }
                    mc.level.addParticle(
                            new BlockParticleOption(ParticleTypes.BLOCK, Blocks.CYAN_STAINED_GLASS.defaultBlockState()),
                            s.x, s.y + 0.08D, s.z,
                            (mc.level.random.nextDouble() - 0.5D) * 0.2D,
                            0.12D,
                            (mc.level.random.nextDouble() - 0.5D) * 0.2D
                    );
                }
                it.remove();
            }
        }
    }

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Vec3 cam, float partialTick) {
        if (SHARDS.isEmpty()) return;
        VertexConsumer vc = bufferSource.getBuffer(SHARD_RENDER_TYPE);
        for (Shard s : SHARDS) {
            double px = Mth.lerp(partialTick, s.xo, s.x) - cam.x;
            double py = Mth.lerp(partialTick, s.yo, s.y) - cam.y;
            double pz = Mth.lerp(partialTick, s.zo, s.z) - cam.z;
            float rx = Mth.lerp(partialTick, s.rxo, s.rx);
            float ry = Mth.lerp(partialTick, s.ryo, s.ry);
            float rz = Mth.lerp(partialTick, s.rzo, s.rz);
            float fade = 1.0F - Mth.clamp((s.age - s.maxAge * 0.7F) / (s.maxAge * 0.3F), 0.0F, 1.0F);
            float alpha = 0.88F * fade;
            float half = s.scale * 0.5F;

            poseStack.pushPose();
            poseStack.translate(px, py, pz);
            poseStack.mulPose(Axis.XP.rotationDegrees(rx));
            poseStack.mulPose(Axis.YP.rotationDegrees(ry));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rz));

            PoseStack.Pose pose = poseStack.last();
            // Double-sided translucent hex glass shard quad
            vc.addVertex(pose.pose(), -half, -half, 0.0F).setColor(s.r, s.g, s.b, alpha).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), half, -half, 0.0F).setColor(s.r, s.g, s.b, alpha).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), half, half, 0.0F).setColor(s.r, s.g, s.b, alpha).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
            vc.addVertex(pose.pose(), -half, half, 0.0F).setColor(s.r, s.g, s.b, alpha).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);

            poseStack.popPose();
        }
        bufferSource.endBatch(SHARD_RENDER_TYPE);
    }

    private static final class ShardRenderTypes extends RenderStateShard {
        private ShardRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType createShardType(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_shield_shard",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    1024, false, true, state);
        }
    }
}
