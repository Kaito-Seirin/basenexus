package com.basenexus.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import javax.annotation.Nullable;

/**
 * Clean 3D diegetic world waypoint beacon for active prologue objectives:
 *   - LOCKER (cyan #2EE6FF)
 *   - SEED-ZERO CASE (amber #FFB020)
 *   - EXIT (emerald #28E08B)
 */
public final class PrologueWaypointRenderer {
    private static final RenderType BEAM_TYPE =
            RenderType.entityTranslucentEmissive(ResourceLocation.withDefaultNamespace("textures/misc/white.png"));

    @Nullable private static BlockPos activePos = null;
    private static String activeLabelKey = "";
    private static int activeColorRgb = 0x2EE6FF;

    private PrologueWaypointRenderer() {}

    public static void setActiveWaypoint(String labelKey, @Nullable BlockPos pos, int colorRgb) {
        if (pos == null || pos.equals(BlockPos.ZERO) || labelKey == null || labelKey.isBlank()) {
            activePos = null;
            activeLabelKey = "";
            return;
        }
        activePos = pos.immutable();
        activeLabelKey = labelKey;
        activeColorRgb = colorRgb;
    }

    public static void clear() {
        activePos = null;
        activeLabelKey = "";
    }

    @Nullable
    public static BlockPos getActivePos() { return activePos; }
    public static String getActiveLabelKey() { return activeLabelKey; }
    public static int getActiveColorRgb() { return activeColorRgb; }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        BlockPos pos = activePos;
        if (pos == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        float pulse = 0.55F + 0.35F * (float) Math.sin(time * 4.2D);

        float r = ((activeColorRgb >> 16) & 0xFF) / 255.0F;
        float g = ((activeColorRgb >> 8) & 0xFF) / 255.0F;
        float b = (activeColorRgb & 0xFF) / 255.0F;

        ps.pushPose();
        ps.translate(pos.getX() + 0.5D - cam.x, pos.getY() + 0.2D - cam.y, pos.getZ() + 0.5D - cam.z);
        Matrix4f mat = ps.last().pose();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buf.getBuffer(BEAM_TYPE);

        float hw = 0.14F + 0.04F * (float) Math.sin(time * 3.0D);
        float h = 14.0F;
        int alpha = Math.round(95 * pulse);
        // Vertical 4-sided translucent beacon pillar
        drawQuad(vc, mat, -hw, 0, hw, hw, 0, hw, hw, h, hw, -hw, h, hw, r, g, b, alpha);
        drawQuad(vc, mat, hw, 0, -hw, -hw, 0, -hw, -hw, h, -hw, hw, h, -hw, r, g, b, alpha);
        drawQuad(vc, mat, -hw, 0, -hw, -hw, 0, hw, -hw, h, hw, -hw, h, -hw, r, g, b, alpha);
        drawQuad(vc, mat, hw, 0, hw, hw, 0, -hw, hw, h, -hw, hw, h, hw, r, g, b, alpha);
        buf.endBatch(BEAM_TYPE);
        ps.popPose();

        // Compact distance actionbar cue when far (never overwrites meltdown countdown!)
        if (mc.player.level().getGameTime() % 40L == 0L) {
            int dist = (int) Math.round(Math.sqrt(mc.player.blockPosition().distSqr(pos)));
            if (dist > 6 && !activeLabelKey.isEmpty() && !PrologueCinematicsClient.isClutterHudHidden()) {
                mc.player.displayClientMessage(
                        Component.translatable("hud.basenexus.waypoint", Component.translatable(activeLabelKey), dist),
                        true);
            }
        }
    }

    private static void drawQuad(VertexConsumer vc, Matrix4f mat,
                                 float x0, float y0, float z0,
                                 float x1, float y1, float z1,
                                 float x2, float y2, float z2,
                                 float x3, float y3, float z3,
                                 float r, float g, float b, int a) {
        int ri = Math.round(r * 255.0F);
        int gi = Math.round(g * 255.0F);
        int bi = Math.round(b * 255.0F);
        vc.addVertex(mat, x0, y0, z0).setColor(ri, gi, bi, a).setUv(0, 0).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0x00F000F0).setNormal(0, 1, 0);
        vc.addVertex(mat, x1, y1, z1).setColor(ri, gi, bi, a).setUv(1, 0).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0x00F000F0).setNormal(0, 1, 0);
        vc.addVertex(mat, x2, y2, z2).setColor(ri, gi, bi, a).setUv(1, 1).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0x00F000F0).setNormal(0, 1, 0);
        vc.addVertex(mat, x3, y3, z3).setColor(ri, gi, bi, a).setUv(0, 1).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0x00F000F0).setNormal(0, 1, 0);
    }
}
