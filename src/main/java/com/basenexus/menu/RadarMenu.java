package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.SensorRadarBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

public class RadarMenu extends AbstractContainerMenu {
    private final BlockPos radarPos;
    private final ContainerData data;

    public RadarMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), new SimpleContainerData(14));
    }

    public RadarMenu(int id, Inventory inv, SensorRadarBlockEntity be) {
        this(id, inv, be.getBlockPos(), be.dataAccess);
    }

    private RadarMenu(int id, Inventory inv, BlockPos pos, ContainerData data) {
        super(BaseNexusMod.RADAR_MENU.get(), id);
        this.radarPos = pos;
        this.data = data;
        addDataSlots(data);
    }

    public BlockPos getRadarPos() { return radarPos; }
    public int getHostileCount() { return data.get(0); }
    public int getIntruderPlayers() { return data.get(1); }
    public int getAllyCount() { return data.get(2); }
    public int getScanRadius() { return Math.max(32, data.get(3)); }
    public int getWaveDirIndex() { return data.get(4); }
    public int getSporeCount() { return data.get(5); }
    public int getFilterMode() { return data.get(6); }
    public boolean isSirenEnabled() { return data.get(7) != 0; }
    public boolean isCoreLinked() { return data.get(8) != 0; }
    public int getPoiType() { return data.get(9); }
    public int getPoiX() { return data.get(10); }
    public int getPoiZ() { return data.get(11); }
    public int getNearestHostileDist() { return data.get(12); }
    public int getWaveEtaSec() { return data.get(13); }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(radarPos.getX() + 0.5, radarPos.getY() + 0.5, radarPos.getZ() + 0.5) <= 144.0;
    }
}
