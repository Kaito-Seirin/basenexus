package com.basenexus.mixin;

import com.basenexus.client.RtsBuilderCameraHandler;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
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
    private boolean detached;

    @Inject(method = "setup", at = @At("TAIL"))
    private void basenexus$rtsCameraSetup(BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (!RtsBuilderCameraHandler.isRtsActive() || entity == null) {
            return;
        }
        float zoom = RtsBuilderCameraHandler.getZoom();
        float yaw = RtsBuilderCameraHandler.getYaw();
        float pitch = RtsBuilderCameraHandler.RTS_PITCH;

        double radYaw = Math.toRadians(yaw);
        double radPitch = Math.toRadians(pitch);

        double baseX = entity.getX() + RtsBuilderCameraHandler.getPanX();
        double baseY = entity.getY() + 1.0D;
        double baseZ = entity.getZ() + RtsBuilderCameraHandler.getPanZ();

        double horiz = Math.cos(radPitch) * zoom;
        double vert = Math.sin(radPitch) * zoom;

        double camX = baseX + Math.sin(radYaw) * horiz;
        double camY = baseY + vert;
        double camZ = baseZ - Math.cos(radYaw) * horiz;

        this.detached = true;
        this.setPosition(camX, camY, camZ);
        this.setRotation(yaw, pitch);
    }
}
