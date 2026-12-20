package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

public class EnergyCollectorBlockEntity extends BlockEntity {
    public static final int MAX_CLUSTER_SIZE = 32;

    private int lastFe = 0;
    private int lastClusterSize = 1;
    private String lastTarget = "Ожидание";

    public EnergyCollectorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_COLLECTOR_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
    }

    public int getLastFe() { return lastFe; }
    public int getClusterSize() { return lastClusterSize; }
    public String getLastTarget() { return lastTarget; }

    public double getSynergyMultiplier(int size) {
        return 1.0D + 0.15D * Math.max(0, size - 1);
    }

    public List<EnergyCollectorBlockEntity> getCluster() {
        if (level == null) return List.of(this);
        List<EnergyCollectorBlockEntity> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(worldPosition);
        visited.add(worldPosition);

        while (!queue.isEmpty() && result.size() < MAX_CLUSTER_SIZE) {
            BlockPos cur = queue.poll();
            if (!level.isLoaded(cur)) continue;
            if (level.getBlockEntity(cur) instanceof EnergyCollectorBlockEntity col && !col.isRemoved()) {
                result.add(col);
                for (Direction d : Direction.values()) {
                    BlockPos next = cur.relative(d);
                    if (visited.add(next) && level.isLoaded(next) && level.getBlockEntity(next) instanceof EnergyCollectorBlockEntity) {
                        queue.add(next);
                    }
                }
            }
        }
        return result;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyCollectorBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;

        int clusterSize = be.getCluster().size();
        be.lastClusterSize = clusterSize;
        double mult = be.getSynergyMultiplier(clusterSize);

        boolean sky = sl.canSeeSky(pos.above());
        int baseFe = sky ? (sl.isDay() ? 55 : 18) : 10;
        if (sl.isThundering()) baseFe += 35;
        int fe = (int) Math.round(baseFe * mult);
        be.lastFe = fe;

        int remaining = fe;
        StringBuilder target = new StringBuilder();

        // 1. Charge nearby Nexus Capacitor cluster first if within 16 blocks
        NexusCapacitorBlockEntity cap = NexusCapacitorBlockEntity.findNearestCapacitor(sl, pos, 16.0D);
        if (cap != null) {
            int sent = cap.receiveClusterEnergy(remaining);
            remaining -= sent;
            if (sent > 0) target.append("Накопитель");
        }

        // 2. Send remaining (or all) FE to reachable Base Core (direct cable range OR relayed via Power Pylons)
        BaseCoreBlockEntity core = PowerPylonBlockEntity.findReachableCore(sl, pos);
        boolean inCableRange = core != null;
        if (remaining > 0 && inCableRange) {
            int sent = core.receiveEnergy(remaining);
            remaining -= sent;
            if (sent > 0) {
                if (!target.isEmpty()) target.append(" + ");
                target.append("Ядро");
            }
        }

        if (!target.isEmpty()) {
            be.lastTarget = target.toString();
        } else if (cap != null || inCableRange) {
            be.lastTarget = "Заполнено";
        } else {
            BaseCoreBlockEntity nearest = ShieldGateBlockEntity.findNearestCore(sl, pos, 96.0D);
            be.lastTarget = nearest != null
                    ? "Вне радиуса (" + nearest.getCableRange() + "м) — поставьте ЛЭП"
                    : "Нет цели";
        }
    }
}
