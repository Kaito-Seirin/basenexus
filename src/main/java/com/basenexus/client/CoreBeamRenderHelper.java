package com.basenexus.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Renders thin, emissive stabilizer energy beams as two crossed perpendicular quads
 * with an additive, depthWrite=false RenderType so beams stay visible from every angle
 * and never exhibit dark X-seams at their intersection.
 */
public final class CoreBeamRenderHelper {
    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final RenderType BEAM_TYPE = BeamRenderTypes.create(WHITE_TEX);

    // Inner bright core & outer soft halo widths / base alphas
    public static final float INNER_HALF_WIDTH = 0.020F;
    public static final float INNER_ALPHA = 0.88F;
    public static final float OUTER_HALF_WIDTH = 0.044F;
    public static final float OUTER_ALPHA = 0.26F;

    private static final int FULL_BRIGHT = 0x00F000F0;

    // Crystal center Y (in block units, relative to core base) for T0..T5 (T0: v4, T1..T5: v5.2 beam_coords.json).
    private static final float[] CRYSTAL_BASE_Y = new float[]{
            1.10F,          // T0 (v4: 17.6 px)
            25.0F / 16.0F,  // T1 (v5.2: 25.0 px)
            32.0F / 16.0F,  // T2 (v5.2: 32.0 px)
            40.0F / 16.0F,  // T3 (v5.2: 40.0 px)
            49.0F / 16.0F,  // T4 (v5.2: 49.0 px)
            61.0F / 16.0F   // T5 (v5.2: 61.0 px)
    };

    // T0 (v4): exact beam_tips from base_core_t0.geo.json & infected_core_t0.geo.json ([±3.545, 9.94, ±3.545] px)
    private static final float T0_STAB_XZ = 0.221562F;
    private static final float T0_STAB_Y = 0.62125F;
    private static final float[][] EMITTERS_T0 = new float[][]{
            {-T0_STAB_XZ, T0_STAB_Y, -T0_STAB_XZ},
            {-T0_STAB_XZ, T0_STAB_Y,  T0_STAB_XZ},
            { T0_STAB_XZ, T0_STAB_Y, -T0_STAB_XZ},
            { T0_STAB_XZ, T0_STAB_Y,  T0_STAB_XZ}
    };

    // T1..T2 (v5.2): 4 corner stabilizer emitter tips (from beam_coords.json base_core_t1..t2)
    private static final float[][] EMITTERS_T1 = corners(12.839F / 16.0F, 13.35F / 16.0F);
    private static final float[][] EMITTERS_T2 = corners(13.821F / 16.0F, 17.711F / 16.0F);

    // T3..T4 (v5.2): 4 upper + 4 lower corner stabilizer emitter tips (from beam_coords.json base_core_t3..t4)
    private static final float[][] EMITTERS_T3 = new float[][]{
            {-14.957F / 16.0F, 23.191F / 16.0F, -14.957F / 16.0F},
            {-16.16F / 16.0F,  17.151F / 16.0F, -16.16F / 16.0F},
            { 14.957F / 16.0F, 23.191F / 16.0F, -14.957F / 16.0F},
            { 16.16F / 16.0F,  17.151F / 16.0F, -16.16F / 16.0F},
            { 14.957F / 16.0F, 23.191F / 16.0F,  14.957F / 16.0F},
            { 16.16F / 16.0F,  17.151F / 16.0F,  16.16F / 16.0F},
            {-14.957F / 16.0F, 23.191F / 16.0F,  14.957F / 16.0F},
            {-16.16F / 16.0F,  17.151F / 16.0F,  16.16F / 16.0F}
    };
    private static final float[][] EMITTERS_T4 = new float[][]{
            {-16.229F / 16.0F, 28.967F / 16.0F, -16.229F / 16.0F},
            {-17.431F / 16.0F, 21.216F / 16.0F, -17.431F / 16.0F},
            { 16.229F / 16.0F, 28.967F / 16.0F, -16.229F / 16.0F},
            { 17.431F / 16.0F, 21.216F / 16.0F, -17.431F / 16.0F},
            { 16.229F / 16.0F, 28.967F / 16.0F,  16.229F / 16.0F},
            { 17.431F / 16.0F, 21.216F / 16.0F,  17.431F / 16.0F},
            {-16.229F / 16.0F, 28.967F / 16.0F,  16.229F / 16.0F},
            {-17.431F / 16.0F, 21.216F / 16.0F,  17.431F / 16.0F}
    };

