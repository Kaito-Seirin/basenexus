package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.prologue.PrologueMeltdownDirector;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
import java.util.UUID;

/**
 * GeckoLib BlockEntity for Cryo-Pod capsules.
 * Animations match assets/basenexus/animations/block/cryo_pod.animation.json:
 *   - animation.cryo_pod.closed
 *   - animation.cryo_pod.opening
 *   - animation.cryo_pod.open
 */
public class CryoPodBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_CLOSED = RawAnimation.begin().thenLoop("animation.cryo_pod.closed");
    private static final RawAnimation ANIM_OPENING = RawAnimation.begin().thenPlayAndHold("animation.cryo_pod.opening");
    private static final RawAnimation ANIM_OPEN = RawAnimation.begin().thenLoop("animation.cryo_pod.open");
    private static final ResourceLocation CRYO_UNSEAL_ID = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "cryo_unseal");
    private static final int OPENING_DURATION_TICKS = 30;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private boolean open = false;
    private boolean opening = false;
    private boolean deceased = false;
    private int openingTicks = 0;
    private int podIndex = 1;
    @Nullable
    private UUID occupantUuid = null;

    public CryoPodBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.CRYO_POD_BE.get(), pos, state);
        if (state.hasProperty(CryoPodBlock.DECEASED)) {
            this.deceased = state.getValue(CryoPodBlock.DECEASED);
        }
    }

    public boolean isOpen() { return open; }
    public boolean isOpening() { return opening; }
    public boolean isDeceased() { return deceased; }
    public void setDeceased(boolean deceased) {
        this.deceased = deceased;
        if (deceased) {
            this.open = false;
            this.opening = false;
        }
        if (level instanceof ServerLevel sl) {
            syncBlockStates(sl, this.open);
        }
        markDirtyAndSync();
    }
    public int getPodIndex() { return podIndex; }
    public void setPodIndex(int idx) { this.podIndex = Math.max(1, Math.min(4, idx)); markDirtyAndSync(); }

    @Nullable
    public UUID getOccupantUuid() { return occupantUuid; }
    public void setOccupantUuid(@Nullable UUID uuid) { this.occupantUuid = uuid; markDirtyAndSync(); }

    public void triggerWakeup(@Nullable ServerPlayer player) {
        if (deceased || !(level instanceof ServerLevel sl)) return;
        if (player != null) {
            this.occupantUuid = player.getUUID();
        }
        if (!open) {
            open = true;
            opening = true;
            openingTicks = OPENING_DURATION_TICKS;
            syncBlockStates(sl, true);

            SoundEvent unseal = BuiltInRegistries.SOUND_EVENT.getOptional(CRYO_UNSEAL_ID).orElse(SoundEvents.IRON_DOOR_OPEN);
            sl.playSound(null, worldPosition, unseal, SoundSource.BLOCKS, 1.0F, 1.0F);
            sl.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.55F, 1.35F);

            Direction facing = getBlockState().getValue(CryoPodBlock.FACING);
            double fx = worldPosition.getX() + 0.5D + facing.getStepX() * 0.65D;
            double fz = worldPosition.getZ() + 0.5D + facing.getStepZ() * 0.65D;
            sl.sendParticles(ParticleTypes.SNOWFLAKE, fx, worldPosition.getY() + 1.1D, fz, 24, 0.35, 0.55, 0.35, 0.03);
            sl.sendParticles(ParticleTypes.CLOUD, fx, worldPosition.getY() + 0.4D, fz, 14, 0.4, 0.25, 0.4, 0.02);

            if (player != null) {
                PrologueSavedData data = PrologueSavedData.get(sl);
                if (data.isActiveRun()) {
                    data.markWoken(player.getUUID());
                }
                PrologueMeltdownDirector.emitSfx(sl, player, "cryo_unseal", worldPosition);
            }
            markDirtyAndSync();
        }
    }

    public void toggleOpen(@Nullable ServerPlayer player) {
        if (!(level instanceof ServerLevel sl)) return;
        if (!open) {
            triggerWakeup(player);
        } else {
            open = false;
            opening = false;
            openingTicks = 0;
            syncBlockStates(sl, false);
            sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.85F, 0.9F);
            markDirtyAndSync();
        }
    }

    public void setSealed() {
        if (!(level instanceof ServerLevel sl)) return;
        open = false;
        opening = false;
        openingTicks = 0;
        syncBlockStates(sl, false);
        markDirtyAndSync();
    }

    private void syncBlockStates(ServerLevel sl, boolean isOpen) {
        BlockState lower = sl.getBlockState(worldPosition);
        if (lower.is(BaseNexusMod.CRYO_POD_BLOCK.get())) {
            sl.setBlock(worldPosition, lower
                    .setValue(CryoPodBlock.OPEN, isOpen)
                    .setValue(CryoPodBlock.DECEASED, deceased), Block.UPDATE_ALL);
        }
        BlockPos upperPos = worldPosition.above();
        BlockState upper = sl.getBlockState(upperPos);
        if (upper.is(BaseNexusMod.CRYO_POD_BLOCK.get())
                && upper.getValue(CryoPodBlock.HALF) == DoubleBlockHalf.UPPER) {
            sl.setBlock(upperPos, upper
                    .setValue(CryoPodBlock.OPEN, isOpen)
                    .setValue(CryoPodBlock.DECEASED, deceased), Block.UPDATE_ALL);
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, CryoPodBlockEntity pod) {
        if (!(level instanceof ServerLevel sl)) return;
        if (pod.opening) {
            pod.openingTicks--;
            if (sl.getGameTime() % 3L == 0L) {
                Direction facing = state.getValue(CryoPodBlock.FACING);
                double fx = pos.getX() + 0.5D + facing.getStepX() * 0.55D;
                double fz = pos.getZ() + 0.5D + facing.getStepZ() * 0.55D;
                sl.sendParticles(ParticleTypes.SNOWFLAKE, fx, pos.getY() + 0.9D, fz, 4, 0.25, 0.45, 0.25, 0.015);
            }
            if (pod.openingTicks <= 0) {
                pod.opening = false;
                pod.markDirtyAndSync();
            }
        } else if (pod.open && sl.getGameTime() % 18L == 0L) {
            Direction facing = state.getValue(CryoPodBlock.FACING);
            double fx = pos.getX() + 0.5D + facing.getStepX() * 0.45D;
            double fz = pos.getZ() + 0.5D + facing.getStepZ() * 0.45D;
            sl.sendParticles(ParticleTypes.SNOWFLAKE, fx, pos.getY() + 0.55D, fz, 2, 0.2, 0.3, 0.2, 0.005);
        } else if (!pod.open && sl.getGameTime() % 28L == 0L) {
            sl.sendParticles(ParticleTypes.WHITE_ASH, pos.getX() + 0.5D, pos.getY() + 1.85D, pos.getZ() + 0.5D, 1, 0.25, 0.05, 0.25, 0.0);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "cryo_pod_ctrl", 4, state -> {
            if (opening) {
                return state.setAndContinue(ANIM_OPENING);
            }
            return state.setAndContinue(open ? ANIM_OPEN : ANIM_CLOSED);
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
        tag.putBoolean("Open", open);
        tag.putBoolean("Opening", opening);
        tag.putBoolean("Deceased", deceased);
        tag.putInt("OpeningTicks", openingTicks);
        tag.putInt("PodIndex", podIndex);
        if (occupantUuid != null) tag.putUUID("Occupant", occupantUuid);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        open = tag.getBoolean("Open");
        opening = tag.getBoolean("Opening");
        deceased = tag.getBoolean("Deceased");
        openingTicks = tag.getInt("OpeningTicks");
        podIndex = tag.contains("PodIndex") ? tag.getInt("PodIndex") : 1;
        occupantUuid = tag.hasUUID("Occupant") ? tag.getUUID("Occupant") : null;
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
