package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.SelfDestructSequence;
import com.basenexus.config.BaseNexusConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

import java.util.List;

@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSelfDestructHud {
    private ClientSelfDestructHud() {}

    @SubscribeEvent
    public static void onRenderGuiPost(RenderGuiLayerEvent.Post event) {
        if (!BaseNexusConfig.SHOW_TELEMETRY_HUD.get()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (mc.level == null || player == null || mc.options.hideGui) return;

        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(mc.level);
        if (cores.isEmpty()) return;

        BaseCoreBlockEntity activeCore = null;
        double bestDistSq = 180.0D * 180.0D;
        for (BaseCoreBlockEntity core : cores) {
            SelfDestructSequence sd = core.getSelfDestruct();
            if (!sd.isActive() && !sd.isArmed()) continue;
            double dSq = core.getBlockPos().distToCenterSqr(player.getX(), player.getY(), player.getZ());
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                activeCore = core;
            }
        }
        if (activeCore == null) return;

        SelfDestructSequence sd = activeCore.getSelfDestruct();
        GuiGraphics g = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int barW = 248;
        int barH = 34;
        int x = (sw - barW) / 2;
        int y = 44; // Positioned cleanly below Jade's top-center block tooltip

        float beat = sd.isActive() ? sd.getBeatPulse(mc.level.getGameTime()) : 0.0F;
        int borderCol;
        if (sd.isActive()) {
            int gChan = (int) (34 + beat * 115);
            int bChan = (int) (10 + beat * 24);
            borderCol = (0xFF << 24) | (0xFF << 16) | (gChan << 8) | bChan;
        } else {
            borderCol = 0xFFFFCC00;
        }

        int bgAlpha = sd.isActive() ? (0xBB + (int) (beat * 0x26)) : 0xCC;
        int bgCol = (bgAlpha << 24) | ((0x16 + (int) (beat * 0x24)) << 16) | (0x04 << 8) | 0x04;
        g.fill(x, y, x + barW, y + barH, bgCol);
        g.renderOutline(x, y, barW, barH, borderCol);

        if (sd.isActive()) {
            int ticksLeft = sd.getTicksRemaining();
            int totalSec = Math.max(0, (ticksLeft + 19) / 20);
            int min = totalSec / 60;
            int sec = totalSec % 60;
            float progress = sd.getProgress();
            float overcharge = sd.getShieldOvercharge();
            int shieldPct = overcharge > 1.01F
                    ? Math.round(overcharge * 100.0F)
                    : Math.round(sd.getShieldIntegrity() * 100.0F);

            int fillW = (int) ((barW - 8) * progress);
            g.fill(x + 4, y + 25, x + 4 + fillW, y + 30, borderCol);
            g.fill(x + 4 + fillW, y + 25, x + barW - 4, y + 30, 0x44331111);

            String label = String.format("⚠ САМОЛИКВИДАЦИЯ [%s] T-%02d:%02d", sd.getPhase().name(), min, sec);
            g.drawCenteredString(mc.font, label, sw / 2, y + 4, 0xFF5533);

            String shieldStr = overcharge > 1.01F
                    ? "§6Щит: " + shieldPct + "% (ПЕРЕГРУЗ x2)"
                    : "§cЩит: " + shieldPct + "% (РАСПАД)";
            String sub = ticksLeft <= SelfDestructSequence.ABORT_LOCK_TICKS
                    ? "§4ОТМЕНА ЗАБЛОКИРОВАНА §7| " + shieldStr
                    : shieldStr + " §7| §aОтмена до T-15с";
            g.drawCenteredString(mc.font, sub, sw / 2, y + 14, 0xFFDDBB);
        } else {
            g.drawCenteredString(mc.font, "⚠ ЯДРО ВЗВЕДЕНО: ПОДТВЕРДИТЕ ЛИКВИДАЦИЮ", sw / 2, y + 12, 0xFFCC22);
        }
    }
}