    // T5 (v5.2): 4 corner stabilizer emitter tips + 4 cardinal outer pylons (from beam_coords.json base_core_t5)
    private static final float[][] EMITTERS_T5 = new float[][]{
            {-22.148F / 16.0F, 36.582F / 16.0F, -22.148F / 16.0F},
            { 22.148F / 16.0F, 36.582F / 16.0F, -22.148F / 16.0F},
            { 22.148F / 16.0F, 36.582F / 16.0F,  22.148F / 16.0F},
            {-22.148F / 16.0F, 36.582F / 16.0F,  22.148F / 16.0F},
            { 21.009F / 16.0F, 37.478F / 16.0F,   0.0F},
            {-21.009F / 16.0F, 37.478F / 16.0F,   0.0F},
            {  0.0F,           37.478F / 16.0F,  21.009F / 16.0F},
            {  0.0F,           37.478F / 16.0F, -21.009F / 16.0F}
    };

    // T4 & T5 (v5.2): 4 thin tether beams connecting upper apex emitter tips to ring_apex crown
    private static final float[][] APEX_TETHER_TIPS_T4 = new float[][]{
            {-8.966F / 16.0F, 66.5F / 16.0F, -8.966F / 16.0F},
            { 8.966F / 16.0F, 66.5F / 16.0F, -8.966F / 16.0F},
            { 8.966F / 16.0F, 66.5F / 16.0F,  8.966F / 16.0F},
            {-8.966F / 16.0F, 66.5F / 16.0F,  8.966F / 16.0F}
    };
    private static final float[][] APEX_TETHER_TARGETS_T4 = new float[][]{
            {-8.45F / 16.0F, 66.5F / 16.0F, -8.45F / 16.0F},
            { 8.45F / 16.0F, 66.5F / 16.0F, -8.45F / 16.0F},
            { 8.45F / 16.0F, 66.5F / 16.0F,  8.45F / 16.0F},
            {-8.45F / 16.0F, 66.5F / 16.0F,  8.45F / 16.0F}
    };
    private static final float[][] APEX_TETHER_TIPS_T5 = new float[][]{
            {-11.37F / 16.0F, 83.0F / 16.0F, -11.37F / 16.0F},
            { 11.37F / 16.0F, 83.0F / 16.0F, -11.37F / 16.0F},
            { 11.37F / 16.0F, 83.0F / 16.0F,  11.37F / 16.0F},
            {-11.37F / 16.0F, 83.0F / 16.0F,  11.37F / 16.0F}
    };
    private static final float[][] APEX_TETHER_TARGETS_T5 = new float[][]{
            {-10.713F / 16.0F, 83.0F / 16.0F, -10.713F / 16.0F},
            { 10.713F / 16.0F, 83.0F / 16.0F, -10.713F / 16.0F},
            { 10.713F / 16.0F, 83.0F / 16.0F,  10.713F / 16.0F},
            {-10.713F / 16.0F, 83.0F / 16.0F,  10.713F / 16.0F}
    };

    private static final float TETHER_INNER_HALF_WIDTH = 0.007F;
    private static final float TETHER_OUTER_HALF_WIDTH = 0.016F;

    private static final float[][][] EMITTERS_BY_TIER = new float[][][]{
            EMITTERS_T0,
            EMITTERS_T1,
            EMITTERS_T2,
            EMITTERS_T3,
            EMITTERS_T4,
            EMITTERS_T5
    };

    private CoreBeamRenderHelper() {}

    private static float[][] corners(float xz, float y) {
        return new float[][]{
                {-xz, y, -xz},
                {-xz, y,  xz},
                { xz, y, -xz},
                { xz, y,  xz}
        };
    }

    public static float getCrystalBaseY(int tier) {
        return CRYSTAL_BASE_Y[Mth.clamp(tier, 0, CRYSTAL_BASE_Y.length - 1)];
    }

