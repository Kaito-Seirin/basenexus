package com.basenexus.client;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.PowerCircuit;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.menu.ControlTerminalMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

public class ControlTerminalScreen extends AbstractContainerScreen<ControlTerminalMenu> {
    private boolean alliesTabOpen = false;
    private List<NexusPackets.AllyEntry> allies = new ArrayList<>();
    private List<NexusPackets.AllyEntry> candidates = new ArrayList<>();
    private List<NexusPackets.RadarBlip> radarBlips = new ArrayList<>();
    private final List<Button> allyButtons = new ArrayList<>();
    private final Button[] moduleToggleButtons = new Button[ModuleType.values().length];
    private final Button[] circuitButtons = new Button[PowerCircuit.values().length];
    private Button btnBreakerA;
    private Button btnBreakerB;
    private Button btnSarcophagus;
    private Button btnSilentRunning;
    private Button btnSiege;

    private Button btnTabToggle;
    private Button btnShieldToggle;
    private Button btnStrictWall;

    private boolean gridMapMode = false;
    private TacticalTableScreen.ThreatGridData cachedGrid =
            new TacticalTableScreen.ThreatGridData(BlockPos.ZERO, 64, List.of(), List.of());
    private int gridScanCooldown = 0;

    public ControlTerminalScreen(ControlTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 510;
        this.imageHeight = 224;
        this.inventoryLabelX = 188;
        this.inventoryLabelY = 126;
    }

