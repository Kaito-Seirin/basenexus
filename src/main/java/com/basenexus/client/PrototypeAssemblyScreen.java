package com.basenexus.client;

import com.basenexus.block.PrototypeRecipes;
import com.basenexus.block.PrototypeRecipes.IngredientCost;
import com.basenexus.block.PrototypeRecipes.PrototypeRecipe;
import com.basenexus.menu.PrototypeAssemblyMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

public class PrototypeAssemblyScreen extends AbstractContainerScreen<PrototypeAssemblyMenu> {
    private static final int LIST_ROWS = 9;
    private static final int[] WIRE_COLORS = {0xFFFF4444, 0xFF00E5FF, 0xFFFFDD33, 0xFF44FF66};
    private static final String[] DECRYPT_SYMBOLS = {"Δ", "Ω", "Σ", "Φ", "Ψ", "Ξ"};

    public enum MinigameModifier {
        NORMAL("gui.basenexus.bench.mod.normal"),
        REVERSE_ORDER("gui.basenexus.bench.mod.reverse_order"),
        MOVING_TARGET("gui.basenexus.bench.mod.moving_target"),
        SURGE_PRESSURE("gui.basenexus.bench.mod.surge_pressure"),
        TIMED_PATCH("gui.basenexus.bench.mod.timed_patch");

        public final String langKey;

        MinigameModifier(String langKey) {
            this.langKey = langKey;
        }
    }

    private int scrollOffset = 0;
    private int selectedIndex = 0;

    // Synced from server via PrototypeSyncPayload
    private int syncedCooldownTicks = 0;
    private int syncedAvailableFe = 0;
    private boolean syncedCoreLinked = false;
    private boolean syncedDepotLinked = false;
    private final Set<String> unlockedRecipes = new HashSet<>();

    // Active minigame state (-1 = none)
    private int activeMinigame = -1;
    private MinigameModifier activeModifier = MinigameModifier.NORMAL;
    private int currentStage = 0;
    private int totalStages = 1;
    private int prevMinigameType = -1;
    private MinigameModifier prevModifier = MinigameModifier.NORMAL;
    private final Random rng = new Random();

    // (0) Wire Patching
    private final int[] leftColors = new int[4];
    private final int[] rightColors = new int[4];
    private final int[] wireConn = {-1, -1, -1, -1}; // leftIdx -> rightIdx
    private int selectedLeft = -1;
    private int wireTicks = 0;
    private static final int WIRE_TIME_TICKS = 200;

    // (1) Phase Calibration
    private float baseTargetAmp = 1.0F;
    private float baseTargetFreq = 2.0F;
    private float targetAmp = 1.0F;
    private float targetFreq = 2.0F;
    private float playerAmp = 0.5F;
    private float playerFreq = 1.2F;
    private int phaseTicks = 0;
    private int draggingSlider = -1; // 0 = amp, 1 = freq

    // (2) Hydro Balancing
    private final int[] valves = {20, 85, 30};
    private int hydroTicks = 0;

    // (3) Decryption
    private final int[] targetSeq = new int[4];
    private int decryptStep = 0;
    private int decryptTicks = 0;
    private static final int MEMORIZE_TICKS = 90;
    private static final int INPUT_TICKS = 240;

    private Button btnStartPrototype;
    private Button btnAutoCraft;
    private Button btnAbortMinigame;
    private Button btnConfirmMinigame;

    public PrototypeAssemblyScreen(PrototypeAssemblyMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 360;
        this.imageHeight = 236;
    }

