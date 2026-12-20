package com.basenexus.compat.create;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.SensorRadarBlockEntity;
import com.basenexus.block.TelemetryMonitorBlockEntity;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Create Display Link integration (#4): streams BaseNexus Core, Telemetry Monitor, and Radar data
 * directly onto Create Display Boards and Nixie Tubes.
 */
public class NexusDisplaySource extends DisplaySource {
    @Override
    public List<MutableComponent> provideText(DisplayLinkContext context, DisplayTargetStats stats) {
        List<MutableComponent> lines = new ArrayList<>();
        BlockEntity be = context.getSourceBlockEntity();
        if (be instanceof BaseCoreBlockEntity core) {
            lines.add(Component.literal("NEXUS T" + core.getTier() + (core.isSiegeMode() ? " [SIEGE]" : "")));
            lines.add(Component.literal("HP: " + Math.round(core.getCoreHp()) + "/" + Math.round(core.getMaxCoreHp())));
            lines.add(Component.literal("SHIELD: " + Math.round(core.getShieldHp()) + "/" + Math.round(core.getMaxShieldHp())));
            lines.add(Component.literal("FE: " + (core.getEnergyStored() / 1000) + "k/" + (core.getMaxEnergy() / 1000) + "k"));
            lines.add(Component.literal("RTS QUEUE: " + core.getDroneBuildQueue().size()));
        } else if (be instanceof TelemetryMonitorBlockEntity mon) {
            lines.add(Component.literal("TELEMETRY T" + mon.getCoreTier() + (mon.isAlarmActive() ? " [ALARM]" : "")));
            lines.add(Component.literal("SHIELD: " + Math.round(mon.getShieldPct() * 100) + "% | FE: " + Math.round(mon.getFePct() * 100) + "%"));
            lines.add(Component.literal("THREATS: " + mon.getThreatCount() + " | RTS: " + mon.getQueueCount()));
        } else if (be instanceof SensorRadarBlockEntity radar) {
            lines.add(Component.literal("RADAR T" + radar.getRadarTier() + " R=" + radar.dataAccess.get(3) + "m"));
            lines.add(Component.literal("HOSTILES: " + radar.dataAccess.get(0) + " SPORE: " + radar.dataAccess.get(5)));
            lines.add(Component.literal("INTRUDERS: " + radar.dataAccess.get(1) + " ETA: " + radar.dataAccess.get(13) + "s"));
        } else {
            lines.add(Component.literal("NEXUS LINK STANDBY"));
        }
        return lines;
    }

    @Override
    public int getPassiveRefreshTicks() {
        return 40;
    }
}
