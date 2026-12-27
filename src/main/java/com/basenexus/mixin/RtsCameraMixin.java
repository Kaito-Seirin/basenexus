package com.basenexus.mixin;

import com.basenexus.client.OverwatchClientHandler;
import com.basenexus.client.RtsBuilderCameraHandler;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Поднимает камеру высоко над базой в режиме строителя RTS (аналог вида сверху в Reign of Nether RTS).
 * Чистый клиентский Mixin: безопасен для мультиплеера (у каждого игрока своя камера).
 */
@Mixin(Camera.class)
public abstract class RtsCameraMixin {
    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    public abstract Vec3 getPosition();

    @Shadow
    private boolean detached;

    @Inject(method = "setup", at = @At("TAIL"))
    private void basenexus$rtsCameraSetup(BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (OverwatchClientHandler.isActive() && entity != null) {
            Entity drone = OverwatchClientHandler.getActiveDrone(Minecraft.getInstance());
            if (drone != null) {
                double dx = Mth.lerp(partialTick, drone.xo, drone.getX());
                double dy = Mth.lerp(partialTick, drone.yo, drone.getY()) + 0.25D;
                double dz = Mth.lerp(partialTick, drone.zo, drone.getZ());
                this.detached = true;
                this.setPosition(dx, dy, dz);
                this.setRotation(entity.getYRot(), entity.getXRot());
                return;
            }
        }
        float blend = RtsBuilderCameraHandler.getCameraBlend(partialTick);
        if (blend <= 0.001F || entity == null) {
            return;
        }
        float zoom = RtsBuilderCameraHandler.getInterpolatedZoom(partialTick);
        float yaw = RtsBuilderCameraHandler.getInterpolatedYaw(partialTick);
        float pitch = RtsBuilderCameraHandler.RTS_PITCH;

        double radYaw = Math.toRadians(yaw);
        double radPitch = Math.toRadians(pitch);

        double ex = Mth.lerp(partialTick, entity.xo, entity.getX());
        double ey = Mth.lerp(partialTick, entity.yo, entity.getY());
        double ez = Mth.lerp(partialTick, entity.zo, entity.getZ());

        double baseX = ex + RtsBuilderCameraHandler.getInterpolatedPanX(partialTick);
        double baseY = ey + 1.0D;
        double baseZ = ez + RtsBuilderCameraHandler.getInterpolatedPanZ(partialTick);

        double horiz = Math.cos(radPitch) * zoom;
        double vert = Math.sin(radPitch) * zoom;

        double camX = baseX + Math.sin(radYaw) * horiz;
        double camY = baseY + vert;
        double camZ = baseZ - Math.cos(radYaw) * horiz;

        Vec3 basePos = this.getPosition();
        this.detached = true;
        this.setPosition(
                Mth.lerp(blend, basePos.x, camX),
                Mth.lerp(blend, basePos.y, camY),
                Mth.lerp(blend, basePos.z, camZ)
        );
    }
}