    /**
     * Draws stabilizer beams converging on the core crystal center (0, getCrystalBaseY(tier) + crystalYOffset, 0).
     * Expects {@code poseStack} to already be centered horizontally on the core block (0.5, baseY, 0.5).
     */
    public static void drawStabilizerBeams(PoseStack poseStack, MultiBufferSource bufferSource,
                                             int tier, float crystalYOffset,
                                             float r, float g, float b, float alpha, float timeTicks) {
        if (alpha <= 0.005F) return;
        int clampedTier = Mth.clamp(tier, 0, EMITTERS_BY_TIER.length - 1);
        float[][] emitters = EMITTERS_BY_TIER[clampedTier];
        float targetY = CRYSTAL_BASE_Y[clampedTier] + crystalYOffset;

        float cr = Mth.clamp(r, 0.0F, 1.0F);
        float cg = Mth.clamp(g, 0.0F, 1.0F);
        float cb = Mth.clamp(b, 0.0F, 1.0F);
        float ca = Mth.clamp(alpha, 0.0F, 1.0F);

        // Smooth subtle pulse without geometric vertex jitter
        float pulse = 0.88F + 0.12F * (float) Math.sin(timeTicks * 0.22F);
        float outerScale = clampedTier >= 4 ? 1.35F : (clampedTier >= 1 ? 1.15F : 1.0F);
        float innerW = INNER_HALF_WIDTH * (clampedTier >= 4 ? 1.25F : 1.0F);
        float outerW = OUTER_HALF_WIDTH * outerScale;

        // Slightly brighten inner core toward white for crisp plasma contrast
        float coreR = Mth.lerp(0.35F, cr, 1.0F);
        float coreG = Mth.lerp(0.35F, cg, 1.0F);
        float coreB = Mth.lerp(0.35F, cb, 1.0F);

        float outerA = OUTER_ALPHA * ca * pulse;
        float innerA = INNER_ALPHA * ca * pulse;

        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(BEAM_TYPE);

        for (float[] e : emitters) {
            // Soft outer halo first, then bright inner rod
            emitCrossedBeam(vc, pose, e[0], e[1], e[2], 0.0F, targetY, 0.0F,
                    outerW, cr, cg, cb, outerA);
            emitCrossedBeam(vc, pose, e[0], e[1], e[2], 0.0F, targetY, 0.0F,
                    innerW, coreR, coreG, coreB, innerA);
        }

        if (clampedTier >= 4) {
            drawApexTethers(poseStack, bufferSource, clampedTier, cr, cg, cb, ca * pulse);
        }
    }

    /**
     * Draws the 4 thin tether beams connecting apex_tether_tips to apex_tether_targets on the T4/T5 ring_apex crown.
     */
    public static void drawApexTethers(PoseStack poseStack, MultiBufferSource bufferSource,
                                       int tier, float r, float g, float b, float alpha) {
        if (alpha <= 0.005F) return;
        float[][] tips;
        float[][] targets;
        if (tier == 4) {
            tips = APEX_TETHER_TIPS_T4;
            targets = APEX_TETHER_TARGETS_T4;
        } else if (tier >= 5) {
            tips = APEX_TETHER_TIPS_T5;
            targets = APEX_TETHER_TARGETS_T5;
        } else {
            return;
        }

        for (int i = 0; i < tips.length; i++) {
            float[] s = tips[i];
            float[] t = targets[i];
            drawBeam(poseStack, bufferSource,
                    s[0], s[1], s[2],
                    t[0], t[1], t[2],
                    r, g, b, alpha,
                    TETHER_OUTER_HALF_WIDTH, TETHER_INNER_HALF_WIDTH);
        }
    }

    /**
     * Draws a single energy beam between (x0, y0, z0) and (x1, y1, z1) with an outer halo and inner core.
     */
    public static void drawBeam(PoseStack poseStack, MultiBufferSource bufferSource,
                                float x0, float y0, float z0,
                                float x1, float y1, float z1,
                                float r, float g, float b, float alpha) {
        drawBeam(poseStack, bufferSource, x0, y0, z0, x1, y1, z1, r, g, b, alpha,
                OUTER_HALF_WIDTH, INNER_HALF_WIDTH);
    }

