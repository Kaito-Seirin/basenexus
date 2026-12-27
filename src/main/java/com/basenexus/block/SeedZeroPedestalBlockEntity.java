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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * GeckoLib BlockEntity for the V17 Seed-Zero Vault Pedestal.
 * Animations: animation.seed_zero_pedestal.{idle, unclamping, empty}.
 * Bone "mounted_case" is hidden cleanly once hasCase == false.
 */
public class SeedZeroPedestalBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.seed_zero_pedestal.loaded");
    private static final RawAnimation ANIM_UNCLAMPING = RawAnimation.begin().thenPlayAndHold("animation.seed_zero_pedestal.unclamping");
    private static final RawAnimation ANIM_EMPTY = RawAnimation.begin().thenLoop("animation.seed_zero_pedestal.empty");
    private static final int UNCLAMP_TICKS = 36;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private boolean hasCase = true;
    private boolean unclamping = false;
    private int unclampTicks = 0;

    public SeedZeroPedestalBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SEED_ZERO_PEDESTAL_BE.get(), pos, state);
        if (state.hasProperty(SeedZeroPedestalBlock.HAS_CASE)) {
            this.hasCase = state.getValue(SeedZeroPedestalBlock.HAS_CASE);
        }
    }

    public boolean hasCase() { return hasCase; }
    public boolean isUnclamping() { return unclamping; }

    public void releaseCase() {
        if (!hasCase || !(level instanceof ServerLevel sl)) return;
        hasCase = false;
        unclamping = true;
        unclampTicks = UNCLAMP_TICKS;

        BlockState bs = sl.getBlockState(worldPosition);
        if (bs.is(BaseNexusMod.SEED_ZERO_PEDESTAL_BLOCK.get()) && bs.getValue(SeedZeroPedestalBlock.HAS_CASE)) {
            sl.setBlock(worldPosition, bs.setValue(SeedZeroPedestalBlock.HAS_CASE, false), Block.UPDATE_ALL);
        }
        sl.playSound(null, worldPosition, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1.0F, 0.85F);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.9F, 1.35F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.25D, worldPosition.getZ() + 0.5D,
                22, 0.35, 0.35, 0.35, 0.08);
        markDirtyAndSync();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, SeedZeroPedestalBlockEntity ped) {
        if (!(level instanceof ServerLevel sl)) return;
        if (ped.unclamping) {
            ped.unclampTicks--;
            if (ped.unclampTicks <= 0) {
                ped.unclamping = false;
                ped.markDirtyAndSync();
            }
        } else if (ped.hasCase && sl.getGameTime() % 20L == 0L) {
            sl.sendParticles(ParticleTypes.END_ROD,
                    pos.getX() + 0.5D, pos.getY() + 1.35D, pos.getZ() + 0.5D,
                    2, 0.18, 0.15, 0.18, 0.01);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "seed_zero_pedestal_ctrl", 4, state -> {
            if (unclamping) return state.setAndContinue(ANIM_UNCLAMPING);
            return state.setAndContinue(hasCase ? ANIM_IDLE : ANIM_EMPTY);
        }));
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
        tag.putBoolean("HasCase", hasCase);
        tag.putBoolean("Unclamping", unclamping);
        tag.putInt("UnclampTicks", unclampTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        hasCase = !tag.contains("HasCase") || tag.getBoolean("HasCase");
        unclamping = tag.getBoolean("Unclamping");
        unclampTicks = tag.getInt("UnclampTicks");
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
