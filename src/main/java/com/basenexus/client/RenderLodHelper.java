package com.basenexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class RenderLodHelper {
    public static final double FULL_DETAIL_DIST_SQ = 24.0D * 24.0D;
    public static final double MEDIUM_DETAIL_DIST_SQ = 64.0D * 64.0D;
    public static final double MAX_RENDER_DIST_SQ = 96.0D * 96.0D;

    private RenderLodHelper() {}

    public static double cameraDistSq(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null || mc.gameRenderer.getMainCamera() == null) return 0.0D;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        double dx = (pos.getX() + 0.5D) - cam.x;
        double dy = (pos.getY() + 0.5D) - cam.y;
        double dz = (pos.getZ() + 0.5D) - cam.z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * 0 = Full detail (0-24 blocks)
     * 1 = Medium detail (24-64 blocks: hide decorative bones & particles)
     * 2 = Low detail (64-96 blocks: skip glowmask & animations/holograms)
     * 3 = Far (>96 blocks: minimal/culled)
     */
    public static int getLodTier(BlockPos pos) {
        double dSq = cameraDistSq(pos);
        if (dSq <= FULL_DETAIL_DIST_SQ) return 0;
        if (dSq <= MEDIUM_DETAIL_DIST_SQ) return 1;
        if (dSq <= MAX_RENDER_DIST_SQ) return 2;
        return 3;
    }
}
