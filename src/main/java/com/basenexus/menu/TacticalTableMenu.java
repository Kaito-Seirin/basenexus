package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

public class TacticalTableMenu extends AbstractContainerMenu {
    private final BlockPos tablePos;
    private final ContainerData data;

    public TacticalTableMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), new SimpleContainerData(11));
    }

    public TacticalTableMenu(int id, Inventory inv, HoloTacticalTableBlockEntity be) {
        this(id, inv, be.getBlockPos(), be.dataAccess);
    }

    private TacticalTableMenu(int id, Inventory inv, BlockPos pos, ContainerData data) {
        super(BaseNexusMod.TACTICAL_TABLE_MENU.get(), id);
        this.tablePos = pos;
        this.data = data;
        addDataSlots(data);
    }

    public BlockPos getTablePos() { return tablePos; }
    public boolean isCoreLinked() { return data.get(0) != 0; }
    public int getTier() { return data.get(1); }
    public int getShieldHp() { return data.get(2); }
    public int getMaxShieldHp() { return Math.max(1, data.get(3)); }
    public int getEnergy() { return data.get(4); }
    public int getRadius() { return data.get(5); }
    public int getShapeMode() { return data.get(6); }
    public boolean isStealth() { return data.get(7) != 0; }
    public boolean isShieldActive() { return data.get(8) != 0; }
    public boolean isMiniDomeActive() { return data.get(9) != 0; }
    public int getGateCount() { return data.get(10); }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(tablePos.getX() + 0.5, tablePos.getY() + 0.5, tablePos.getZ() + 0.5) <= 144.0;
    }
}
