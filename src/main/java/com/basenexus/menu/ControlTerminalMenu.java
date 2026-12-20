package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.PowerCircuit;
import com.basenexus.item.BaseModuleItem;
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
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;

public class ControlTerminalMenu extends AbstractContainerMenu {
    private final BlockPos corePos;
    private final boolean remoteMode;
    private final Container modules;
    private final ContainerData data;

    public ControlTerminalMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, resolveCore(inv, buf.readBlockPos()), buf.readBoolean(), new SimpleContainerData(29));
    }

    public ControlTerminalMenu(int id, Inventory inv, @Nullable BaseCoreBlockEntity core, boolean remoteMode) {
        this(id, inv, core, remoteMode, createCoreData(core));
    }

    private ControlTerminalMenu(int id, Inventory inv, @Nullable BaseCoreBlockEntity core, boolean remoteMode, ContainerData data) {
        super(BaseNexusMod.CONTROL_TERMINAL_MENU.get(), id);
        this.corePos = core != null ? core.getBlockPos() : BlockPos.ZERO;
        this.remoteMode = remoteMode;
        this.modules = core != null ? core.getModules() : new SimpleContainer(9);
        this.data = data;
        addDataSlots(data);

        // 9 Module slots in a 3x3 grid (locked/unlocked by core tier: T0=1, T1=2, T2=4, T3=6, T4=8, T5=9)
        for (int i = 0; i < 9; i++) {
            final int slotIdx = i;
            int col = i % 3;
            int row = i / 3;
            int sx = 340 + col * 19;
            int sy = 26 + row * 19;
            addSlot(new Slot(modules, i, sx, sy) {
                @Override
                public boolean isActive() {
                    if (!isCoreLinked()) return false;
                    int tier = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, data.get(1)));
                    return slotIdx < BaseCoreBlockEntity.TIER_SLOTS[tier];
                }

                @Override
                public boolean mayPlace(ItemStack stack) {
                    if (!isActive() || !(stack.getItem() instanceof BaseModuleItem bm)) return false;
                    BaseModuleItem.ModuleType candidate = bm.getModuleType();
                    for (int j = 0; j < modules.getContainerSize(); j++) {
                        ItemStack existing = modules.getItem(j);
                        if (!existing.isEmpty() && existing.getItem() instanceof BaseModuleItem ebm) {
                            if (BaseCoreBlockEntity.areModulesIncompatible(candidate, ebm.getModuleType())) {
                                return false;
                            }
                        }
                    }
                    return true;
                }
            });
        }

        // Player inventory (3 rows + hotbar)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 188 + col * 18, 138 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 188 + col * 18, 196));
        }
    }

    @Nullable
    private static BaseCoreBlockEntity resolveCore(Inventory inv, BlockPos pos) {
        if (pos.equals(BlockPos.ZERO)) return null;
        BlockEntity be = inv.player.level().getBlockEntity(pos);
        return be instanceof BaseCoreBlockEntity core ? core : null;
    }

    private static ContainerData createCoreData(@Nullable BaseCoreBlockEntity core) {
        return new ContainerData() {
            @Override
            public int get(int idx) {
                return core != null ? core.getTerminalData(idx) : 0;
            }

            @Override
            public void set(int idx, int val) {}

            @Override
            public int getCount() {
                return 29;
            }
        };
    }

    public BlockPos getCorePos() { return corePos; }
    public boolean isRemoteMode() { return remoteMode; }
    public ContainerData getData() { return data; }

    private int getInt32(int loIdx, int hiIdx) {
        return (data.get(hiIdx) << 16) | (data.get(loIdx) & 0xFFFF);
    }

    public boolean isCoreLinked() { return data.get(0) != 0; }
    public int getTier() { return data.get(1); }
    public int getCoreHp() { return getInt32(2, 18); }
    public int getMaxCoreHp() { return Math.max(1, getInt32(3, 19)); }
    public int getShieldHp() { return getInt32(4, 20); }
    public int getMaxShieldHp() { return Math.max(1, getInt32(5, 21)); }
    public int getEnergy() { return getInt32(6, 22); }
    public int getMaxEnergy() { return Math.max(1, getInt32(7, 23)); }
    public int getRadius() { return data.get(8); }
    public int getShapeMode() { return data.get(9); }
    public int getFlags() { return data.get(10); }
    public boolean isShieldActive() { return (getFlags() & 1) != 0; }
    public boolean isBroken() { return (getFlags() & 2) != 0; }
    public boolean isStrictWall() { return (getFlags() & 4) != 0; }
    public boolean isOverloaded() { return (getFlags() & 8) != 0; }
    public boolean isBackupActive() { return (getFlags() & 16) != 0; }
    public boolean hasOverdrive() { return (getFlags() & 32) != 0; }
    public boolean isDestroyed() { return (getFlags() & 128) != 0; }
    public boolean isEmergencyRepairActive() { return (getFlags() & 256) != 0; }
    public boolean isSiegeActive() { return (getFlags() & 512) != 0; }
    public boolean isOverdriveSiege() { return isSiegeActive() && hasOverdrive(); }
    public boolean isSarcophagusActive() { return (getFlags() & 1024) != 0; }
    public boolean isSilentRunningActive() { return (getFlags() & 2048) != 0; }
    public int getOverheatPct() { return data.get(11); }
    public int getOverheatCooldownSec() { return data.get(12); }
    public int getBackupSec() { return data.get(13); }
    public int getGateCount() { return data.get(14); }
    public int getAllyCount() { return data.get(15); }
    public int getInstalledModulesMask() { return data.get(16); }
    public int getEnabledModulesMask() { return data.get(17); }
    public boolean isModuleInstalled(BaseModuleItem.ModuleType type) { return (getInstalledModulesMask() & (1 << type.ordinal())) != 0; }
    public boolean isModuleEnabled(BaseModuleItem.ModuleType type) { return (getEnabledModulesMask() & (1 << type.ordinal())) != 0; }

    public int getPowerStatusMask() { return data.get(24); }
    public boolean isBlackoutActive() { return (getPowerStatusMask() & 16) != 0; }
    public boolean isCircuitEnabled(PowerCircuit c) { return !isBlackoutActive() && (getPowerStatusMask() & c.bit()) != 0; }
    public boolean isBreaker1Flipped() { return (getPowerStatusMask() & 32) != 0; }
    public boolean isBreaker2Flipped() { return (getPowerStatusMask() & 64) != 0; }
    public boolean isSoloRestartActive() { return (getPowerStatusMask() & 128) != 0; }
    public int getBreakerTimerSec() { return data.get(25); }
    public int getUpgradingToTier() { return data.get(26); }
    public int getUpgradeRemainingSec() { return data.get(27); }
    public int getUpgradeProgressPct() { return data.get(28); }
    public boolean isUpgrading() { return getUpgradingToTier() > 0; }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack orig = slot.getItem();
        ItemStack copy = orig.copy();
        if (index < 9) {
            if (!moveItemStackTo(orig, 9, 45, true)) return ItemStack.EMPTY;
        } else {
            if (!moveItemStackTo(orig, 0, 9, false)) return ItemStack.EMPTY;
        }
        if (orig.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        if (remoteMode) return true;
        return player.distanceToSqr(corePos.getX() + 0.5, corePos.getY() + 0.5, corePos.getZ() + 0.5) <= 144.0;
    }
}