    public void updateSyncData(BlockPos pos, int cooldownTicks, int availableFe,
                               boolean coreLinked, boolean depotLinked, List<String> unlocked) {
        if (!pos.equals(menu.getBenchPos())) return;
        this.syncedCooldownTicks = cooldownTicks;
        this.syncedAvailableFe = availableFe;
        this.syncedCoreLinked = coreLinked;
        this.syncedDepotLinked = depotLinked;
        this.unlockedRecipes.clear();
        this.unlockedRecipes.addAll(unlocked);
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        addRenderableWidget(Button.builder(Component.literal("▲"), b -> {
            if (scrollOffset > 0) scrollOffset--;
        }).bounds(x + 124, y + 26, 18, 16).build());

        addRenderableWidget(Button.builder(Component.literal("▼"), b -> {
            int max = Math.max(0, PrototypeRecipes.all().size() - LIST_ROWS);
            if (scrollOffset < max) scrollOffset++;
        }).bounds(x + 124, y + 196, 18, 16).build());

        btnStartPrototype = addRenderableWidget(Button.builder(
                Component.translatable("gui.basenexus.bench.start_prototype"),
                b -> startSelectedMinigame())
                .bounds(x + 152, y + 186, 98, 20).build());

        btnAutoCraft = addRenderableWidget(Button.builder(
                Component.translatable("gui.basenexus.bench.auto_craft"),
                b -> {
                    PrototypeRecipe r = getSelectedRecipe();
                    if (r != null && unlockedRecipes.contains(r.id())) {
                        PacketDistributor.sendToServer(new NexusPackets.PrototypeCraftPayload(menu.getBenchPos(), r.id(), true, false));
                    }
                })
                .bounds(x + 254, y + 186, 96, 20).build());

        btnConfirmMinigame = addRenderableWidget(Button.builder(
                Component.translatable("gui.basenexus.bench.confirm"),
                b -> onConfirmMinigame())
                .bounds(x + 152, y + 208, 118, 18).build());

        btnAbortMinigame = addRenderableWidget(Button.builder(
                Component.translatable("gui.basenexus.bench.abort"),
                b -> abortMinigame())
                .bounds(x + 276, y + 208, 74, 18).build());
    }

    private PrototypeRecipe getSelectedRecipe() {
        List<PrototypeRecipe> all = PrototypeRecipes.all();
        if (all.isEmpty()) return null;
        return all.get(Math.max(0, Math.min(selectedIndex, all.size() - 1)));
    }

    private int getEffectiveCooldown() {
        return Math.max(syncedCooldownTicks, menu.getCooldownTicks());
    }

    private void abortMinigame() {
        activeMinigame = -1;
        activeModifier = MinigameModifier.NORMAL;
        currentStage = 0;
        totalStages = 1;
        prevMinigameType = -1;
    }

    private void startSelectedMinigame() {
        if (getEffectiveCooldown() > 0) return;
        PrototypeRecipe r = getSelectedRecipe();
        if (r == null) return;
        totalStages = Math.max(1, r.stageCount());
        currentStage = 0;
        prevMinigameType = -1;
        prevModifier = MinigameModifier.NORMAL;
        startStage(r);
    }

    private void startStage(PrototypeRecipe r) {
        int nextType;
        if (currentStage == 0) {
            nextType = r.minigameType();
        } else {
            List<Integer> candidates = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                if (t != prevMinigameType) candidates.add(t);
            }
            nextType = candidates.get(rng.nextInt(candidates.size()));
        }

        MinigameModifier special = specialModifierFor(nextType);
        MinigameModifier nextMod;
        if (totalStages == 1) {
            nextMod = MinigameModifier.NORMAL;
        } else if (currentStage == 0) {
            nextMod = rng.nextBoolean() ? MinigameModifier.NORMAL : special;
        } else if (prevModifier == MinigameModifier.NORMAL) {
            nextMod = special;
        } else {
            nextMod = rng.nextInt(3) == 0 ? MinigameModifier.NORMAL : special;
        }

        activeMinigame = nextType;
        activeModifier = nextMod;
        prevMinigameType = nextType;
        prevModifier = nextMod;
        draggingSlider = -1;

