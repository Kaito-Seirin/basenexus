package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.RtsBlueprints;
import com.basenexus.item.RtsBuilderToolItem;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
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
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Полноценная RTS-камера строителя в стиле Reign of Nether (в связке с RtsCameraMixin и RtsBuilderScreen).
 * - Полная блокировка персонажа, руки и ванильного HUD.
 * - Матричный screen-space raycast от курсора мыши.
 * - 3D-предпросмотр призрачных блоков и контуров очереди дронов.
 * - Плавная интерполяция камеры по partialTick.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class RtsBuilderCameraHandler {
    public enum Phase {
        OFF,
        ENTERING,
        ACTIVE,
        EXITING
    }

    public static final float RTS_PITCH = 56.0F;
    private static final float TRANSITION_DURATION_TICKS = 6.5F; // ~0.325s @ 20 TPS

    private static final Set<ResourceLocation> HIDDEN_HUD_LAYERS = Set.of(
            VanillaGuiLayers.CROSSHAIR,
            VanillaGuiLayers.HOTBAR,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.EXPERIENCE_LEVEL,
            VanillaGuiLayers.SELECTED_ITEM_NAME
    );

    private static final RandomSource GHOST_RANDOM = RandomSource.create(42L);
    private static final ResourceLocation SUPPORT_ZONE_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/support_zone_ring.png");
    private static final RenderType SUPPORT_ZONE_TYPE = ZoneOverlayRenderTypes.createZoneType(SUPPORT_ZONE_TEX);

    private static Phase phase = Phase.OFF;
    private static float transitionTicks = 0.0F;
    private static float prevTransitionTicks = 0.0F;
    private static float zoom = 26.0F;
    private static float prevZoom = 26.0F;
    private static float yaw = 0.0F;
    private static float prevYaw = 0.0F;
    private static double panX = 0.0D;
    private static double prevPanX = 0.0D;
    private static double panZ = 0.0D;
    private static double prevPanZ = 0.0D;

    @Nullable
    private static BlockPos activeCorePos = null;
    private static final List<BlockPos> queuedPositions = new ArrayList<>();

    private static final Matrix4f cachedProj = new Matrix4f();
    private static final Matrix4f cachedViewRot = new Matrix4f();
    private static Vec3 cachedCamPos = Vec3.ZERO;
    private static boolean hasCachedMatrices = false;

    private RtsBuilderCameraHandler() {}

    public static boolean isRtsActive() {
        return phase == Phase.ENTERING || phase == Phase.ACTIVE;
    }

    public static Phase getPhase() {
        return phase;
    }

    public static boolean isCameraTransitioning() {
        return phase != Phase.OFF;
    }

    public static float getCameraBlend(float partialTick) {
        return switch (phase) {
            case OFF -> 0.0F;
            case ACTIVE -> 1.0F;
            case ENTERING -> {
                float t = Mth.clamp(Mth.lerp(partialTick, prevTransitionTicks, transitionTicks) / TRANSITION_DURATION_TICKS, 0.0F, 1.0F);
                yield easeOutCubic(t);
            }
            case EXITING -> {
                float t = Mth.clamp(Mth.lerp(partialTick, prevTransitionTicks, transitionTicks) / TRANSITION_DURATION_TICKS, 0.0F, 1.0F);
                yield 1.0F - easeOutCubic(t);
            }
        };
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    public static float getZoom() { return zoom; }
    public static float getYaw() { return yaw; }
    public static double getPanX() { return panX; }
    public static double getPanZ() { return panZ; }

    public static float getInterpolatedZoom(float partialTick) {
        return Mth.lerp(partialTick, prevZoom, zoom);
    }

    public static float getInterpolatedYaw(float partialTick) {
        return Mth.lerp(partialTick, prevYaw, yaw);
    }

    public static double getInterpolatedPanX(float partialTick) {
        return Mth.lerp(partialTick, prevPanX, panX);
    }

    public static double getInterpolatedPanZ(float partialTick) {
        return Mth.lerp(partialTick, prevPanZ, panZ);
    }

    @Nullable
    public static BlockPos getActiveCorePos() {
        return activeCorePos;
    }

    public static List<BlockPos> getQueuedPositions() {
        return Collections.unmodifiableList(queuedPositions);
    }

    public static void updateQueuedPositions(BlockPos corePos, List<BlockPos> positions) {
        if (activeCorePos == null || activeCorePos.equals(corePos)) {
            queuedPositions.clear();
            queuedPositions.addAll(positions);
        }
    }

    public static void adjustZoom(double scrollDeltaY) {
        zoom = Mth.clamp(zoom - (float) scrollDeltaY * 2.5F, 12.0F, 56.0F);
    }

    public static void forceReset() {
        phase = Phase.OFF;
        transitionTicks = 0.0F;
        prevTransitionTicks = 0.0F;
        zoom = 26.0F;
        prevZoom = 26.0F;
        yaw = 0.0F;
        prevYaw = 0.0F;
        panX = 0.0D;
        prevPanX = 0.0D;
        panZ = 0.0D;
        prevPanZ = 0.0D;
        queuedPositions.clear();
        activeCorePos = null;
        hasCachedMatrices = false;
        cachedProj.identity();
        cachedViewRot.identity();
        cachedCamPos = Vec3.ZERO;
    }

    public static void exitRts() {
        if (phase == Phase.OFF || phase == Phase.EXITING) return;
        // Player control/HUD/interactions return immediately (isRtsActive() is now false),
        // while the camera smoothly blends back out over ~0.325s.
        phase = Phase.EXITING;
        transitionTicks = 0.0F;
        prevTransitionTicks = 0.0F;
        queuedPositions.clear();
        activeCorePos = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.translatable("message.basenexus.rts.mode_off"), true);
        }
    }

    public static void toggle(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        if (!isRtsActive()) {
            BlockPos corePos = resolveTargetCore(mc);
            activeCorePos = corePos;
            queuedPositions.clear();

            yaw = mc.player.getYRot();
            prevYaw = yaw;
            panX = 0.0D;
            prevPanX = 0.0D;
            panZ = 0.0D;
            prevPanZ = 0.0D;
            zoom = 26.0F;
            prevZoom = zoom;
            transitionTicks = 0.0F;
            prevTransitionTicks = 0.0F;
            phase = Phase.ENTERING;

            mc.setScreen(new RtsBuilderScreen(corePos));
            if (corePos != null) {
                PacketDistributor.sendToServer(new NexusPackets.RtsQueueActionPayload(corePos, 0));
            }
        } else {
            exitRts();
            if (mc.screen instanceof RtsBuilderScreen) {
                mc.setScreen(null);
            }
        }
    }

    @Nullable
    private static BlockPos resolveTargetCore(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        ItemStack main = mc.player.getMainHandItem();
        if (main.getItem() instanceof RtsBuilderToolItem) {
            BlockPos bound = RtsBuilderToolItem.getBoundCorePos(main, mc.level);
            if (bound != null) return bound;
        }
        ItemStack off = mc.player.getOffhandItem();
        if (off.getItem() instanceof RtsBuilderToolItem) {
            BlockPos bound = RtsBuilderToolItem.getBoundCorePos(off, mc.level);
            if (bound != null) return bound;
        }
        // Fallback: nearest ally core within 96 blocks
        BlockPos best = null;
        double bestDistSq = 96.0D * 96.0D;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(mc.level)) {
            if (!core.isOwnerOrAlly(mc.player.getUUID()) && !mc.player.isCreative()) continue;
            double dSq = core.getBlockPos().distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                best = core.getBlockPos().immutable();
            }
        }
        return best;
    }

    /**
     * Точный матричный screen-space raycast из GUI-координат курсора мыши в 3D-мир.
     */
    public static BlockHitResult raycastFromScreen(double guiMouseX, double guiMouseY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !hasCachedMatrices) {
            return BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO);
        }
        Window win = mc.getWindow();
        double guiW = Math.max(1.0D, win.getGuiScaledWidth());
        double guiH = Math.max(1.0D, win.getGuiScaledHeight());
        float ndcX = (float) (2.0D * guiMouseX / guiW - 1.0D);
        float ndcY = (float) (1.0D - 2.0D * guiMouseY / guiH);

        Matrix4f inv = new Matrix4f(cachedProj).mul(cachedViewRot);
        if (Math.abs(inv.determinant()) < 1e-8F) {
            return BlockHitResult.miss(cachedCamPos, Direction.UP, BlockPos.ZERO);
        }
        inv.invert();

        Vector4f nearV = new Vector4f(ndcX, ndcY, -1.0F, 1.0F).mul(inv);
        Vector4f farV = new Vector4f(ndcX, ndcY, 1.0F, 1.0F).mul(inv);
        if (Math.abs(nearV.w) > 1e-6F) nearV.div(nearV.w);
        if (Math.abs(farV.w) > 1e-6F) farV.div(farV.w);

        Vec3 rayOrigin = cachedCamPos.add(nearV.x, nearV.y, nearV.z);
        Vec3 rayFar = cachedCamPos.add(farV.x, farV.y, farV.z);
        Vec3 rayDir = rayFar.subtract(rayOrigin);
        if (rayDir.lengthSqr() < 1e-8D) {
            return BlockHitResult.miss(rayOrigin, Direction.UP, BlockPos.ZERO);
        }
        Vec3 rayEnd = rayOrigin.add(rayDir.normalize().scale(160.0D));
        return mc.level.clip(new ClipContext(rayOrigin, rayEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float pt = (float) event.getPartialTick();
        float blend = getCameraBlend(pt);
        if (blend <= 0.001F) return;
        event.setPitch(Mth.lerp(blend, event.getPitch(), RTS_PITCH));
        event.setYaw(Mth.rotLerp(blend, event.getYaw(), getInterpolatedYaw(pt)));
        event.setRoll(Mth.lerp(blend, event.getRoll(), 0.0F));
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!isRtsActive()) return;
        adjustZoom(event.getScrollDeltaY());
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (isRtsActive()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!isRtsActive()) return;
        if (HIDDEN_HUD_LAYERS.contains(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        if (phase == Phase.OFF || event.getNewScreen() == null) return;
        Screen screen = event.getNewScreen();
        if (screen instanceof DeathScreen || screen instanceof DisconnectedScreen) {
            forceReset();
            return;
        }
        if (!isRtsActive()) return;
        if (screen instanceof RtsBuilderScreen
                || screen instanceof PauseScreen
                || screen instanceof ChatScreen) {
            return;
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        forceReset();
    }

    @SubscribeEvent
    public static void onClientRespawn(ClientPlayerNetworkEvent.Clone event) {
        forceReset();
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!isRtsActive()) return;
        event.getInput().forwardImpulse = 0.0F;
        event.getInput().leftImpulse = 0.0F;
        event.getInput().up = false;
        event.getInput().down = false;
        event.getInput().left = false;
        event.getInput().right = false;
        event.getInput().jumping = false;
        event.getInput().shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!isRtsActive()) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (phase == Phase.OFF) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isDeadOrDying()) {
            forceReset();
            return;
        }

        prevPanX = panX;
        prevPanZ = panZ;
        prevZoom = zoom;
        prevYaw = yaw;
        prevTransitionTicks = transitionTicks;

        if (phase == Phase.EXITING) {
            if (!mc.isPaused()) {
                transitionTicks = Math.min(TRANSITION_DURATION_TICKS, transitionTicks + 1.0F);
                if (transitionTicks >= TRANSITION_DURATION_TICKS) {
                    forceReset();
                }
            }
            return;
        }

        if (phase == Phase.ENTERING && !mc.isPaused()) {
            transitionTicks = Math.min(TRANSITION_DURATION_TICKS, transitionTicks + 1.0F);
            if (transitionTicks >= TRANSITION_DURATION_TICKS) {
                phase = Phase.ACTIVE;
            }
        }

        // Only poll GLFW movement/rotation when RtsBuilderScreen is the active screen (prevents pause-screen panning)
        if (!(mc.screen instanceof RtsBuilderScreen)) {
            return;
        }

        long win = mc.getWindow().getWindow();
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_Q) == GLFW.GLFW_PRESS) yaw -= 2.5F;
        if (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_E) == GLFW.GLFW_PRESS) yaw += 2.5F;

        double panSpeed = 0.70D * (zoom / 24.0D);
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

        panX = Mth.clamp(panX, -72.0D, 72.0D);
        panZ = Mth.clamp(panZ, -72.0D, 72.0D);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            cachedProj.set(event.getProjectionMatrix());
            cachedViewRot.set(event.getModelViewMatrix());
            cachedCamPos = event.getCamera().getPosition();
            hasCachedMatrices = true;
            return;
        }

        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!isRtsActive()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        boolean drewGhost = false;
        boolean drewLines = false;

        // 0. Render ground overlays: Core Support Zone ring + Near-Core Zone ring (<= 3 blocks from core edge)
        if (activeCorePos != null && mc.level.getBlockEntity(activeCorePos) instanceof BaseCoreBlockEntity core && !core.isInoperable()) {
            double groundY = (core.getTier() >= 1 ? activeCorePos.getY() - 1 : activeCorePos.getY()) + 0.04D;
            float supportR = core.getShieldRadius() + 10.0F;
            int edgeHalf = core.getTier() == 0 ? 0 : (core.getTier() >= 5 ? 2 : 1);
            float nearR = edgeHalf + 3.5F;
            boolean highlightNear = (mc.screen instanceof RtsBuilderScreen rs && rs.isNearCoreModuleSelected());
            float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

            VertexConsumer zoneVc = bufferSource.getBuffer(SUPPORT_ZONE_TYPE);
            poseStack.pushPose();
            poseStack.translate(activeCorePos.getX() + 0.5D - cam.x, groundY - cam.y, activeCorePos.getZ() + 0.5D - cam.z);
            renderGroundRing(poseStack.last(), zoneVc, Math.max(2.0F, supportR - 1.1F), supportR, 64,
                    0.15F, 0.85F, 1.0F, 0.52F, time * 0.25F);
            float nearAlpha = highlightNear ? (0.68F + 0.18F * Mth.sin(time * 5.0F)) : 0.45F;
            renderGroundRing(poseStack.last(), zoneVc, Math.max(0.8F, nearR - 0.85F), nearR, 40,
                    0.25F, 1.0F, 0.55F, nearAlpha, -time * 0.4F);
            poseStack.popPose();
            bufferSource.endBatch(SUPPORT_ZONE_TYPE);
        }

        // 1. Render amber wireframe boxes for all positions currently queued in DroneBuildQueue
        if (!queuedPositions.isEmpty()) {
            VertexConsumer lineVc = bufferSource.getBuffer(RenderType.lines());
            poseStack.pushPose();
            poseStack.translate(-cam.x, -cam.y, -cam.z);
            for (BlockPos qp : queuedPositions) {
                LevelRenderer.renderLineBox(poseStack, lineVc,
                        qp.getX() + 0.02D, qp.getY() + 0.02D, qp.getZ() + 0.02D,
                        qp.getX() + 0.98D, qp.getY() + 0.98D, qp.getZ() + 0.98D,
                        1.0F, 0.72F, 0.12F, 0.88F);
            }
            poseStack.popPose();
            drewLines = true;
        }

        // 2. Render 3D translucent ghost blocks + crisp wireframe boxes for current RTS preview
        if (mc.screen instanceof RtsBuilderScreen rtsScreen) {
            List<RtsBlueprints.BlockEntry> previewEntries = rtsScreen.getPreviewEntries();
            List<BlockPos> previewBlocks = rtsScreen.getPreviewBlocks();
            BlockState fallbackState = rtsScreen.getSelectedBlockState();
            if (!previewEntries.isEmpty() || (!previewBlocks.isEmpty() && fallbackState != null)) {
                VertexConsumer translucentBase = bufferSource.getBuffer(RenderType.translucent());
                GhostVertexConsumer validGhost = new GhostVertexConsumer(translucentBase, 64, 240, 215, 135);
                GhostVertexConsumer invalidGhost = new GhostVertexConsumer(translucentBase, 245, 65, 65, 135);

                if (!previewEntries.isEmpty()) {
                    for (RtsBlueprints.BlockEntry entry : previewEntries) {
                        BlockPos bp = entry.pos();
                        boolean valid = rtsScreen.isValidPlacement(bp);
                        poseStack.pushPose();
                        poseStack.translate(bp.getX() - cam.x, bp.getY() - cam.y, bp.getZ() - cam.z);
                        mc.getBlockRenderer().renderBatched(
                                entry.state(), bp, mc.level, poseStack,
                                valid ? validGhost : invalidGhost,
                                false, GHOST_RANDOM, ModelData.EMPTY, RenderType.translucent()
                        );
                        poseStack.popPose();
                    }
                } else {
                    for (BlockPos bp : previewBlocks) {
                        boolean valid = rtsScreen.isValidPlacement(bp);
                        poseStack.pushPose();
                        poseStack.translate(bp.getX() - cam.x, bp.getY() - cam.y, bp.getZ() - cam.z);
                        mc.getBlockRenderer().renderBatched(
                                fallbackState, bp, mc.level, poseStack,
                                valid ? validGhost : invalidGhost,
                                false, GHOST_RANDOM, ModelData.EMPTY, RenderType.translucent()
                        );
                        poseStack.popPose();
                    }
                }
                drewGhost = true;

                VertexConsumer lineVc = bufferSource.getBuffer(RenderType.lines());
                poseStack.pushPose();
                poseStack.translate(-cam.x, -cam.y, -cam.z);
                for (BlockPos bp : previewBlocks) {
                    boolean valid = rtsScreen.isValidPlacement(bp);
                    float r = valid ? 0.15F : 1.0F;
                    float g = valid ? 0.96F : 0.22F;
                    float b = valid ? 0.85F : 0.22F;
                    LevelRenderer.renderLineBox(poseStack, lineVc,
                            bp.getX() + 0.005D, bp.getY() + 0.005D, bp.getZ() + 0.005D,
                            bp.getX() + 0.995D, bp.getY() + 0.995D, bp.getZ() + 0.995D,
                            r, g, b, 0.92F);
                }
                poseStack.popPose();
                drewLines = true;
            }
        }

        if (drewGhost) {
            bufferSource.endBatch(RenderType.translucent());
        }
        if (drewLines) {
            bufferSource.endBatch(RenderType.lines());
        }
    }

    private static final class GhostVertexConsumer extends VertexConsumerWrapper {
        private final int tintR;
        private final int tintG;
        private final int tintB;
        private final int tintA;

        GhostVertexConsumer(VertexConsumer parent, int tintR, int tintG, int tintB, int tintA) {
            super(parent);
            this.tintR = tintR;
            this.tintG = tintG;
            this.tintB = tintB;
            this.tintA = tintA;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return super.setColor(
                    (r * tintR) / 255,
                    (g * tintG) / 255,
                    (b * tintB) / 255,
                    tintA
            );
        }
    }

    private static void renderGroundRing(PoseStack.Pose pose, VertexConsumer vc,
                                         float innerR, float outerR, int segments,
                                         float r, float g, float b, float a, float uOffset) {
        for (int i = 0; i < segments; i++) {
            double a0 = 2.0D * Math.PI * i / segments;
            double a1 = 2.0D * Math.PI * (i + 1) / segments;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = uOffset + (float) i * 2.0F / segments;
            float u1 = uOffset + (float) (i + 1) * 2.0F / segments;

            vc.addVertex(pose.pose(), c0 * innerR, 0.0F, s0 * innerR).setColor(r, g, b, a).setUv(u0, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0.0F, 1.0F, 0.0F);
            vc.addVertex(pose.pose(), c0 * outerR, 0.0F, s0 * outerR).setColor(r, g, b, a).setUv(u0, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0.0F, 1.0F, 0.0F);
            vc.addVertex(pose.pose(), c1 * outerR, 0.0F, s1 * outerR).setColor(r, g, b, a).setUv(u1, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0.0F, 1.0F, 0.0F);
            vc.addVertex(pose.pose(), c1 * innerR, 0.0F, s1 * innerR).setColor(r, g, b, a).setUv(u1, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0.0F, 1.0F, 0.0F);
        }
    }

    private static final class ZoneOverlayRenderTypes extends RenderStateShard {
        private ZoneOverlayRenderTypes(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        static RenderType createZoneType(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false);
            return RenderType.create("basenexus_support_zone",
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    2048, false, true, state);
        }
    }
}
