package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

public class EnergyFloorPlateBlockEntity extends BlockEntity {
    public EnergyFloorPlateBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_FLOOR_PLATE_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyFloorPlateBlockEntity be) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 5L != 0L) return;

        BaseCoreBlockEntity core = PowerPylonBlockEntity.findReachableCore(sl, pos);
        if (core == null || core.getEnergyStored() <= 0) return;

        AABB box = new AABB(pos).inflate(0.5D, 1.5D, 0.5D);
        boolean chargedAny = false;
        for (Player p : sl.getEntitiesOfClass(Player.class, box)) {
            if (!core.isOwnerOrAlly(p.getUUID())) continue;
            for (ItemStack st : p.getInventory().items) {
                if (st.isEmpty()) continue;
                IEnergyStorage es = st.getCapability(Capabilities.EnergyStorage.ITEM, null);
                if (es != null && es.canReceive() && core.getEnergyStored() > 0) {
                    int avail = core.drawEnergy(1000);
                    int sent = es.receiveEnergy(avail, false);
                    if (avail > sent) core.receiveEnergy(avail - sent);
                    if (sent > 0) chargedAny = true;
                }
            }
        }
        if (chargedAny) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 4, 0.3, 0.1, 0.3, 0.02);
        }
    }
}
