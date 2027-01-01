package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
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
 * Interactive 4-node Bio-Firewall breach minigame styled with NexusUiKit (Bio/Alert tactical variant).
 */
public class HackingScreen extends Screen {
    private static final int NODE_COUNT = 4;
    private static final int PANEL_W = 296;
    private static final int PANEL_H = 198;
    private static final int BAR_W = 36;
    private static final int BAR_H = 94;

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

    private boolean renderingBody = false;

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text
        g.fill(0, 0, this.width, this.height, NexusUiKit.BG_BACKDROP);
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
            ticksRemaining = Math.max(1, ticksRemaining - 30);
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.55F, 0.8F));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !finished) {
            int left = (this.width - PANEL_W) / 2;
            int top = (this.height - PANEL_H) / 2;
            int startX = left + 40;
            int barY = top + 54;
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

        // NexusUiKit panel with Alert/Bio hybrid accent
        NexusUiKit.drawPanel(g, left, top, PANEL_W, PANEL_H, NexusUiKit.ALERT);
        NexusUiKit.drawHeaderBar(g, left, top, PANEL_W, 22, NexusUiKit.BIO);

        g.drawCenteredString(this.font,
                Component.translatable("screen.basenexus.hacking.header", tier),
                left + PANEL_W / 2, top + 8, NexusUiKit.ALERT);

        // Segmented timer gauge
        float timeFrac = Mth.clamp(ticksRemaining / (float) maxTicks, 0.0F, 1.0F);
        int timerCol = timeFrac > 0.35F ? NexusUiKit.BIO : NexusUiKit.ALERT;
        String secStr = String.format("%.1fs", ticksRemaining / 20.0F);
        NexusUiKit.drawSegmentedGauge(g, this.font, left + 12, top + 30, PANEL_W - 24, 12,
                ticksRemaining, maxTicks, 24, timerCol, "", secStr);

        // 4 Bio-Nodes
        int startX = left + 40;
        int barY = top + 54;
        int spacing = 60;

        for (int i = 0; i < NODE_COUNT; i++) {
            int bx = startX + i * spacing;
            boolean isLocked = locked[i];
            int borderCol = isLocked ? NexusUiKit.OK : (errorFlash[i] > 0 ? NexusUiKit.ALERT : NexusUiKit.BIO);

            NexusUiKit.drawSubPanelWithBrackets(g, bx, barY, BAR_W, BAR_H, borderCol, borderCol);

            // Target zone
            int zTop = barY + (int) ((targetCenter[i] - targetHalfHeight) * BAR_H);
            int zBot = barY + (int) ((targetCenter[i] + targetHalfHeight) * BAR_H);
            zTop = Mth.clamp(zTop, barY + 1, barY + BAR_H - 1);
            zBot = Mth.clamp(zBot, barY + 1, barY + BAR_H - 1);
            g.fill(bx + 2, zTop, bx + BAR_W - 2, zBot, NexusUiKit.withAlpha(NexusUiKit.OK, isLocked ? 110 : 80));
            g.fill(bx + 1, zTop, bx + BAR_W - 1, zTop + 1, NexusUiKit.OK);
            g.fill(bx + 1, zBot - 1, bx + BAR_W - 1, zBot, NexusUiKit.OK);

            // Oscillating cursor
            float cursor = getCursorPos(i);
            int cy = barY + (int) (cursor * (BAR_H - 6));
            boolean inZone = Math.abs(cursor - targetCenter[i]) <= targetHalfHeight;
            int cursorCol = isLocked ? NexusUiKit.OK : (inZone ? NexusUiKit.OK : NexusUiKit.ALERT);
            g.fill(bx + 3, cy, bx + BAR_W - 3, cy + 6, cursorCol);
            g.fill(bx + 3, cy, bx + BAR_W - 3, cy + 1, 0xCCFFFFFF);

            String label = isLocked ? "OK" : ("[" + (i + 1) + "]");
            g.drawCenteredString(this.font, label, bx + BAR_W / 2, barY + BAR_H + 7,
                    isLocked ? NexusUiKit.OK : NexusUiKit.TEXT_PRIMARY);
        }

        // Footer instruction
        g.drawCenteredString(this.font,
                Component.translatable("screen.basenexus.hacking.hint"),
                left + PANEL_W / 2, top + PANEL_H - 16, NexusUiKit.TEXT_SECONDARY);

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }
}
