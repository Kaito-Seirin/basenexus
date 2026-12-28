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
 * GeckoLib BlockEntity for AriaServerRackBlock.
 * Animations: animation.aria_server_rack.idle / animation.aria_server_rack.damaged.
 */
public class AriaServerRackBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.aria_server_rack.idle");
    private static final RawAnimation ANIM_DAMAGED = RawAnimation.begin().thenLoop("animation.aria_server_rack.damaged");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private boolean damaged = false;

    public AriaServerRackBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ARIA_SERVER_RACK_BE.get(), pos, state);
        if (state.hasProperty(AriaServerRackBlock.DAMAGED)) {
            this.damaged = state.getValue(AriaServerRackBlock.DAMAGED);
        }
    }

    public boolean isDamaged() {
        return damaged;
    }

    public void setDamaged(boolean damaged) {
        this.damaged = damaged;
        if (level instanceof ServerLevel sl) {
            BlockState lower = sl.getBlockState(worldPosition);
            if (lower.is(BaseNexusMod.ARIA_SERVER_RACK_BLOCK.get())) {
                sl.setBlock(worldPosition, lower.setValue(AriaServerRackBlock.DAMAGED, damaged), Block.UPDATE_ALL);
            }
            BlockPos upperPos = worldPosition.above();
            BlockState upper = sl.getBlockState(upperPos);
            if (upper.is(BaseNexusMod.ARIA_SERVER_RACK_BLOCK.get())
                    && upper.getValue(AriaServerRackBlock.HALF) == DoubleBlockHalf.UPPER) {
                sl.setBlock(upperPos, upper.setValue(AriaServerRackBlock.DAMAGED, damaged), Block.UPDATE_ALL);
            }
        }
        markDirtyAndSync();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, AriaServerRackBlockEntity rack) {
        if (!(level instanceof ServerLevel sl) || !rack.damaged) return;
        long t = sl.getGameTime();
        if (t % 20L == 0L) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5D, pos.getY() + 1.15D, pos.getZ() + 0.5D,
                    4, 0.35D, 0.45D, 0.35D, 0.06D);
        }
        if (t % 34L == 0L) {
            sl.sendParticles(ParticleTypes.SMOKE,
                    pos.getX() + 0.5D, pos.getY() + 1.85D, pos.getZ() + 0.5D,
                    1, 0.18D, 0.08D, 0.18D, 0.01D);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "aria_rack_ctrl", 4,
                state -> state.setAndContinue(damaged ? ANIM_DAMAGED : ANIM_IDLE)));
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
        tag.putBoolean("Damaged", damaged);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        damaged = tag.getBoolean("Damaged");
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