    /**
     * Draws a single energy beam with explicit outer halo and inner core half-widths (depthWrite = false).
     */
    public static void drawBeam(PoseStack poseStack, MultiBufferSource bufferSource,
                                float x0, float y0, float z0,
                                float x1, float y1, float z1,
                                float r, float g, float b, float alpha,
                                float outerHalfWidth, float innerHalfWidth) {
        if (alpha <= 0.005F) return;
        float cr = Mth.clamp(r, 0.0F, 1.0F);
        float cg = Mth.clamp(g, 0.0F, 1.0F);
        float cb = Mth.clamp(b, 0.0F, 1.0F);
        float ca = Mth.clamp(alpha, 0.0F, 1.0F);

        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(BEAM_TYPE);

        emitCrossedBeam(vc, pose, x0, y0, z0, x1, y1, z1,
                outerHalfWidth, cr, cg, cb, OUTER_ALPHA * ca);
        emitCrossedBeam(vc, pose, x0, y0, z0, x1, y1, z1,
                innerHalfWidth,
                Mth.lerp(0.35F, cr, 1.0F),
                Mth.lerp(0.35F, cg, 1.0F),
                Mth.lerp(0.35F, cb, 1.0F),
                INNER_ALPHA * ca);
    }

    /**
     * Emits two strictly orthogonal quads along the segment (x0,y0,z0) -> (x1,y1,z1).
     */
    private static void emitCrossedBeam(VertexConsumer vc, PoseStack.Pose pose,
                                        float x0, float y0, float z0,
                                        float x1, float y1, float z1,
                                        float halfW, float r, float g, float b, float a) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0e-4F) return;

        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;

        // Pick a reference vector not nearly collinear with beam direction
        float refX = 0.0F, refY = 1.0F, refZ = 0.0F;
        if (Math.abs(ny) > 0.90F) {
            refX = 1.0F;
            refY = 0.0F;
            refZ = 0.0F;
        }

        // First perpendicular axis: u = normalize(dir x ref)
        float ux = ny * refZ - nz * refY;
        float uy = nz * refX - nx * refZ;
        float uz = nx * refY - ny * refX;
        float uLen = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (uLen < 1.0e-4F) return;
        ux /= uLen;
        uy /= uLen;
        uz /= uLen;

        // Second perpendicular axis: v = dir x u (already unit length)
        float vx = ny * uz - nz * uy;
        float vy = nz * ux - nx * uz;
        float vz = nx * uy - ny * ux;

        emitRibbonQuad(vc, pose, x0, y0, z0, x1, y1, z1, ux * halfW, uy * halfW, uz * halfW, vx, vy, vz, r, g, b, a);
        emitRibbonQuad(vc, pose, x0, y0, z0, x1, y1, z1, vx * halfW, vy * halfW, vz * halfW, ux, uy, uz, r, g, b, a);
    }

    private static void emitRibbonQuad(VertexConsumer vc, PoseStack.Pose pose,
                                       float x0, float y0, float z0,
                                       float x1, float y1, float z1,
                                       float ox, float oy, float oz,
                                       float normX, float normY, float normZ,
                                       float r, float g, float b, float a) {
        vc.addVertex(pose.pose(), x0 - ox, y0 - oy, z0 - oz)
                .setColor(r, g, b, a).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT)
                .setNormal(pose, normX, normY, normZ);
        vc.addVertex(pose.pose(), x0 + ox, y0 + oy, z0 + oz)
                .setColor(r, g, b, a).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT)
                .setNormal(pose, normX, normY, normZ);
        vc.addVertex(pose.pose(), x1 + ox, y1 + oy, z1 + oz)
                .setColor(r, g, b, a).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT)
                .setNormal(pose, normX, normY, normZ);
        vc.addVertex(pose.pose(), x1 - ox, y1 - oy, z1 - oz)
                .setColor(r, g, b, a).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT)
                .setNormal(pose, normX, normY, normZ);
    }

    private static final class BeamRenderTypes extends RenderStateShard {
        private BeamRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType create(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(NO_LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false);
            return RenderType.create("basenexus_core_beam",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    1024, false, true, state);
        }
    }
}
