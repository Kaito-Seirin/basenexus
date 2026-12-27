package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.Locale;

public class NexusDummyBlockEntity extends BlockEntity {
    public enum DummyRole {
        PEDESTAL,
        CASING,
        PORT_FE,
        PORT_COOLANT,
        PORT_KINETIC,
        PORT_DATA,
        CONDUIT;

        public String getTranslationKey() {
            return "tooltip.basenexus.dummy_role." + name().toLowerCase(Locale.ROOT);
        }

        public static DummyRole fromString(String value) {
            if (value == null || value.isEmpty()) return CASING;
            try {
                return DummyRole.valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return CASING;
            }
        }
    }

    @Nullable
    private BlockPos masterPos;
    private DummyRole role = DummyRole.CASING;
    private Direction portFacing = Direction.NORTH;

    public NexusDummyBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.NEXUS_DUMMY_BE.get(), pos, state);
    }

    @Nullable
    public BlockPos getMasterPos() {
        return masterPos;
    }

    public DummyRole getRole() {
        return role;
    }

    public Direction getPortFacing() {
        return portFacing;
    }

    public boolean isEnergyPort() {
        return role == DummyRole.PORT_FE || role == DummyRole.CONDUIT;
    }

    public boolean isCoolantPort() {
        return role == DummyRole.PORT_COOLANT;
    }

    public boolean isKineticPort() {
        return role == DummyRole.PORT_KINETIC;
    }

    public boolean isDataPort() {
        return role == DummyRole.PORT_DATA;
    }

    public void setMasterPos(BlockPos masterPos) {
        setMaster(masterPos, this.role, this.portFacing);
    }

    public void setMaster(BlockPos masterPos, DummyRole role, Direction portFacing) {
        this.masterPos = masterPos.immutable();
        this.role = role != null ? role : DummyRole.CASING;
        this.portFacing = portFacing != null ? portFacing : Direction.NORTH;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void setRole(DummyRole role, Direction portFacing) {
        this.role = role != null ? role : DummyRole.CASING;
        this.portFacing = portFacing != null ? portFacing : Direction.NORTH;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Nullable
    public BlockEntity getMasterBlockEntity() {
        if (level == null || masterPos == null || !level.isLoaded(masterPos)) return null;
        BlockEntity be = level.getBlockEntity(masterPos);
        return (be != null && !be.isRemoved()) ? be : null;
    }

    public Component getUnifiedDisplayName() {
        BlockEntity master = getMasterBlockEntity();
        if (master instanceof BaseCoreBlockEntity core) {
            return core.getUnifiedDisplayName();
        }
        if (master instanceof OutpostNodeBlockEntity node) {
            return node.getUnifiedDisplayName();
        }
        if (master != null) {
            return master.getBlockState().getBlock().getName();
        }
        return getBlockState().getBlock().getName();
    }

    @Nullable
    public IEnergyStorage getDelegatedEnergyStorage(@Nullable Direction side) {
        BlockEntity master = getMasterBlockEntity();
        if (master instanceof BaseCoreBlockEntity core) return core.getEnergyStorage();
        if (master instanceof PowerRelayPoleBlockEntity pole) return pole.getEnergyStorage();
        if (master instanceof RelicGeneratorBlockEntity relic) return relic.getEnergyStorage();
        if (master instanceof DroneHangarBlockEntity hangar) return hangar.getEnergyStorage();
        if (master instanceof SensorRadarBlockEntity radar) return radar.getEnergyStorage();
        if (master instanceof DecontaminationChamberBlockEntity decon) return decon.getEnergyStorage();
        if (master instanceof SporeVivariumBlockEntity viv) return viv.getEnergyStorage();
        if (master instanceof OutpostNodeBlockEntity node) return node.getEnergyStorage();
        if (master instanceof IEnergyPortMaster portMaster) {
            return portMaster.isEnergyPortDummy(worldPosition) ? portMaster.getEnergyStorage() : null;
        }
        return null;
    }

    @Nullable
    public IFluidHandler getDelegatedFluidHandler(@Nullable Direction side) {
        BlockEntity master = getMasterBlockEntity();
        if (master instanceof BaseCoreBlockEntity core) {
            return (role == DummyRole.PORT_COOLANT || role == DummyRole.PEDESTAL || role == DummyRole.CONDUIT)
                    ? core.getFluidHandler() : null;
        }
        if (master instanceof CoreCoolingUnitBlockEntity unit) return unit.getFluidHandler();
        if (master instanceof DecontaminationChamberBlockEntity decon) return decon.getFluidHandler();
        return null;
    }

    @Nullable
    public IItemHandler getDelegatedItemHandler(@Nullable Direction side) {
        BlockEntity master = getMasterBlockEntity();
        if (master instanceof BaseCoreBlockEntity core) {
            return (role == DummyRole.PORT_DATA || role == DummyRole.PEDESTAL)
                    ? core.getItemHandler() : null;
        }
        return null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (masterPos != null) {
            tag.putInt("MasterX", masterPos.getX());
            tag.putInt("MasterY", masterPos.getY());
            tag.putInt("MasterZ", masterPos.getZ());
        }
        tag.putString("Role", role.name());
        tag.putString("PortFacing", portFacing.getSerializedName());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("MasterX")) {
            masterPos = new BlockPos(tag.getInt("MasterX"), tag.getInt("MasterY"), tag.getInt("MasterZ"));
        }
        role = DummyRole.fromString(tag.getString("Role"));
        Direction dir = Direction.byName(tag.getString("PortFacing"));
        portFacing = dir != null ? dir : Direction.NORTH;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
