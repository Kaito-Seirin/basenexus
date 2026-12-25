package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ShieldGateBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

public class ShieldGateMenu extends AbstractContainerMenu {
    private final BlockPos gatePos;
    private final ContainerData data;

    public ShieldGateMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), new SimpleContainerData(10));
    }

    public ShieldGateMenu(int id, Inventory inv, ShieldGateBlockEntity gate) {
        this(id, inv, gate.getBlockPos(), gate.dataAccess);
    }

    private ShieldGateMenu(int id, Inventory inv, BlockPos pos, ContainerData data) {
        super(BaseNexusMod.SHIELD_GATE_MENU.get(), id);
        this.gatePos = pos;
        this.data = data;
        addDataSlots(data);
    }

    public BlockPos getGatePos() { return gatePos; }
    public int getGateWidth() { return Math.max(1, data.get(0)); }
    public int getGateHeight() { return Math.max(2, data.get(1)); }
    public boolean isAutoMode() { return data.get(2) != 0; }
    public boolean isOpen() { return data.get(3) != 0; }
    public int getPlacedRadius() { return data.get(4); }
    public int getShieldHp() { return (data.get(5) & 0xFFFF) | ((data.get(8) & 0xFFFF) << 16); }
    public int getMaxShieldHp() { return Math.max(1, (data.get(6) & 0xFFFF) | ((data.get(9) & 0xFFFF) << 16)); }
    public int getGateStyle() { return data.get(7); }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(gatePos.getX() + 0.5, gatePos.getY() + 0.5, gatePos.getZ() + 0.5) <= 64.0;
    }
}
