package com.basenexus.menu;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.PrototypeAssemblyBenchBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

public class PrototypeAssemblyMenu extends AbstractContainerMenu {
    private final BlockPos benchPos;
    private final ContainerData data;

    public PrototypeAssemblyMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), new SimpleContainerData(3));
    }

    public PrototypeAssemblyMenu(int id, Inventory inv, PrototypeAssemblyBenchBlockEntity be) {
        this(id, inv, be.getBlockPos(), be.dataAccess);
    }

    private PrototypeAssemblyMenu(int id, Inventory inv, BlockPos pos, ContainerData data) {
        super(BaseNexusMod.PROTOTYPE_ASSEMBLY_BENCH_MENU.get(), id);
        this.benchPos = pos;
        this.data = data;
        addDataSlots(data);
    }

    public BlockPos getBenchPos() {
        return benchPos;
    }

    public int getCooldownTicks() {
        return data.get(0);
    }

    public boolean isCoreLinked() {
        return data.get(1) != 0;
    }

    public boolean isDepotLinked() {
        return data.get(2) != 0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(benchPos.getX() + 0.5D, benchPos.getY() + 0.5D, benchPos.getZ() + 0.5D) <= 144.0D;
    }
}
