package com.basenexus.compat.create;

import com.basenexus.compat.TaczTurretsCompat;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Электро-кинетический привод турелей и арт-башен (НИКАКОГО «блютуза» — только физический кабель/столб или вал!):
 * - Принимает FE по физически подключённым кабелям / опорам ЛЭП и выдаёт вращение Create (0/16/32/64/128 RPM).
 * - Имеет встроенный 4-слотовый буфер боеприпасов (Capabilities.ItemHandler.BLOCK), из которого
 *   tacz_turrets (TurretEntity.collectAmmo()) напрямую подтягивает патроны!
 * - Автоматически забирает патроны из любых соседних сундуков/Create Vault/Sophisticated Storage рядом с пьедесталом.
 */
public class CreateKineticTurretPedestalBlockEntity extends GeneratingKineticBlockEntity {
    private static final int[] RPM_PRESETS = {0, 16, 32, 64, 128};

    private int rpmPresetIdx = 3; // Default 64 RPM
    private boolean powered = false;

    private final EnergyStorage energy = new EnergyStorage(32_000, 4_000, 0) {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int acc = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && acc > 0) setChanged();
            return acc;
        }
    };

    private final ItemStackHandler ammoBuffer = new ItemStackHandler(4) {
        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    public CreateKineticTurretPedestalBlockEntity(BlockEntityType<?> typeIn, BlockPos pos, BlockState state) {
        super(typeIn, pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return energy;
    }

    public IItemHandler getItemHandler() {
        return ammoBuffer;
    }

    public int getTargetRpm() {
        return RPM_PRESETS[Math.max(0, Math.min(RPM_PRESETS.length - 1, rpmPresetIdx))];
    }

    private int getTotalBufferedAmmo() {
        int total = 0;
        for (int i = 0; i < ammoBuffer.getSlots(); i++) {
            ItemStack st = ammoBuffer.getStackInSlot(i);
            if (!st.isEmpty()) total += st.getCount();
        }
        return total;
    }

    private List<IItemHandler> findAdjacentItemHandlers(ServerLevel sl) {
        List<IItemHandler> handlers = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos check = worldPosition.offset(dx, dy, dz);
                    if (!sl.isLoaded(check)) continue;
                    IItemHandler h = sl.getCapability(Capabilities.ItemHandler.BLOCK, check, null);
                    if (h != null && h != ammoBuffer && h.getSlots() > 0) {
                        handlers.add(h);
                    }
                }
            }
        }
        return handlers;
    }

    public void cycleTargetRpm(Player player) {
        rpmPresetIdx = (rpmPresetIdx + 1) % RPM_PRESETS.length;
        updateGeneratedRotation();
        setChanged();
        Component turretInfo = Component.empty();
        int adjContainers = 0;
        if (level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.7F, 1.1F);
            turretInfo = TaczTurretsCompat.describeTurretAt(sl, worldPosition);
            adjContainers = findAdjacentItemHandlers(sl).size();
        }
        int totalAmmo = getTotalBufferedAmmo();
        Component ammoInfo = adjContainers > 0
                ? Component.translatable("message.basenexus.pedestal.ammo_auto", totalAmmo, adjContainers)
                : Component.translatable("message.basenexus.pedestal.ammo_none", totalAmmo);
        Component pwr = Component.translatable(powered ? "message.basenexus.pedestal.power_ok" : "message.basenexus.pedestal.power_need");
        player.displayClientMessage(Component.translatable("message.basenexus.pedestal.status",
                getTargetRpm(), energy.getEnergyStored(), energy.getMaxEnergyStored(), pwr, ammoInfo, turretInfo), true);
    }

    @Override
    public float getGeneratedSpeed() {
        return powered ? getTargetRpm() : 0.0F;
    }

    @Override
    public float calculateAddedStressCapacity() {
        float cap = powered ? 32.0F : 0.0F;
        this.lastCapacityProvided = cap;
        return cap;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel sl)) return;

        int targetRpm = getTargetRpm();
        int feCost = targetRpm > 0 ? Math.max(8, Math.round(targetRpm * 1.4F)) : 0;

        // 1. Charge mounted tacz_turrets entity on top every 5 ticks (from physically received FE)
        if (sl.getGameTime() % 5L == 0L && energy.getEnergyStored() > 100) {
            int used = TaczTurretsCompat.chargeTurretAt(sl, worldPosition, Math.min(800, energy.getEnergyStored()));
            if (used > 0) {
                consumeInternal(used);
            }
        }

        // 2. Direct mechanical ammo feed every 20 ticks: pull compatible ammo from adjacent chests/vaults (within 2 blocks)
        //    and feed directly into any tacz_turrets mounted on top!
        if (sl.getGameTime() % 20L == 0L) {
            Entity turret = TaczTurretsCompat.findLowAmmoTurret(sl, worldPosition.above(), 2.2D, null);
            if (turret != null) {
                List<IItemHandler> localSources = new ArrayList<>();
                localSources.add(ammoBuffer);
                localSources.addAll(findAdjacentItemHandlers(sl));
                TaczTurretsCompat.refillTurretFromHandlers(turret, localSources, 32);
            }
        }

        boolean nextPowered = targetRpm > 0 && energy.getEnergyStored() >= feCost;
        if (nextPowered) {
            consumeInternal(feCost);
        }
        if (nextPowered != powered) {
            powered = nextPowered;
            updateGeneratedRotation();
            setChanged();
        }
    }

    private void consumeInternal(int amount) {
        if (amount <= 0) return;
        int next = Math.max(0, energy.getEnergyStored() - amount);
        energy.deserializeNBT(level.registryAccess(), net.minecraft.nbt.IntTag.valueOf(next));
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putInt("RpmIdx", rpmPresetIdx);
        tag.putBoolean("Powered", powered);
        tag.putInt("StoredFe", energy.getEnergyStored());
        tag.put("AmmoBuf", ammoBuffer.serializeNBT(registries));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains("RpmIdx")) rpmPresetIdx = tag.getInt("RpmIdx");
        powered = tag.getBoolean("Powered");
        if (tag.contains("StoredFe")) {
            energy.deserializeNBT(registries, net.minecraft.nbt.IntTag.valueOf(tag.getInt("StoredFe")));
        }
        if (tag.contains("AmmoBuf")) {
            ammoBuffer.deserializeNBT(registries, tag.getCompound("AmmoBuf"));
        }
    }
}
