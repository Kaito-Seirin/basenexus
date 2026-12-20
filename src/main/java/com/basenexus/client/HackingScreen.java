package com.basenexus.client;

import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.Random;

/**
 * Interactive 4-node Bio-Firewall frequency/sequence breach minigame for HackingDeviceItem.
 * Players must align and lock all 4 oscillating bio-nodes under time pressure while Spore guardians
 * spawn around them in-world.
 */
public class HackingScreen extends Screen {
    private static final int NODE_COUNT = 4;
    private static final int PANEL_W = 292;
    private static final int PANEL_H = 196;
    private static final int BAR_W = 36;
    private static final int BAR_H = 96;

    private final BlockPos corePos;
    private final int tier;
    private final float angle;

    private final float[] targetCenter = new float[NODE_COUNT];
    private final float[] speed = new float[NODE_COUNT];
    private final float[] phaseOffset = new float[NODE_COUNT];
    private final boolean[] locked = new boolean[NODE_COUNT];
    private final int[] errorFlash = new int[NODE_COUNT];

    private final float targetHalfHeight;
    private final int maxTicks;
    private int ticksRemaining;
    private float animTime = 0.0F;
    private boolean finished = false;

    public HackingScreen(BlockPos corePos, int tier, float angle) {
        super(Component.translatable("screen.basenexus.hacking.title"));
        this.corePos = corePos;
        this.tier = Mth.clamp(tier, 1, 5);
        this.angle = angle;

        this.maxTicks = Math.max(260, 360 - (this.tier - 1) * 20);
        this.ticksRemaining = this.maxTicks;
        this.targetHalfHeight = Math.max(0.14F, 0.21F - (this.tier - 1) * 0.014F);

        Random rng = new Random();
        for (int i = 0; i < NODE_COUNT; i++) {
            this.targetCenter[i] = 0.24F + rng.nextFloat() * 0.52F;
            this.speed[i] = (1.65F + i * 0.25F + this.tier * 0.14F) * (i % 2 == 0 ? 1.0F : -1.0F);
            this.phaseOffset[i] = rng.nextFloat() * (float) (Math.PI * 2.0D);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (finished) return;
        for (int i = 0; i < NODE_COUNT; i++) {
            if (errorFlash[i] > 0) errorFlash[i]--;
        }
        ticksRemaining--;
        if (ticksRemaining <= 0) {
            finished = true;
            Minecraft mc = Minecraft.getInstance();
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BEACON_DEACTIVATE, 0.65F, 0.8F));
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.translatable("screen.basenexus.hacking.timeout"), true);
            }
            onClose();
        }
    }

    private float getCursorPos(int nodeIdx) {
        if (locked[nodeIdx]) return targetCenter[nodeIdx];
        double wave = Math.sin(animTime * speed[nodeIdx] + phaseOffset[nodeIdx]);
        return (float) (0.5D + 0.44D * wave);
    }

    private void tryLockNode(int nodeIdx) {
        if (finished || nodeIdx < 0 || nodeIdx >= NODE_COUNT || locked[nodeIdx]) return;
        float cursor = getCursorPos(nodeIdx);
        Minecraft mc = Minecraft.getInstance();

        if (Math.abs(cursor - targetCenter[nodeIdx]) <= targetHalfHeight) {
            locked[nodeIdx] = true;
            int lockedCount = 0;
            for (boolean b : locked) if (b) lockedCount++;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.85F + lockedCount * 0.18F, 0.9F));

            if (lockedCount == NODE_COUNT) {
                finished = true;
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.15F, 0.7F));
                PacketDistributor.sendToServer(new NexusPackets.InfectedHackCompletePayload(corePos, angle));
                onClose();
            }
        } else {
            errorFlash[nodeIdx] = 10;
            ticksRemaining = Math.max(1, ticksRemaining - 30); // -1.5s penalty
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.55F, 0.8F));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !finished) {
            int left = (this.width - PANEL_W) / 2;
            int top = (this.height - PANEL_H) / 2;
            int startX = left + 38;
            int barY = top + 52;
            int spacing = 60;

            for (int i = 0; i < NODE_COUNT; i++) {
                int bx = startX + i * spacing;
                if (mouseX >= bx - 6 && mouseX <= bx + BAR_W + 6 && mouseY >= barY - 6 && mouseY <= barY + BAR_H + 22) {
                    tryLockNode(i);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!finished) {
            if (keyCode == GLFW.GLFW_KEY_1) { tryLockNode(0); return true; }
            if (keyCode == GLFW.GLFW_KEY_2) { tryLockNode(1); return true; }
            if (keyCode == GLFW.GLFW_KEY_3) { tryLockNode(2); return true; }
            if (keyCode == GLFW.GLFW_KEY_4) { tryLockNode(3); return true; }
            if (keyCode == GLFW.GLFW_KEY_SPACE) {
                for (int i = 0; i < NODE_COUNT; i++) {
                    if (!locked[i]) {
                        tryLockNode(i);
                        return true;
                    }
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);
        animTime += partialTick * 0.055F;

        int left = (this.width - PANEL_W) / 2;
        int top = (this.height - PANEL_H) / 2;

        // Outer crimson Spore bio-firewall frame
        g.fill(left - 2, top - 2, left + PANEL_W + 2, top + PANEL_H + 2, 0xFF8C1438);
        g.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE13060B);
        g.fill(left + 4, top + 4, left + PANEL_W - 4, top + 24, 0xFF2B0915);

        // Header
        g.drawCenteredString(this.font,
                Component.translatable("screen.basenexus.hacking.header", tier),
                left + PANEL_W / 2, top + 10, 0xFFFF5577);

        // Timer bar
        float timeFrac = Mth.clamp(ticksRemaining / (float) maxTicks, 0.0F, 1.0F);
        int timerW = PANEL_W - 24;
        int timerX = left + 12;
        int timerY = top + 30;
        g.fill(timerX, timerY, timerX + timerW, timerY + 8, 0xFF2A0D16);
        int timerCol = timeFrac > 0.35F ? 0xFFDD2255 : 0xFFFF3322;
        g.fill(timerX, timerY, timerX + (int) (timerW * timeFrac), timerY + 8, timerCol);
        String secStr = String.format("%.1fs", ticksRemaining / 20.0F);
        g.drawString(this.font, secStr, timerX + timerW - this.font.width(secStr), timerY + 10, 0xFFFFAAAA, false);

        // 4 Bio-Nodes
        int startX = left + 38;
        int barY = top + 52;
        int spacing = 60;

        for (int i = 0; i < NODE_COUNT; i++) {
            int bx = startX + i * spacing;
            boolean isLocked = locked[i];
            int borderCol = isLocked ? 0xFF33EE88 : (errorFlash[i] > 0 ? 0xFFFF2222 : 0xFF992244);

            g.fill(bx - 2, barY - 2, bx + BAR_W + 2, barY + BAR_H + 2, borderCol);
            g.fill(bx, barY, bx + BAR_W, barY + BAR_H, 0xFF1D0912);

            // Target zone
            int zTop = barY + (int) ((targetCenter[i] - targetHalfHeight) * BAR_H);
            int zBot = barY + (int) ((targetCenter[i] + targetHalfHeight) * BAR_H);
            zTop = Mth.clamp(zTop, barY, barY + BAR_H);
            zBot = Mth.clamp(zBot, barY, barY + BAR_H);
            g.fill(bx + 2, zTop, bx + BAR_W - 2, zBot, isLocked ? 0x6633FF88 : 0x5522CC66);
            g.fill(bx + 1, zTop, bx + BAR_W - 1, zTop + 1, 0xFF44FF99);
            g.fill(bx + 1, zBot - 1, bx + BAR_W - 1, zBot, 0xFF44FF99);

            // Oscillating cursor
            float cursor = getCursorPos(i);
            int cy = barY + (int) (cursor * (BAR_H - 6));
            int cursorCol = isLocked ? 0xFF44FF99 : (Math.abs(cursor - targetCenter[i]) <= targetHalfHeight ? 0xFF77FFAA : 0xFFFF3366);
            g.fill(bx + 3, cy, bx + BAR_W - 3, cy + 6, cursorCol);

            // Node label & status
            String label = isLocked ? "OK" : ("[" + (i + 1) + "]");
            g.drawCenteredString(this.font, label, bx + BAR_W / 2, barY + BAR_H + 6, isLocked ? 0xFF55FF99 : 0xFFFFBBCC);
        }

        // Footer instruction
        g.drawCenteredString(this.font,
                Component.translatable("screen.basenexus.hacking.hint"),
                left + PANEL_W / 2, top + PANEL_H - 18, 0xFFCC99AA);

        super.render(g, mouseX, mouseY, partialTick);
    }
}
