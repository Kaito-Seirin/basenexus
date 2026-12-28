package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * GeckoLib BlockEntity for VirexSpecimenTankBlock.
 * Animations: animation.virex_specimen_tank.idle / animation.virex_specimen_tank.breached.
 */
public class VirexSpecimenTankBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.virex_specimen_tank.idle");
    private static final RawAnimation ANIM_BREACHED = RawAnimation.begin().thenLoop("animation.virex_specimen_tank.breached");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private boolean breached = false;

    public VirexSpecimenTankBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.VIREX_SPECIMEN_TANK_BE.get(), pos, state);
        if (state.hasProperty(VirexSpecimenTankBlock.BREACHED)) {
            this.breached = state.getValue(VirexSpecimenTankBlock.BREACHED);
        }
    }

    public boolean isBreached() {
        return breached;
    }

    public void setBreached(boolean breached) {
        this.breached = breached;
        if (level instanceof ServerLevel sl) {
            BlockState lower = sl.getBlockState(worldPosition);
            if (lower.is(BaseNexusMod.VIREX_SPECIMEN_TANK_BLOCK.get())) {
                sl.setBlock(worldPosition, lower.setValue(VirexSpecimenTankBlock.BREACHED, breached), Block.UPDATE_ALL);
            }
            BlockPos upperPos = worldPosition.above();
            BlockState upper = sl.getBlockState(upperPos);
            if (upper.is(BaseNexusMod.VIREX_SPECIMEN_TANK_BLOCK.get())
                    && upper.getValue(VirexSpecimenTankBlock.HALF) == DoubleBlockHalf.UPPER) {
                sl.setBlock(upperPos, upper.setValue(VirexSpecimenTankBlock.BREACHED, breached), Block.UPDATE_ALL);
            }
        }
        markDirtyAndSync();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, VirexSpecimenTankBlockEntity tank) {
        if (!(level instanceof ServerLevel sl)) return;
        long t = sl.getGameTime();
        if (tank.breached) {
            if (t % 12L == 0L) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                        pos.getX() + 0.5D, pos.getY() + 1.05D, pos.getZ() + 0.5D,
                        3, 0.35D, 0.55D, 0.35D, 0.02D);
            }
            if (t % 30L == 0L) {
                sl.sendParticles(ParticleTypes.DRIPPING_OBSIDIAN_TEAR,
                        pos.getX() + 0.5D, pos.getY() + 0.75D, pos.getZ() + 0.5D,
                        1, 0.25D, 0.2D, 0.25D, 0.0D);
            }
        } else if (t % 26L == 0L) {
            sl.sendParticles(ParticleTypes.WARPED_SPORE,
                    pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                    2, 0.18D, 0.45D, 0.18D, 0.01D);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "virex_tank_ctrl", 4,
                state -> state.setAndContinue(breached ? ANIM_BREACHED : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Breached", breached);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        breached = tag.getBoolean("Breached");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
