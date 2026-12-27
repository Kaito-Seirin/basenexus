package com.basenexus.client;

import com.basenexus.block.TelemetryMonitorBlock;
import com.basenexus.block.TelemetryMonitorBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

/**
 * 3D настенный голографический дисплей телеметрии прямо в мире (без открытия GUI).
 */
public class TelemetryMonitorRenderer implements BlockEntityRenderer<TelemetryMonitorBlockEntity> {
    public TelemetryMonitorRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(TelemetryMonitorBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (RenderLodHelper.getLodTier(be.getBlockPos()) >= 2) return;

        Direction facing = be.getBlockState().getValue(TelemetryMonitorBlock.FACING);
        float rotY = switch (facing) {
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        poseStack.mulPose(Axis.YP.rotationDegrees(rotY));
        // Place hologram just in front of the wall screen (block sits at z = 12..16 -> front face is z = 0.25 in centered coords)
        poseStack.translate(0.0D, 0.34D, 0.24D);
        poseStack.scale(-0.0085F, -0.0085F, 0.0085F);

        Font font = Minecraft.getInstance().font;
        int fullBright = 0xF000F0;

        if (!be.isCoreLinked()) {
            drawLine(font, poseStack, bufferSource, "NEXUS TELEMETRY", -42, 0, 0x00E5FF, fullBright);
            drawLine(font, poseStack, bufferSource, Component.translatable("gui.basenexus.telemetry.no_link").getString(), -44, 16, 0xFF5555, fullBright);
            poseStack.popPose();
            return;
        }

        int headerCol = be.isAlarmActive() ? 0xFF3322 : (be.isSiegeActive() ? 0xFFAA22 : 0x00F0FF);
        String statusTag = be.isAlarmActive()
                ? " " + Component.translatable("gui.basenexus.telemetry.alarm").getString()
                : (be.isSiegeActive() ? " " + Component.translatable("gui.basenexus.telemetry.siege").getString() : " [OK]");
        String header = "NEXUS T" + be.getCoreTier() + statusTag;
        drawLine(font, poseStack, bufferSource, header, -44, 0, headerCol, fullBright);

        drawLine(font, poseStack, bufferSource, String.format("HP : %3d%%", Math.round(be.getHpPct() * 100)), -44, 13, 0x55FF88, fullBright);
        drawLine(font, poseStack, bufferSource, Component.translatable("gui.basenexus.telemetry.shield").getString() + String.format(": %3d%%", Math.round(be.getShieldPct() * 100)), -44, 24, 0x55DDFF, fullBright);
        drawLine(font, poseStack, bufferSource, String.format("FE : %3d%%", Math.round(be.getFePct() * 100)), -44, 35, 0xFFDD44, fullBright);
        drawLine(font, poseStack, bufferSource, Component.translatable("gui.basenexus.telemetry.threats").getString() + ": " + be.getThreatCount() + " | RTS: " + be.getQueueCount(), -44, 47,
                be.getThreatCount() > 0 ? 0xFF6644 : 0xAACCFF, fullBright);
        drawLine(font, poseStack, bufferSource, "RS: " + TelemetryMonitorBlockEntity.modeName(be.getComparatorMode()) + " (" + be.getComparatorSignal() + ")", -44, 58, 0x88BBCC, fullBright);
        if (be.isJtacActive()) {
            String jtacLine = String.format("JTAC: %dm AZ:%.0f EL:%.0f", be.getJtacDistance(), be.getJtacAzimuth(), be.getJtacPitch());
            drawLine(font, poseStack, bufferSource, jtacLine, -44, 69, 0xFF9933, fullBright);
        }

        poseStack.popPose();
    }

    private static void drawLine(Font font, PoseStack poseStack, MultiBufferSource buf, String text, float x, float y, int color, int light) {
        font.drawInBatch(text, x, y, color, false, poseStack.last().pose(), buf, Font.DisplayMode.NORMAL, 0x44061018, light);
    }
}
