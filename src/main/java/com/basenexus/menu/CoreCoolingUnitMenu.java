package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;

public class CoreCoolingUnitMenu extends AbstractContainerMenu {
    private final BlockPos unitPos;
    private final ContainerData data;

    public CoreCoolingUnitMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), new SimpleContainer(2), new SimpleContainerData(6));
    }

    public CoreCoolingUnitMenu(int id, Inventory inv, CoreCoolingUnitBlockEntity unit) {
        this(id, inv, unit.getBlockPos(), unit.getBucketSlots(), unit.dataAccess);
    }

    private CoreCoolingUnitMenu(int id, Inventory inv, BlockPos pos, Container slots, ContainerData data) {
        super(BaseNexusMod.CORE_COOLING_UNIT_MENU.get(), id);
        this.unitPos = pos;
        this.data = data;
        addDataSlots(data);

        // Slot 0: Fluid container input (e.g. Water Bucket / TFMG Cooling Fluid Bucket)
        addSlot(new Slot(slots, 0, 26, 44) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getCapability(Capabilities.FluidHandler.ITEM) != null;
            }
        });
        // Slot 1: Empty container output
        addSlot(new Slot(slots, 1, 26, 78) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });

        // Player inventory (3 rows)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 32 + col * 18, 118 + row * 18));
            }
        }
        // Player hotbar
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 32 + col * 18, 176));
        }
    }

    public BlockPos getUnitPos() { return unitPos; }
    public int getFluidAmount() { return data.get(0); }
    public int getFluidCapacity() { return Math.max(1, data.get(1)); }
    public int getFluidKind() { return data.get(2); }
    public int getCoreOverheatPct() { return data.get(3); }
    public int getCoreCooldownSec() { return data.get(4); }
    public boolean isCoolingActive() { return data.get(5) != 0; }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack ret = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack st = slot.getItem();
            ret = st.copy();
            if (index < 2) {
                if (!moveItemStackTo(st, 2, 38, true)) return ItemStack.EMPTY;
            } else {
                if (st.getCapability(Capabilities.FluidHandler.ITEM) != null) {
                    if (!moveItemStackTo(st, 0, 1, false)) return ItemStack.EMPTY;
                } else {
                    return ItemStack.EMPTY;
                }
            }
            if (st.isEmpty()) slot.set(ItemStack.EMPTY);
            else slot.setChanged();
        }
        return ret;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(unitPos.getX() + 0.5, unitPos.getY() + 0.5, unitPos.getZ() + 0.5) <= 64.0;
    }
}
