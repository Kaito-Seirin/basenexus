package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.Input;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Клиентский обработчик режима Overwatch Drone Operator (#6):
 * - Тактическая камера дрона (через RtsCameraMixin).
 * - Управление полётом дрона с клавиатуры без сдвига персонажа.
 * - Способности: [1] Прожектор, [2] Сброс 1 предмета на парашюте, [3] Ультразвук, [4] 3D-Пинг.
 * - Рендер 3D-пингов для всех союзников.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class OverwatchClientHandler {
    public record WorldPing(BlockPos pos, int kind, String author, long expiresAtTick) {}

    private static boolean active = false;
    private static int droneEntityId = -1;
    private static BlockPos corePos = BlockPos.ZERO;
    private static BlockPos tablePos = BlockPos.ZERO;
    private static int spotlightCd = 0;
    private static int dropCd = 0;
    private static int pulseCd = 0;
    private static int selectedPingKind = 0; // 0=Threat, 1=Supply, 2=Target

    private static final List<WorldPing> ACTIVE_PINGS = new ArrayList<>();

    private OverwatchClientHandler() {}

    public static boolean isActive() {
        return active;
    }

    @Nullable
    public static Entity getActiveDrone(Minecraft mc) {
        if (!active || mc.level == null) return null;
        Entity e = mc.level.getEntity(droneEntityId);
        return (e instanceof NexusDroneEntity && e.isAlive()) ? e : null;
    }

    public static void handleSync(NexusPackets.OverwatchSyncPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        active = payload.active();
        droneEntityId = payload.droneEntityId();
        corePos = payload.corePos();
        tablePos = payload.tablePos();
        spotlightCd = payload.spotlightCd();
        dropCd = payload.dropCd();
        pulseCd = payload.pulseCd();
        if (active && mc.screen instanceof TacticalTableScreen) {
            mc.setScreen(null);
        }
    }

    public static void handleWorldPing(NexusPackets.WorldPingSyncPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long exp = mc.level.getGameTime() + Math.max(40, payload.durationTicks());
        ACTIVE_PINGS.add(new WorldPing(payload.pos(), payload.kind(), payload.author(), exp));
        if (ACTIVE_PINGS.size() > 24) {
            ACTIVE_PINGS.remove(0);
        }
    }

    public static void exitOverwatch() {
        if (!active) return;
        int id = droneEntityId;
        active = false;
        droneEntityId = -1;
        PacketDistributor.sendToServer(new NexusPackets.OverwatchActionPayload(id, 0, BlockPos.ZERO, 0));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        active = false;
        droneEntityId = -1;
        ACTIVE_PINGS.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        long now = mc.level.getGameTime();
        Iterator<WorldPing> it = ACTIVE_PINGS.iterator();
        while (it.hasNext()) {
            if (now > it.next().expiresAtTick()) {
                it.remove();
            }
        }

        if (!active) return;
        if (spotlightCd > 0) spotlightCd--;
        if (dropCd > 0) dropCd--;
        if (pulseCd > 0) pulseCd--;

        if (mc.player == null || !mc.player.isAlive()) {
            exitOverwatch();
            return;
        }
        Entity drone = getActiveDrone(mc);
        if (drone == null) {
            exitOverwatch();
            return;
        }

        float fwd = 0.0F;
        float strafe = 0.0F;
        float vert = 0.0F;
        if (mc.screen == null) {
            if (mc.options.keyUp.isDown()) fwd += 1.0F;
            if (mc.options.keyDown.isDown()) fwd -= 1.0F;
            if (mc.options.keyLeft.isDown()) strafe -= 1.0F;
            if (mc.options.keyRight.isDown()) strafe += 1.0F;
            if (mc.options.keyJump.isDown()) vert += 1.0F;
            if (mc.options.keyShift.isDown()) vert -= 1.0F;
        }
        PacketDistributor.sendToServer(new NexusPackets.OverwatchControlPayload(
                droneEntityId, fwd, strafe, vert, mc.player.getYRot(), mc.player.getXRot()
        ));
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent e) {
        if (!active) return;
        Input in = e.getInput();
        in.forwardImpulse = 0.0F;
        in.leftImpulse = 0.0F;
        in.up = false;
        in.down = false;
        in.left = false;
        in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent e) {
        if (active) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key e) {
        if (!active || e.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null) return;
        Entity drone = getActiveDrone(mc);
        if (drone == null) return;

        int key = e.getKey();
        if (key == GLFW.GLFW_KEY_Z || key == GLFW.GLFW_KEY_ESCAPE) {
            exitOverwatch();
            return;
        }
        if (key == GLFW.GLFW_KEY_R) {
            selectedPingKind = (selectedPingKind + 1) % 3;
            return;
        }

        BlockPos target = raycastFromDrone(mc, drone, 96.0D);
        if (key == GLFW.GLFW_KEY_1) {
            PacketDistributor.sendToServer(new NexusPackets.OverwatchActionPayload(droneEntityId, 1, target, 0));
            if (spotlightCd <= 0) spotlightCd = 60;
        } else if (key == GLFW.GLFW_KEY_2) {
            PacketDistributor.sendToServer(new NexusPackets.OverwatchActionPayload(droneEntityId, 2, target, 0));
            if (dropCd <= 0) dropCd = 200;
        } else if (key == GLFW.GLFW_KEY_3) {
            PacketDistributor.sendToServer(new NexusPackets.OverwatchActionPayload(droneEntityId, 3, drone.blockPosition(), 0));
            if (pulseCd <= 0) pulseCd = 160;
        } else if (key == GLFW.GLFW_KEY_4) {
            PacketDistributor.sendToServer(new NexusPackets.OverwatchActionPayload(droneEntityId, 4, target, selectedPingKind));
        }
    }

    private static BlockPos raycastFromDrone(Minecraft mc, Entity drone, double maxDist) {
        Vec3 start = drone.position().add(0.0D, 0.2D, 0.0D);
        float yaw = mc.player != null ? mc.player.getYRot() : drone.getYRot();
        float pitch = mc.player != null ? mc.player.getXRot() : drone.getXRot();
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 end = start.add(look.scale(maxDist));
        BlockHitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, drone));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getBlockPos();
        }
        return BlockPos.containing(start.add(look.scale(32.0D)));
    }

    @SubscribeEvent
    public static void onRenderHud(RenderGuiLayerEvent.Post e) {
        if (!active || !e.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        Minecraft mc = Minecraft.getInstance();
        Entity drone = getActiveDrone(mc);
        if (drone == null) return;

        GuiGraphics g = e.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        // Tactical reticle
        int cx = sw / 2;
        int cy = sh / 2;
        g.fill(cx - 8, cy, cx - 3, cy + 1, 0xCC00E5FF);
        g.fill(cx + 4, cy, cx + 9, cy + 1, 0xCC00E5FF);
        g.fill(cx, cy - 8, cx + 1, cy - 3, 0xCC00E5FF);
        g.fill(cx, cy + 4, cx + 1, cy + 9, 0xCC00E5FF);

        // Top telemetry bar
        String header = String.format("§b[OVERWATCH] §fX:%d Y:%d Z:%d",
                Mth.floor(drone.getX()), Mth.floor(drone.getY()), Mth.floor(drone.getZ()));
        g.fill(cx - 120, 6, cx + 120, 22, 0xAA081018);
        g.renderOutline(cx - 120, 6, 240, 16, 0xFF00E5FF);
        g.drawCenteredString(mc.font, Component.literal(header), cx, 10, 0xFFFFFF);

        // Bottom ability bar
        Component pingName = Component.translatable(switch (selectedPingKind) {
            case 1 -> "hud.basenexus.overwatch.ping.supply";
            case 2 -> "hud.basenexus.overwatch.ping.target";
            default -> "hud.basenexus.overwatch.ping.threat";
        });
        Component cd1 = spotlightCd > 0
                ? Component.translatable("hud.basenexus.overwatch.cd", (spotlightCd + 19) / 20)
                : Component.translatable("hud.basenexus.overwatch.ready");
        Component cd2 = dropCd > 0
                ? Component.translatable("hud.basenexus.overwatch.cd", (dropCd + 19) / 20)
                : Component.translatable("hud.basenexus.overwatch.ready");
        Component cd3 = pulseCd > 0
                ? Component.translatable("hud.basenexus.overwatch.cd", (pulseCd + 19) / 20)
                : Component.translatable("hud.basenexus.overwatch.ready");

        Component bar = Component.translatable("hud.basenexus.overwatch.bar", cd1, cd2, cd3, pingName);
        int bw = Math.min(sw - 16, mc.font.width(bar) + 16);
        g.fill(cx - bw / 2, sh - 28, cx + bw / 2, sh - 10, 0xBB081018);
        g.renderOutline(cx - bw / 2, sh - 28, bw, 18, 0xFF00E5FF);
        g.drawCenteredString(mc.font, bar, cx, sh - 23, 0xFFFFFF);
    }

    @SubscribeEvent
    public static void onRenderWorldPings(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (ACTIVE_PINGS.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Camera cam = e.getCamera();
        Vec3 camPos = cam.getPosition();
        PoseStack ps = e.getPoseStack();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buf.getBuffer(RenderType.lines());

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);

        for (WorldPing ping : ACTIVE_PINGS) {
            float r = ping.kind() == 0 ? 1.0F : (ping.kind() == 1 ? 0.2F : 0.1F);
            float g = ping.kind() == 0 ? 0.2F : (ping.kind() == 1 ? 1.0F : 0.9F);
            float b = ping.kind() == 0 ? 0.2F : (ping.kind() == 1 ? 0.3F : 1.0F);
            BlockPos p = ping.pos();
            AABB box = new AABB(p).inflate(0.15D);
            LevelRenderer.renderLineBox(ps, lines, box, r, g, b, 0.95F);
            // Vertical beacon column
            AABB beam = new AABB(p.getX() + 0.42, p.getY(), p.getZ() + 0.42,
                    p.getX() + 0.58, p.getY() + 28.0, p.getZ() + 0.58);
            LevelRenderer.renderLineBox(ps, lines, beam, r, g, b, 0.65F);
        }

        ps.popPose();
        RenderSystem.disableDepthTest();
        buf.endBatch(RenderType.lines());
        RenderSystem.enableDepthTest();
    }
}
