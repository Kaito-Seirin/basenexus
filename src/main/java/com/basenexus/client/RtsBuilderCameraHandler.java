package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Полноценная RTS-камера строителя (в связке с RtsCameraMixin).
 * - Подъём высоко над базой, свободное панорамирование WASD, поворот Q/E, зум колёсиком.
 * - Блокирует случайное открытие инвентаря и меню сторонних модов в режиме строителя.
 * - Мультиплеер-безопасно: каждый игрок входит независимо.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class RtsBuilderCameraHandler {
    public static final float RTS_PITCH = 56.0F;

    private static boolean rtsActive = false;
    private static float zoom = 26.0F;
    private static float yaw = 0.0F;
    private static double panX = 0.0D;
    private static double panZ = 0.0D;

    private RtsBuilderCameraHandler() {}

    public static boolean isRtsActive() { return rtsActive; }
    public static float getZoom() { return zoom; }
    public static float getYaw() { return yaw; }
    public static double getPanX() { return panX; }
    public static double getPanZ() { return panZ; }

    public static void toggle(Minecraft mc) {
        rtsActive = !rtsActive;
        if (mc.player != null) {
            if (rtsActive) {
                yaw = mc.player.getYRot();
                panX = 0.0D;
                panZ = 0.0D;
                zoom = 26.0F;
                mc.player.displayClientMessage(Component.literal(
                        "§b[RTS-Режим]: §aВКЛ §7| §fWASD — обзор | Q/E — поворот | Колёсико — зум | ESC — выход"
                ), true);
            } else {
                mc.player.displayClientMessage(Component.literal("§7[RTS-Режим]: ВЫКЛ"), true);
            }
        }
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!rtsActive) return;
        event.setPitch(RTS_PITCH);
        event.setYaw(yaw);
        event.setRoll(0.0F);
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!rtsActive) return;
        zoom = Mth.clamp(zoom - (float) event.getScrollDeltaY() * 2.5F, 12.0F, 56.0F);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        // Shield player from accidental inventory/modded GUI popups while piloting RTS camera
        if (rtsActive && event.getNewScreen() != null) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!rtsActive || mc.player == null) return;

        long win = mc.getWindow().getWindow();
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS) {
            rtsActive = false;
            mc.player.displayClientMessage(Component.literal("§7[RTS-Режим]: ВЫКЛ"), true);
            return;
        }
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_Q) == GLFW.GLFW_PRESS) yaw -= 2.5F;
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_E) == GLFW.GLFW_PRESS) yaw += 2.5F;

        double panSpeed = 0.65D * (zoom / 24.0D);
        double rad = Math.toRadians(yaw);
        double forwardX = -Math.sin(rad);
        double forwardZ = Math.cos(rad);
        double rightX = Math.cos(rad);
        double rightZ = Math.sin(rad);

        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_W) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_UP) == GLFW.GLFW_PRESS) {
            panX += forwardX * panSpeed;
            panZ += forwardZ * panSpeed;
        }
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_S) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_DOWN) == GLFW.GLFW_PRESS) {
            panX -= forwardX * panSpeed;
            panZ -= forwardZ * panSpeed;
        }
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_D) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT) == GLFW.GLFW_PRESS) {
            panX += rightX * panSpeed;
            panZ += rightZ * panSpeed;
        }
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_A) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT) == GLFW.GLFW_PRESS) {
            panX -= rightX * panSpeed;
            panZ -= rightZ * panSpeed;
        }

        panX = Mth.clamp(panX, -64.0D, 64.0D);
        panZ = Mth.clamp(panZ, -64.0D, 64.0D);

        if (mc.player.tickCount % 15 == 0) {
            mc.player.displayClientMessage(Component.literal(
                    "§b[RTS] §fЗум: §e" + Math.round(zoom) + "м §7| §fСмещ: §e" + Math.round(panX) + "," + Math.round(panZ)
                            + " §7| §fWASD/QE/ESC"
            ), true);
        }
    }
}