        switch (activeMinigame) {
            case PrototypeRecipes.MINIGAME_WIRE -> initWireGame();
            case PrototypeRecipes.MINIGAME_PHASE -> initPhaseGame();
            case PrototypeRecipes.MINIGAME_HYDRO -> initHydroGame();
            case PrototypeRecipes.MINIGAME_DECRYPT -> initDecryptGame();
        }
    }

    private static MinigameModifier specialModifierFor(int type) {
        return switch (type) {
            case PrototypeRecipes.MINIGAME_WIRE -> MinigameModifier.TIMED_PATCH;
            case PrototypeRecipes.MINIGAME_PHASE -> MinigameModifier.MOVING_TARGET;
            case PrototypeRecipes.MINIGAME_HYDRO -> MinigameModifier.SURGE_PRESSURE;
            default -> MinigameModifier.REVERSE_ORDER;
        };
    }

    private void initWireGame() {
        List<Integer> lc = new ArrayList<>(List.of(0, 1, 2, 3));
        List<Integer> rc = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(lc, rng);
        Collections.shuffle(rc, rng);
        for (int i = 0; i < 4; i++) {
            leftColors[i] = lc.get(i);
            rightColors[i] = rc.get(i);
            wireConn[i] = -1;
        }
        selectedLeft = -1;
        wireTicks = 0;
    }

    private void initPhaseGame() {
        baseTargetAmp = 0.55F + rng.nextFloat() * 0.95F;
        baseTargetFreq = 1.4F + rng.nextFloat() * 2.1F;
        targetAmp = baseTargetAmp;
        targetFreq = baseTargetFreq;
        playerAmp = 0.4F;
        playerFreq = 1.1F;
        phaseTicks = 0;
    }

    private void initHydroGame() {
        valves[0] = 18 + rng.nextInt(18);
        valves[1] = 82 + rng.nextInt(14);
        valves[2] = 20 + rng.nextInt(18);
        hydroTicks = 0;
    }

    private void initDecryptGame() {
        for (int i = 0; i < 4; i++) {
            targetSeq[i] = rng.nextInt(DECRYPT_SYMBOLS.length);
        }
        decryptStep = 0;
        decryptTicks = 0;
    }

    private void onConfirmMinigame() {
        if (activeMinigame == PrototypeRecipes.MINIGAME_PHASE) {
            if (Math.abs(playerAmp - targetAmp) <= 0.18F && Math.abs(playerFreq - targetFreq) <= 0.30F) {
                triggerWin();
            } else {
                triggerFail();
            }
        } else if (activeMinigame == PrototypeRecipes.MINIGAME_HYDRO) {
            boolean ok = true;
            for (int v : valves) {
                if (v < 45 || v > 75) {
                    ok = false;
                    break;
                }
            }
            if (ok) triggerWin();
            else triggerFail();
        }
    }

    private void playUiSound(SoundEvent sound, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
    }

    private void triggerWin() {
        PrototypeRecipe r = getSelectedRecipe();
        currentStage++;
        if (r != null && currentStage < totalStages) {
            playUiSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.95F + currentStage * 0.08F);
            startStage(r);
            return;
        }
        abortMinigame();
        playUiSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.3F);
        if (r != null) {
            PacketDistributor.sendToServer(new NexusPackets.PrototypeCraftPayload(menu.getBenchPos(), r.id(), false, true));
        }
    }

    private void triggerFail() {
        abortMinigame();
        playUiSound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7F);
        PacketDistributor.sendToServer(new NexusPackets.PrototypeFailPayload(menu.getBenchPos()));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (activeMinigame == PrototypeRecipes.MINIGAME_DECRYPT) {
            decryptTicks++;
            if (decryptTicks >= MEMORIZE_TICKS + INPUT_TICKS) {
                triggerFail();
            }
        } else if (activeMinigame == PrototypeRecipes.MINIGAME_WIRE && activeModifier == MinigameModifier.TIMED_PATCH) {
            wireTicks++;
            if (wireTicks >= WIRE_TIME_TICKS) {
                triggerFail();
            }
        } else if (activeMinigame == PrototypeRecipes.MINIGAME_PHASE && activeModifier == MinigameModifier.MOVING_TARGET) {
            phaseTicks++;
            targetAmp = Math.max(0.40F, Math.min(1.60F, baseTargetAmp + (float) Math.sin(phaseTicks * 0.07D) * 0.18F));
            targetFreq = Math.max(1.10F, Math.min(3.80F, baseTargetFreq + (float) Math.cos(phaseTicks * 0.055D) * 0.32F));
        } else if (activeMinigame == PrototypeRecipes.MINIGAME_HYDRO && activeModifier == MinigameModifier.SURGE_PRESSURE) {
            hydroTicks++;
            if (hydroTicks % 18 == 0) {
                int idx = rng.nextInt(3);
                int delta = rng.nextBoolean() ? 4 : -4;
                valves[idx] = Math.max(5, Math.min(95, valves[idx] + delta));
            }
        }
        boolean inGame = activeMinigame >= 0;
        boolean cd = getEffectiveCooldown() > 0;
        PrototypeRecipe sel = getSelectedRecipe();
        boolean unlocked = sel != null && unlockedRecipes.contains(sel.id());

        if (btnStartPrototype != null) {
            btnStartPrototype.visible = !inGame;
            btnStartPrototype.active = !cd && sel != null;
        }
        if (btnAutoCraft != null) {
            btnAutoCraft.visible = !inGame;
            btnAutoCraft.active = !cd && unlocked;
        }
        if (btnConfirmMinigame != null) {
            btnConfirmMinigame.visible = activeMinigame == PrototypeRecipes.MINIGAME_PHASE
                    || activeMinigame == PrototypeRecipes.MINIGAME_HYDRO;
        }
        if (btnAbortMinigame != null) {
            btnAbortMinigame.visible = inGame;
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xEC0D131D);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00D8FF);

        // Left recipe list panel
        g.fill(x + 8, y + 24, x + 144, y + 226, 0xFF121B28);
        g.renderOutline(x + 8, y + 24, 136, 202, 0xFF24405A);

        List<PrototypeRecipe> all = PrototypeRecipes.all();
        for (int row = 0; row < LIST_ROWS; row++) {
            int idx = scrollOffset + row;
            if (idx >= all.size()) break;
            PrototypeRecipe r = all.get(idx);
            int ry = y + 44 + row * 17;
            boolean sel = idx == selectedIndex;
            g.fill(x + 11, ry, x + 141, ry + 16, sel ? 0xFF1F3B57 : 0xFF15202E);
            if (sel) g.renderOutline(x + 11, ry, 130, 16, 0xFF00E5FF);

            ItemStack stack = r.createResult();
            g.pose().pushPose();
            g.pose().translate(x + 13, ry + 1, 0);
            g.pose().scale(0.85F, 0.85F, 1.0F);
            g.renderItem(stack, 0, 0);
            g.pose().popPose();

            boolean ai = unlockedRecipes.contains(r.id());
            if (ai) {
                g.fill(x + 123, ry + 3, x + 139, ry + 13, 0xFF145533);
            }
        }

        // Right detail / minigame panel
        g.fill(x + 148, y + 24, x + 352, y + 226, 0xFF121B28);
        g.renderOutline(x + 148, y + 24, 204, 202, 0xFF24405A);

        if (activeMinigame < 0) {
            renderRecipeDetailsBg(g, x + 148, y + 24);
        } else {
            renderMinigameBg(g, x + 148, y + 24);
        }
    }

    private void renderRecipeDetailsBg(GuiGraphics g, int px, int py) {
        PrototypeRecipe r = getSelectedRecipe();
        if (r == null) return;
        g.renderItem(r.createResult(), px + 10, py + 8);
        List<IngredientCost> costs = r.ingredients();
        for (int i = 0; i < costs.size(); i++) {
            int iy = py + 52 + i * 20;
            g.fill(px + 10, iy, px + 194, iy + 18, 0xFF182433);
            g.renderItem(new ItemStack(costs.get(i).getItem()), px + 12, iy + 1);
        }
    }

    private void renderMinigameBg(GuiGraphics g, int px, int py) {
        switch (activeMinigame) {
            case PrototypeRecipes.MINIGAME_WIRE -> {
                for (int i = 0; i < 4; i++) {
                    int ly = py + 44 + i * 32;
                    int ry = py + 44 + i * 32;
                    g.fill(px + 20, ly, px + 38, ly + 18, WIRE_COLORS[leftColors[i]]);
                    if (selectedLeft == i) g.renderOutline(px + 18, ly - 2, 22, 22, 0xFFFFFFFF);
                    g.fill(px + 166, ry, px + 184, ry + 18, WIRE_COLORS[rightColors[i]]);
                }
                for (int i = 0; i < 4; i++) {
                    if (wireConn[i] >= 0) {
                        int x1 = px + 38;
                        int y1 = py + 53 + i * 32;
                        int x2 = px + 166;
                        int y2 = py + 53 + wireConn[i] * 32;
                        drawThickLine(g, x1, y1, x2, y2, WIRE_COLORS[leftColors[i]]);
                    }
                }
                if (activeModifier == MinigameModifier.TIMED_PATCH) {
                    float frac = Math.max(0.0F, Math.min(1.0F, (WIRE_TIME_TICKS - wireTicks) / (float) WIRE_TIME_TICKS));
                    int barX = px + 20;
                    int barY = py + 168;
                    int barW = 164;
                    int barH = 6;
                    g.fill(barX, barY, barX + barW, barY + barH, 0xFF0A1018);
                    g.renderOutline(barX, barY, barW, barH, 0xFF2E5475);
                    int fillW = Math.round((barW - 2) * frac);
                    int barCol = frac < 0.25F ? 0xFFFF4444 : 0xFFFFDD44;
                    if (fillW > 0) {
                        g.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, barCol);
                    }
                }
            }
            case PrototypeRecipes.MINIGAME_PHASE -> {
                int ox = px + 14;
                int oy = py + 40;
                int ow = 176;
                int oh = 62;
                g.fill(ox, oy, ox + ow, oy + oh, 0xFF090E16);
                g.renderOutline(ox, oy, ow, oh, 0xFF2E5475);
                int midY = oy + oh / 2;
                for (int dx = 0; dx < ow - 2; dx += 2) {
                    double t = (dx / (double) ow) * Math.PI * 2.0D;
                    int ty = midY - (int) (Math.sin(t * targetFreq) * targetAmp * 16.0F);
                    int py2 = midY - (int) (Math.sin(t * playerFreq) * playerAmp * 16.0F);
                    g.fill(ox + 1 + dx, ty, ox + 3 + dx, ty + 2, 0xFF00E5FF);
                    boolean close = Math.abs(playerAmp - targetAmp) <= 0.18F && Math.abs(playerFreq - targetFreq) <= 0.30F;
                    g.fill(ox + 1 + dx, py2, ox + 3 + dx, py2 + 2, close ? 0xFF44FF77 : 0xFFFFAA33);
                }
                // Sliders
                drawSlider(g, px + 18, py + 120, 168, (playerAmp - 0.3F) / 1.4F, 0xFF00D8FF);
                drawSlider(g, px + 18, py + 152, 168, (playerFreq - 1.0F) / 3.0F, 0xFFFFAA33);
            }
            case PrototypeRecipes.MINIGAME_HYDRO -> {
                for (int i = 0; i < 3; i++) {
                    int bx = px + 28 + i * 58;
                    int by = py + 42;
                    int bw = 30;
                    int bh = 100;
                    g.fill(bx, by, bx + bw, by + bh, 0xFF0A1018);
                    // Green target zone 45..75%
                    int gzTop = by + bh - 75;
                    int gzBot = by + bh - 45;
                    g.fill(bx + 1, gzTop, bx + bw - 1, gzBot, 0x4433FF77);
                    g.renderOutline(bx, by, bw, bh, 0xFF2E5475);

                    int fillH = Math.max(0, Math.min(100, valves[i]));
                    int col = (fillH >= 45 && fillH <= 75) ? 0xFF33FF77 : (fillH >= 85 ? 0xFFFF4444 : 0xFF2299FF);
                    g.fill(bx + 3, by + bh - fillH, bx + bw - 3, by + bh - 1, col);

                    // - and + buttons
                    g.fill(bx, by + 106, bx + 13, by + 122, 0xFF223344);
                    g.renderOutline(bx, by + 106, 13, 16, 0xFF5588AA);
                    g.fill(bx + 17, by + 106, bx + 30, by + 122, 0xFF223344);
                    g.renderOutline(bx + 17, by + 106, 13, 16, 0xFF5588AA);
                }
            }
            case PrototypeRecipes.MINIGAME_DECRYPT -> {
                // Sequence display
                boolean rev = activeModifier == MinigameModifier.REVERSE_ORDER;
                for (int i = 0; i < 4; i++) {
                    int sx = px + 24 + i * 40;
                    int sy = py + 44;
                    boolean done = rev ? ((3 - i) < decryptStep) : (i < decryptStep);
                    g.fill(sx, sy, sx + 32, sy + 28, done ? 0xFF1A4D33 : 0xFF182433);
                    g.renderOutline(sx, sy, 32, 28, done ? 0xFF44FF77 : 0xFF00D8FF);
                }
                // 6 symbol keypad
                for (int i = 0; i < 6; i++) {
                    int kx = px + 20 + (i % 3) * 58;
                    int ky = py + 94 + (i / 3) * 34;
                    g.fill(kx, ky, kx + 48, ky + 26, 0xFF1E2D40);
                    g.renderOutline(kx, ky, 48, 26, 0xFF4488BB);
                }
                // Visual remaining-time progress bar
                boolean showTarget = decryptTicks < MEMORIZE_TICKS;
                float frac = showTarget
                        ? Math.max(0.0F, Math.min(1.0F, (MEMORIZE_TICKS - decryptTicks) / (float) MEMORIZE_TICKS))
                        : Math.max(0.0F, Math.min(1.0F, (MEMORIZE_TICKS + INPUT_TICKS - decryptTicks) / (float) INPUT_TICKS));
                int barX = px + 20;
                int barY = py + 164;
                int barW = 164;
                int barH = 6;
                g.fill(barX, barY, barX + barW, barY + barH, 0xFF0A1018);
                g.renderOutline(barX, barY, barW, barH, 0xFF2E5475);
                int fillW = Math.round((barW - 2) * frac);
                int barCol = showTarget ? 0xFFFFDD44 : (frac < 0.25F ? 0xFFFF4444 : 0xFF44FF77);
                if (fillW > 0) {
                    g.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, barCol);
                }
            }
        }
    }

    private void drawSlider(GuiGraphics g, int x, int y, int w, float norm, int col) {
        g.fill(x, y + 4, x + w, y + 10, 0xFF0B1018);
        g.renderOutline(x, y + 4, w, 6, 0xFF335577);
        int knobX = x + Math.round(Math.max(0.0F, Math.min(1.0F, norm)) * (w - 8));
        g.fill(knobX, y, knobX + 8, y + 14, col);
    }

    private void drawThickLine(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (steps == 0) return;
        for (int s = 0; s <= steps; s += 2) {
            float t = s / (float) steps;
            int px = Math.round(x1 + (x2 - x1) * t);
            int py = Math.round(y1 + (y2 - y1) * t);
            g.fill(px - 1, py - 1, px + 2, py + 2, color);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 10, 8, 0x00E5FF, false);

        List<PrototypeRecipe> all = PrototypeRecipes.all();
        for (int row = 0; row < LIST_ROWS; row++) {
            int idx = scrollOffset + row;
            if (idx >= all.size()) break;
            PrototypeRecipe r = all.get(idx);
            int ry = 44 + row * 17;
            String name = r.createResult().getHoverName().getString();
            if (name.length() > 14) name = name.substring(0, 13) + "…";
            g.drawString(font, name, 30, ry + 4, idx == selectedIndex ? 0xFFFFFF : 0xB8C7D9, false);
            if (unlockedRecipes.contains(r.id())) {
                g.drawString(font, "AI", 125, ry + 4, 0x55FF99, false);
            }
        }

        if (activeMinigame < 0) {
            PrototypeRecipe r = getSelectedRecipe();
            if (r != null) {
                g.drawString(font, r.createResult().getHoverName(), 178, 36, 0xFFFFFF, false);
                g.drawString(font, "FE: " + r.feCost() + " | " + minigameLabel(r.minigameType()) + " (" + r.stageCount() + ")", 158, 56, 0x66D9FF, false);
                List<IngredientCost> costs = r.ingredients();
                for (int i = 0; i < costs.size(); i++) {
                    IngredientCost c = costs.get(i);
                    String line = c.getItem().getDescription().getString() + " x" + c.count();
                    if (line.length() > 26) line = line.substring(0, 25) + "…";
                    g.drawString(font, line, 180, 81 + i * 20, 0xDDE6F0, false);
                }
                int cd = getEffectiveCooldown();
                if (cd > 0) {
                    g.drawString(font, Component.translatable("gui.basenexus.bench.overheat_sec", (cd + 19) / 20), 158, 166, 0xFF5555, false);
                } else {
                    String link = (syncedCoreLinked ? "Core: OK" : "Core: --")
                            + " | " + (syncedDepotLinked ? "Depot: OK" : "Depot: --")
                            + " | " + (syncedAvailableFe / 1000) + "k FE";
                    g.drawString(font, link, 156, 166, 0x88BBCC, false);
                }
            }
        } else {
            g.drawString(font, Component.translatable("gui.basenexus.bench.stage_header",
                    currentStage + 1, totalStages, Component.translatable(activeModifier.langKey)), 156, 28, 0xFFDD55, false);
            g.drawString(font, minigameLabel(activeMinigame), 156, 39, 0x00E5FF, false);
            switch (activeMinigame) {
                case PrototypeRecipes.MINIGAME_WIRE -> {
                    String hintKey = activeModifier == MinigameModifier.TIMED_PATCH
                            ? "gui.basenexus.bench.wire_hint_timed"
                            : "gui.basenexus.bench.wire_hint";
                    g.drawString(font, Component.translatable(hintKey), 156, 51, 0xAABBCC, false);
                }
                case PrototypeRecipes.MINIGAME_PHASE -> {
                    g.drawString(font, String.format("Amplitude: %.2f (%.2f)", playerAmp, targetAmp), 166, 132, 0x00D8FF, false);
                    g.drawString(font, String.format("Frequency: %.2f (%.2f)", playerFreq, targetFreq), 166, 164, 0xFFAA33, false);
                }
                case PrototypeRecipes.MINIGAME_HYDRO -> {
                    for (int i = 0; i < 3; i++) {
                        int bx = 176 + i * 58;
                        g.drawString(font, valves[i] + "%", bx + 4, 54, 0xFFFFFF, false);
                        g.drawString(font, "-", bx + 4, 176, 0xFFFFFF, false);
                        g.drawString(font, "+", bx + 21, 176, 0xFFFFFF, false);
                    }
                }
                case PrototypeRecipes.MINIGAME_DECRYPT -> {
                    boolean showTarget = decryptTicks < MEMORIZE_TICKS;
                    boolean rev = activeModifier == MinigameModifier.REVERSE_ORDER;
                    String status = showTarget
                            ? "MEMORIZE (" + ((MEMORIZE_TICKS - decryptTicks + 19) / 20) + "s)"
                            : "INPUT (" + ((MEMORIZE_TICKS + INPUT_TICKS - decryptTicks + 19) / 20) + "s)" + (rev ? " [←]" : "");
                    g.drawString(font, status, 156, 51, showTarget ? 0xFFDD44 : 0x55FF99, false);
                    for (int i = 0; i < 4; i++) {
                        boolean revealed = showTarget || (rev ? ((3 - i) < decryptStep) : (i < decryptStep));
                        String sym = revealed ? DECRYPT_SYMBOLS[targetSeq[i]] : "?";
                        g.drawString(font, sym, 184 + i * 40, 78, 0xFFFFFF, false);
                    }
                    for (int i = 0; i < 6; i++) {
                        int kx = 168 + (i % 3) * 58;
                        int ky = 118 + (i / 3) * 34;
                        g.drawString(font, DECRYPT_SYMBOLS[i], kx + 21, ky + 9, 0xFFFFFF, false);
                    }
                }
            }
        }
    }

    private String minigameLabel(int type) {
        return switch (type) {
            case PrototypeRecipes.MINIGAME_WIRE -> Component.translatable("gui.basenexus.bench.game_wire").getString();
            case PrototypeRecipes.MINIGAME_PHASE -> Component.translatable("gui.basenexus.bench.game_phase").getString();
            case PrototypeRecipes.MINIGAME_HYDRO -> Component.translatable("gui.basenexus.bench.game_hydro").getString();
            default -> Component.translatable("gui.basenexus.bench.game_decrypt").getString();
        };
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int x = leftPos;
            int y = topPos;

            // Recipe list click (only when not in minigame)
            if (activeMinigame < 0) {
                List<PrototypeRecipe> all = PrototypeRecipes.all();
                for (int row = 0; row < LIST_ROWS; row++) {
                    int idx = scrollOffset + row;
                    if (idx >= all.size()) break;
                    int ry = y + 44 + row * 17;
                    if (mouseX >= x + 11 && mouseX <= x + 141 && mouseY >= ry && mouseY <= ry + 16) {
                        selectedIndex = idx;
                        playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.1F);
                        return true;
                    }
                }
                return super.mouseClicked(mouseX, mouseY, button);
            }

            int px = x + 148;
            int py = y + 24;
            switch (activeMinigame) {
                case PrototypeRecipes.MINIGAME_WIRE -> {
                    for (int i = 0; i < 4; i++) {
                        int ly = py + 44 + i * 32;
                        if (mouseX >= px + 20 && mouseX <= px + 38 && mouseY >= ly && mouseY <= ly + 18) {
                            if (wireConn[i] >= 0) {
                                wireConn[i] = -1;
                                selectedLeft = -1;
                                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.85F);
                            } else {
                                selectedLeft = (selectedLeft == i) ? -1 : i;
                                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.2F);
                            }
                            return true;
                        }
                        int ry = py + 44 + i * 32;
                        if (mouseX >= px + 166 && mouseX <= px + 184 && mouseY >= ry && mouseY <= ry + 18) {
                            if (selectedLeft >= 0) {
                                if (leftColors[selectedLeft] != rightColors[i]) {
                                    triggerFail();
                                    return true;
                                }
                                wireConn[selectedLeft] = i;
                                selectedLeft = -1;
                                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.35F);
                                if (wireConn[0] >= 0 && wireConn[1] >= 0 && wireConn[2] >= 0 && wireConn[3] >= 0) {
                                    triggerWin();
                                }
                                return true;
                            } else {
                                for (int l = 0; l < 4; l++) {
                                    if (wireConn[l] == i) {
                                        wireConn[l] = -1;
                                        playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.85F);
                                        return true;
                                    }
                                }
                            }
                        }
                    }
                }
                case PrototypeRecipes.MINIGAME_PHASE -> {
                    if (mouseX >= px + 18 && mouseX <= px + 186) {
                        if (mouseY >= py + 116 && mouseY <= py + 136) {
                            draggingSlider = 0;
                            playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
                            updatePhaseSlider(mouseX, px + 18, 168);
                            return true;
                        }
                        if (mouseY >= py + 148 && mouseY <= py + 168) {
                            draggingSlider = 1;
                            playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
                            updatePhaseSlider(mouseX, px + 18, 168);
                            return true;
                        }
                    }
                }
                case PrototypeRecipes.MINIGAME_HYDRO -> {
                    for (int i = 0; i < 3; i++) {
                        int bx = px + 28 + i * 58;
                        int by = py + 42;
                        if (mouseY >= by + 106 && mouseY <= by + 122) {
                            if (mouseX >= bx && mouseX <= bx + 13) {
                                adjustValve(i, -10);
                                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.95F);
                                return true;
                            }
                            if (mouseX >= bx + 17 && mouseX <= bx + 30) {
                                adjustValve(i, 10);
                                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.15F);
                                return true;
                            }
                        }
                    }
                }
                case PrototypeRecipes.MINIGAME_DECRYPT -> {
                    if (decryptTicks >= MEMORIZE_TICKS) {
                        int expectedIdx = (activeModifier == MinigameModifier.REVERSE_ORDER) ? (3 - decryptStep) : decryptStep;
                        for (int i = 0; i < 6; i++) {
                            int kx = px + 20 + (i % 3) * 58;
                            int ky = py + 94 + (i / 3) * 34;
                            if (mouseX >= kx && mouseX <= kx + 48 && mouseY >= ky && mouseY <= ky + 26) {
                                if (i == targetSeq[expectedIdx]) {
                                    decryptStep++;
                                    playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.15F + decryptStep * 0.1F);
                                    if (decryptStep >= 4) triggerWin();
                                } else {
                                    triggerFail();
                                }
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (activeMinigame == PrototypeRecipes.MINIGAME_PHASE && draggingSlider >= 0) {
            updatePhaseSlider(mouseX, leftPos + 148 + 18, 168);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingSlider = -1;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void updatePhaseSlider(double mouseX, int sx, int sw) {
        float norm = (float) Math.max(0.0D, Math.min(1.0D, (mouseX - sx) / (double) sw));
        if (draggingSlider == 0) {
            playerAmp = 0.3F + norm * 1.4F;
        } else if (draggingSlider == 1) {
            playerFreq = 1.0F + norm * 3.0F;
        }
    }

    private void adjustValve(int idx, int delta) {
        valves[idx] = Math.max(0, valves[idx] + delta);
        if (idx > 0) valves[idx - 1] = Math.max(0, valves[idx - 1] - delta / 3);
        if (idx < 2) valves[idx + 1] = Math.max(0, valves[idx + 1] + delta / 3);
        for (int v : valves) {
            if (v >= 100) {
                triggerFail();
                return;
            }
        }
    }

}