    public void updateSyncData(BlockPos corePos, List<NexusPackets.AllyEntry> allies,
                               List<NexusPackets.AllyEntry> candidates, List<NexusPackets.RadarBlip> blips) {
        this.allies = new ArrayList<>(allies);
        this.candidates = new ArrayList<>(candidates);
        this.radarBlips = new ArrayList<>(blips);
        if (alliesTabOpen) {
            rebuildAllyButtons();
        }
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        // Left tactical radar actions
        addRenderableWidget(Button.builder(Component.literal("§b⊞"),
                b -> {
                    gridMapMode = !gridMapMode;
                    if (gridMapMode) refreshGridData();
                })
                .bounds(x + 102, y + 6, 22, 14)
                .tooltip(Tooltip.create(Component.translatable("gui.basenexus.grid_map.toggle")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("Скан"),
                b -> sendAction(12))
                .bounds(x + 8, y + 142, 54, 16)
                .tooltip(Tooltip.create(Component.literal("Обновить тактический радар периметра")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("§eВыброс"),
                b -> sendAction(11))
                .bounds(x + 66, y + 142, 56, 16)
                .tooltip(Tooltip.create(Component.literal("Экстренно телепортировать врагов за пределы купола")))
                .build());

        // Top right Allies toggle (next to header, clear of 3x3 module grid)
        btnTabToggle = addRenderableWidget(Button.builder(Component.literal("Союзники"),
                b -> {
                    alliesTabOpen = !alliesTabOpen;
                    btnTabToggle.setMessage(Component.literal(alliesTabOpen ? "Назад" : "Союзники"));
                    rebuildAllyButtons();
                }).bounds(x + 266, y + 6, 66, 16).build());

        // Center Row 1: Shape modes + Wall policy
        addRenderableWidget(Button.builder(Component.literal("Сфера"),
                b -> sendAction(1)).bounds(x + 134, y + 84, 52, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Куб"),
                b -> sendAction(2)).bounds(x + 190, y + 84, 46, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Контур"),
                b -> sendAction(3)).bounds(x + 240, y + 84, 54, 16).build());

        btnStrictWall = addRenderableWidget(Button.builder(Component.literal("Стена"),
                b -> sendAction(8)).bounds(x + 298, y + 84, 106, 16).build());

        // Center Row 2: Gate fleet + Main Shield Switch
        addRenderableWidget(Button.builder(Component.literal("§aОткр. шлюзы"),
                b -> sendAction(5)).bounds(x + 134, y + 104, 68, 16).build());
        addRenderableWidget(Button.builder(Component.literal("§eАвто шлюзы"),
                b -> sendAction(6)).bounds(x + 206, y + 104, 68, 16).build());
        addRenderableWidget(Button.builder(Component.literal("§cБлок. шлюзы"),
                b -> sendAction(7)).bounds(x + 278, y + 104, 64, 16).build());

        btnShieldToggle = addRenderableWidget(Button.builder(Component.literal("Щит Вкл/Выкл"),
                b -> sendAction(10)).bounds(x + 346, y + 104, 58, 16).build());

        // Right column: Module ON/OFF toggles
        ModuleType[] types = ModuleType.values();
        for (int i = 0; i < types.length; i++) {
            final int actionId = 20 + i;
            ModuleType type = types[i];
            Button btn = addRenderableWidget(Button.builder(Component.literal(getModuleShortName(type)),
                    b -> sendAction(actionId))
                    .bounds(x + 412, y + 36 + i * 19, 90, 18)
                    .tooltip(Tooltip.create(Component.literal(type.desc)))
                    .build());
            btn.visible = false;
            btn.active = false;
            moduleToggleButtons[i] = btn;
        }
        btnSiege = addRenderableWidget(Button.builder(Component.literal("§6Осада"),
                b -> sendAction(16))
                .bounds(x + 134, y + 122, 76, 15)
                .tooltip(Tooltip.create(Component.translatable("gui.basenexus.siege.tooltip")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("§bБио-имп."),
                b -> sendAction(17))
                .bounds(x + 214, y + 122, 78, 15)
                .tooltip(Tooltip.create(Component.literal("§bИмпульс Био-зачистки (15k FE): выжигает мицелий/Spore и лечит безумие.")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("§c⚠ ЛИКВИД."),
                b -> sendAction(40))
                .bounds(x + 298, y + 122, 54, 15)
                .tooltip(Tooltip.create(Component.literal("§cСамоликвидация Ядра (2 клика: взвести -> старт).")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("§aОТМЕНА"),
                b -> sendAction(41))
                .bounds(x + 354, y + 122, 50, 15)
                .tooltip(Tooltip.create(Component.literal("§aОтменить самоликвидацию (доступно до T-15 сек).")))
                .build());

        // 4 Power Circuits (load shedding)
        PowerCircuit[] circuits = PowerCircuit.values();
        String[] circuitNames = {"Щит", "Обор", "Клим", "Пром"};
        for (int i = 0; i < circuits.length; i++) {
            final int actId = 50 + i;
            circuitButtons[i] = addRenderableWidget(Button.builder(Component.literal(circuitNames[i]),
                    b -> sendAction(actId))
                    .bounds(x + 131, y + 162 + i * 14, 53, 13)
                    .tooltip(Tooltip.create(Component.literal("Переключить контур питания (сброс нагрузки при нехватке FE)")))
                    .build());
        }

        // Two Breakers (Blackout recovery)
        btnBreakerA = addRenderableWidget(Button.builder(Component.literal("Руб. A"),
                b -> sendAction(54))
                .bounds(x + 353, y + 140, 52, 18)
                .tooltip(Tooltip.create(Component.literal("§eРубильник A: §fвзведите, затем нажмите Рубильник B за 3с (кооп = мгновенно, соло = -2500 FE / 5с).")))
                .build());
        btnBreakerB = addRenderableWidget(Button.builder(Component.literal("Руб. B"),
                b -> sendAction(55))
                .bounds(x + 353, y + 162, 52, 18)
                .tooltip(Tooltip.create(Component.literal("§eРубильник B: §fзавершает перезапуск при взведённом Рубильнике A.")))
                .build());

        btnSarcophagus = addRenderableWidget(Button.builder(Component.literal("Саркоф."),
                b -> sendAction(19))
                .bounds(x + 353, y + 183, 52, 16)
                .tooltip(Tooltip.create(Component.literal("§cПротокол «Саркофаг»: §fзакрывает/блокирует шлюзы, +50% защита щита, сильный нагрев Ядра.")))
                .build());
        btnSilentRunning = addRenderableWidget(Button.builder(Component.literal("Тишина"),
                b -> sendAction(56))
                .bounds(x + 353, y + 201, 52, 16)
                .tooltip(Tooltip.create(Component.literal("§bТихий ход: §fснижает радио/энерго-сигнатуру базы (-20% реген щита).")))
                .build());

        refreshModuleButtons();
        refreshCircuitAndBreakerButtons();
    }

    private static String getModuleShortName(ModuleType type) {
        return switch (type) {
            case OVERDRIVE -> "Овер";
            case CRYO -> "Крио";
            case CLIMATE -> "Климат";
            case RANGE -> "Радиус";
            case BACKUP_CHARGE -> "Резерв";
            case EMERGENCY -> "Авария";
            case AUTO_DESTRUCT -> "АвтоЛикв";
            case STEALTH -> "Стелс";
            case THORNS -> "Шипы";
            case NANOREPAIR -> "НаноРем";
            case DRONE_BAY -> "Дроны";
            case SHIELD_CAP -> "ЁмкЩит";
            case ENERGY_OPT -> "Энерго";
            case WIRELESS_CHARGE -> "Заряд";
        };
    }

    private void refreshModuleButtons() {
        ModuleType[] types = ModuleType.values();
        int visibleRow = 0;
        for (int i = 0; i < types.length; i++) {
            Button btn = moduleToggleButtons[i];
            if (btn == null) continue;
            ModuleType type = types[i];
            boolean installed = menu.isCoreLinked() && menu.isModuleInstalled(type);
            btn.visible = installed;
            btn.active = installed;
            if (installed) {
                btn.setY(topPos + 36 + visibleRow * 19);
                boolean enabled = menu.isModuleEnabled(type);
                btn.setMessage(Component.literal(getModuleShortName(type) + ": " + (enabled ? "§aВКЛ" : "§cВЫКЛ")));
                visibleRow++;
            }
        }
    }

    private void rebuildAllyButtons() {
        for (Button b : allyButtons) {
            removeWidget(b);
        }
        allyButtons.clear();
        if (!alliesTabOpen) return;

        int px = Math.max(4, leftPos - 116);
        int py = topPos + 28;
        int row = 0;
        for (NexusPackets.AllyEntry ally : allies) {
            if (row >= 6) break;
            Button b = addRenderableWidget(Button.builder(Component.literal("§c[-] §f" + ally.name()),
                    btn -> PacketDistributor.sendToServer(new NexusPackets.TerminalAllyPayload(menu.getCorePos(), ally.uuid(), false)))
                    .bounds(px + 6, py + row * 18, 118, 16).build());
            allyButtons.add(b);
            row++;
        }
        for (NexusPackets.AllyEntry cand : candidates) {
            if (row >= 9) break;
            Button b = addRenderableWidget(Button.builder(Component.literal("§a[+] §f" + cand.name()),
                    btn -> PacketDistributor.sendToServer(new NexusPackets.TerminalAllyPayload(menu.getCorePos(), cand.uuid(), true)))
                    .bounds(px + 6, py + row * 18, 118, 16).build());
            allyButtons.add(b);
            row++;
        }
    }

    private void sendAction(int id) {
        PacketDistributor.sendToServer(new NexusPackets.TerminalActionPayload(menu.getCorePos(), id));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (btnStrictWall != null) {
            btnStrictWall.setMessage(Component.literal(menu.isStrictWall() ? "Стена: Строго" : "Стена: Союзники"));
        }
        if (btnShieldToggle != null) {
            btnShieldToggle.setMessage(Component.literal(menu.isShieldActive() ? "§aЩит: ВКЛ" : "§cЩит: ВЫКЛ"));
        }
        if (btnSarcophagus != null) {
            btnSarcophagus.setMessage(Component.literal(menu.isSarcophagusActive() ? "§cСАРКОФ." : "§7Саркоф."));
        }
        if (btnSilentRunning != null) {
            btnSilentRunning.setMessage(Component.literal(menu.isSilentRunningActive() ? "§bТИШИНА" : "§7Тишина"));
        }
        if (btnSiege != null) {
            String siegeTxt = menu.isOverdriveSiege() ? "§cОВЕР-ОСАДА"
                    : (menu.isSiegeActive() ? "§6ОСАДА: ВКЛ" : "§6Осада");
            btnSiege.setMessage(Component.literal(siegeTxt));
        }
        refreshModuleButtons();
        refreshCircuitAndBreakerButtons();
        if (gridMapMode) {
            if (gridScanCooldown <= 0) {
                refreshGridData();
                gridScanCooldown = 10;
            } else {
                gridScanCooldown--;
            }
        }
    }

    private void refreshGridData() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        int range = Math.max(48, Math.max(menu.getRadius() + 24, 72));
        cachedGrid = TacticalTableScreen.scanThreatGrid(level, menu.getCorePos(), range);
    }

    private void refreshCircuitAndBreakerButtons() {
        boolean blackout = menu.isCoreLinked() && menu.isBlackoutActive();
        PowerCircuit[] circuits = PowerCircuit.values();
        String[] shortNames = {"Щит", "Обор", "Клим", "Пром"};
        for (int i = 0; i < circuits.length; i++) {
            Button btn = circuitButtons[i];
            if (btn == null) continue;
            btn.active = menu.isCoreLinked() && !blackout;
            boolean on = menu.isCoreLinked() && menu.isCircuitEnabled(circuits[i]);
            btn.setMessage(Component.literal(shortNames[i] + ": " + (on ? "§aВКЛ" : "§cOFF")));
        }
        if (btnBreakerA != null && btnBreakerB != null) {
            btnBreakerA.visible = blackout;
            btnBreakerB.visible = blackout;
            btnBreakerA.active = blackout && !menu.isSoloRestartActive();
            btnBreakerB.active = blackout && menu.isBreaker1Flipped() && !menu.isSoloRestartActive();
            if (menu.isSoloRestartActive()) {
                btnBreakerA.setMessage(Component.literal("§e" + menu.getBreakerTimerSec() + "с"));
                btnBreakerB.setMessage(Component.literal("§eЖДИТЕ"));
            } else {
                btnBreakerA.setMessage(Component.literal(menu.isBreaker1Flipped() ? "§aA: ВКЛ" : "§cРуб. A"));
                btnBreakerB.setMessage(Component.literal(menu.isBreaker1Flipped() ? "§eB (" + menu.getBreakerTimerSec() + "с)" : "§7Руб. B"));
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        // Main tactical dark slate frame with Create brass/cyan accents
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xF00B111A);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00D8FF);
        g.renderOutline(x + 2, y + 2, imageWidth - 4, imageHeight - 4, 0xFF284864);

        // Vertical dividers
        g.fill(x + 127, y + 6, x + 128, y + imageHeight - 6, 0xFF1F3852);
        g.fill(x + 407, y + 6, x + 408, y + imageHeight - 6, 0xFF1F3852);

        // Left Tactical Radar / Threat & Grid Map Display
        if (gridMapMode) {
            TacticalTableScreen.drawThreatGridMap(g, x + 8, y + 24, 114, 114, cachedGrid,
                    menu.isCoreLinked(), menu.getRadius(), menu.getShapeMode(), menu.isShieldActive(), radarBlips);
        } else {
            drawTacticalRadar(g, x + 8, y + 24, 114, 114);
        }

        // Modpack status card under radar
        g.fill(x + 8, y + 162, x + 122, y + 216, 0xFF101924);
        g.renderOutline(x + 8, y + 162, 114, 54, 0xFF26445F);

        // Module slots backdrop (3x3 grid for T0..T5)
        int tier = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, menu.getTier()));
        int unlocked = menu.isCoreLinked() ? BaseCoreBlockEntity.TIER_SLOTS[tier] : 0;
        for (int i = 0; i < unlocked; i++) {
            int col = i % 3;
            int row = i / 3;
            int sx = x + 339 + col * 19;
            int sy = y + 25 + row * 19;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF1A2535);
            g.renderOutline(sx, sy, 18, 18, 0xFF33AACC);
        }

        // Player inventory backdrop
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int sx = x + 187 + col * 18;
                int sy = y + 137 + row * 18;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF18202C);
                g.renderOutline(sx, sy, 18, 18, 0xFF2B3A4D);
            }
        }
        for (int col = 0; col < 9; col++) {
            int sx = x + 187 + col * 18;
            int sy = y + 195;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF18202C);
            g.renderOutline(sx, sy, 18, 18, 0xFF2B3A4D);
        }

        // Telemetry bars
        drawBar(g, x + 134, y + 26, 194, 11, menu.getCoreHp(), menu.getMaxCoreHp(), 0xFF22DD77, "HP Ядра");
        drawBar(g, x + 134, y + 40, 194, 11, menu.getShieldHp(), menu.getMaxShieldHp(), 0xFF00D8FF, "Щит");
        drawBar(g, x + 134, y + 54, 194, 11, menu.getEnergy(), menu.getMaxEnergy(), 0xFFEEDD33, "FE");
        drawBar(g, x + 134, y + 68, 194, 11, menu.getOverheatPct(), 100, 0xFFFF5533, "Нагрев");

        // Allies side panel
        if (alliesTabOpen) {
            int px = Math.max(4, x - 116);
            int py = y + 6;
            int pw = 130;
            int ph = 192;
            g.fill(px, py, px + pw, py + ph, 0xEE0D1520);
            g.renderOutline(px, py, pw, ph, 0xFF00D8FF);
        }
    }

    private void drawTacticalRadar(GuiGraphics g, int rx, int ry, int rw, int rh) {
        g.fill(rx, ry, rx + rw, ry + rh, 0xFF08131D);
        g.renderOutline(rx, ry, rw, rh, 0xFF206888);

        int cx = rx + rw / 2;
        int cy = ry + rh / 2;

        // Crosshair axes
        g.fill(cx, ry + 2, cx + 1, ry + rh - 2, 0x332080A0);
        g.fill(rx + 2, cy, rx + rw - 2, cy + 1, 0x332080A0);

        int maxRange = Math.max(16, menu.getRadius() + 20);
        int shieldPx = Math.max(8, Math.round((menu.getRadius() / (float) maxRange) * (rw * 0.46F)));

        // Shield boundary (circle or square)
        int domeColor = menu.isShieldActive() ? 0xAA00E5FF : 0x55FF4444;
        if (menu.getShapeMode() == 1) {
            g.renderOutline(cx - shieldPx, cy - shieldPx, shieldPx * 2, shieldPx * 2, domeColor);
        } else {
            for (int deg = 0; deg < 360; deg += 6) {
                double rad = Math.toRadians(deg);
                int px = cx + (int) Math.round(Math.cos(rad) * shieldPx);
                int py = cy + (int) Math.round(Math.sin(rad) * shieldPx);
                g.fill(px, py, px + 1, py + 1, domeColor);
            }
        }

        // Animated radar sweep line
        double sweep = ((System.currentTimeMillis() % 4000L) / 4000.0D) * Math.PI * 2.0D;
        for (int r = 4; r <= rw / 2 - 4; r += 3) {
            int sx = cx + (int) Math.round(Math.cos(sweep) * r);
            int sy = cy + (int) Math.round(Math.sin(sweep) * r);
            g.fill(sx, sy, sx + 1, sy + 1, 0x6600FFCC);
        }

        // Core center marker
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFF00FFFF);

        // Radar blips
        for (NexusPackets.RadarBlip b : radarBlips) {
            int bx = cx + Math.round((b.dx() / (float) maxRange) * (rw * 0.46F));
            int by = cy + Math.round((b.dz() / (float) maxRange) * (rh * 0.46F));
            bx = Math.max(rx + 3, Math.min(rx + rw - 4, bx));
            by = Math.max(ry + 3, Math.min(ry + rh - 4, by));
            int col = switch (b.kind()) {
                case 0 -> 0xFF33FF88; // open gate
                case 1 -> 0xFFFFAA22; // closed gate
                case 2 -> 0xFFFF4444; // hostile mob
                case 3 -> 0xFFFF44FF; // Spore/Hordes bio-threat
                default -> 0xFF55DDFF; // ally
            };
            g.fill(bx - 1, by - 1, bx + 2, by + 2, col);
        }
    }

    private void drawBar(GuiGraphics g, int x, int y, int w, int h, int val, int max, int color, String label) {
        g.fill(x, y, x + w, y + h, 0xFF141C24);
        float frac = max > 0 ? Math.max(0.0F, Math.min(1.0F, (float) val / max)) : 0.0F;
        int fw = Math.round((w - 2) * frac);
        if (fw > 0) {
            g.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, color);
        }
        g.renderOutline(x, y, w, h, 0xFF335577);
        int showVal = Math.min(val, max > 0 ? max : val);
        String txt = label.equals("FE") ? (label + ": " + fmtFe(showVal) + "/" + fmtFe(max)) : (label + ": " + showVal + "/" + max);
        g.drawString(font, txt, x + 4, y + 2, 0xFFFFFF, true);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    private static String fmtFe(int fe) {
        if (fe >= 1_000_000) return String.format("%.1fM", fe / 1_000_000.0F);
        if (fe >= 1_000) return String.format("%.1fk", fe / 1_000.0F);
        return String.valueOf(fe);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, gridMapMode
                ? Component.translatable("gui.basenexus.grid_map.short")
                : Component.literal("Радар периметра"), 10, 10, 0x00E5FF, false);

        String header = (menu.isRemoteMode() ? "КПК | " : "Ядро ")
                + (menu.isCoreLinked()
                ? ("T" + menu.getTier() + " (" + menu.getRadius() + "м, шл." + menu.getGateCount() + ")")
                : "не найдено");
        g.drawString(font, header, 134, 10, 0x00E5FF, false);
        g.drawString(font, "Модули", 340, 14, 0xAACCFF, false);
        g.drawString(font, "Тумблеры", 414, 24, 0x00E5FF, false);

        if (!menu.isCoreLinked() || menu.getInstalledModulesMask() == 0) {
            g.drawString(font, "Нет активных", 414, 40, 0x667788, false);
            g.drawString(font, "модулей", 414, 50, 0x667788, false);
        }

        // Modpack Threat & Integration Telemetry (bottom-left)
        int mobs = 0;
        int bio = 0;
        for (NexusPackets.RadarBlip b : radarBlips) {
            if (b.kind() == 2) mobs++;
            else if (b.kind() == 3) bio++;
        }
        g.drawString(font, "Угрозы: " + (mobs + bio) + (bio > 0 ? " §d(Био:" + bio + ")" : ""), 12, 166, 0xDDEEFF, false);
        boolean climateOn = menu.isModuleInstalled(ModuleType.CLIMATE) && menu.isModuleEnabled(ModuleType.CLIMATE);
        boolean cryoOn = menu.isModuleInstalled(ModuleType.CRYO) && menu.isModuleEnabled(ModuleType.CRYO);
        g.drawString(font, "Климат: " + (climateOn ? "§aАКТ" : "§7ВЫКЛ"), 12, 178, 0xDDEEFF, false);
        g.drawString(font, "Крио:   " + (cryoOn ? "§bАКТ" : "§7ВЫКЛ"), 12, 190, 0xDDEEFF, false);
        g.drawString(font, "Резерв: " + (menu.isBackupActive() ? ("§b" + menu.getBackupSec() + "с") : "§7ГОТОВ"), 12, 202, 0xDDEEFF, false);

        if (menu.isDestroyed()) {
            g.drawString(font, "§4УНИЧТОЖЕНО", 414, 198, 0xFF2222, false);
        } else if (menu.isBroken()) {
            g.drawString(font, "§cСЛОМАНО", 414, 198, 0xFF4444, false);
        } else if (menu.isUpgrading()) {
            int sec = menu.getUpgradeRemainingSec();
            String timeStr = String.format("%02d:%02d", sec / 60, sec % 60);
            g.drawString(font, "§bАпгрейд T" + menu.getUpgradingToTier() + ": " + menu.getUpgradeProgressPct() + "%", 414, 198, 0x44DDFF, false);
            g.drawString(font, "§e[" + timeStr + "]", 414, 208, 0xFFDD44, false);
        } else if (menu.isEmergencyRepairActive()) {
            g.drawString(font, "§aРЕМОНТ АКТ.", 414, 198, 0x44FFAA, false);
        } else if (menu.getOverheatCooldownSec() > 0) {
            g.drawString(font, "§cОХЛАЖД: " + menu.getOverheatCooldownSec() + "с", 414, 198, 0xFF8844, false);
        } else if (menu.isOverdriveSiege()) {
            g.drawString(font, "§cОВЕРДРАЙВ-ОСАДА", 414, 198, 0xFF5533, false);
        } else if (menu.isSiegeActive()) {
            g.drawString(font, "§6ОСАДНЫЙ РЕЖИМ", 414, 198, 0xFFAA22, false);
        } else if (menu.isOverloaded()) {
            g.drawString(font, "§eПЕРЕГРУЗКА", 414, 198, 0xFFAA22, false);
        } else if (menu.isBackupActive()) {
            g.drawString(font, "§bРЕЗЕРВ: " + menu.getBackupSec() + "с", 414, 198, 0x44DDFF, false);
        }

        if (alliesTabOpen) {
            g.drawString(font, "Союзники (" + allies.size() + ")", -110, 12, 0x00E5FF, false);
        }
    }
}
