package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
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
import java.util.UUID;

public class IffTransponderBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.iff_transponder.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.iff_transponder.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerUuid;
    @Nullable
    private BlockPos linkedCorePos;
    private boolean enabled = true;

    public IffTransponderBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.IFF_TRANSPONDER_BE.get(), pos, state);
    }

    public void configureOwner(Player player) {
        this.ownerUuid = player.getUUID();
        if (level instanceof ServerLevel sl) {
            BaseCoreBlockEntity nearest = BaseCoreRegistry.findNearestCore(sl, worldPosition, 256.0D);
            if (nearest != null && nearest.isOwnerOrAlly(player.getUUID())) {
                this.linkedCorePos = nearest.getBlockPos().immutable();
                sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.85F, 1.25F);
                sl.sendParticles(ParticleTypes.END_ROD,
                        worldPosition.getX() + 0.5D, worldPosition.getY() + 0.9D, worldPosition.getZ() + 0.5D,
                        12, 0.25, 0.35, 0.25, 0.03);
            }
        }
        markDirtyAndSync();
    }

    public void onInteract(Player player) {
        if (ownerUuid == null) {
            ownerUuid = player.getUUID();
        }
        boolean newlyLinked = false;
        if (linkedCorePos == null && level instanceof ServerLevel sl) {
            BaseCoreBlockEntity nearest = BaseCoreRegistry.findNearestCore(sl, worldPosition, 512.0D);
            if (nearest != null && nearest.isOwnerOrAlly(player.getUUID())) {
                linkedCorePos = nearest.getBlockPos().immutable();
                newlyLinked = true;
            }
        }
        enabled = !enabled;
        if (level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.7F, enabled ? 1.2F : 0.8F);
            if (enabled || newlyLinked) {
                sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.8F, 1.25F);
            }
            sl.sendParticles(ParticleTypes.END_ROD,
                    worldPosition.getX() + 0.5D, worldPosition.getY() + 0.9D, worldPosition.getZ() + 0.5D,
                    enabled ? 12 : 4, 0.25, 0.35, 0.25, 0.03);
        }
        Component coreStr = linkedCorePos != null
                ? Component.translatable("message.basenexus.iff.core_pos", linkedCorePos.getX(), linkedCorePos.getY(), linkedCorePos.getZ())
                : Component.translatable("message.basenexus.iff.auto");
        player.displayClientMessage(enabled
                ? Component.translatable("message.basenexus.iff.on", coreStr)
                : Component.translatable("message.basenexus.iff.off"), true);
        markDirtyAndSync();
    }

    public boolean isEnabled() {
        return enabled;
    }

    @Nullable
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    @Nullable
    public BlockPos getLinkedCorePos() {
        return linkedCorePos;
    }

    public boolean isAuthorizedFor(BaseCoreBlockEntity core) {
        if (!enabled || core == null) return false;
        if (linkedCorePos != null && linkedCorePos.equals(core.getBlockPos())) {
            return ownerUuid == null || core.isOwnerOrAlly(ownerUuid);
        }
        return ownerUuid != null && core.isOwnerOrAlly(ownerUuid);
    }

    private void markDirtyAndSync() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (ownerUuid != null) tag.putUUID("OwnerUuid", ownerUuid);
        if (linkedCorePos != null) tag.putLong("LinkedCore", linkedCorePos.asLong());
        tag.putBoolean("Enabled", enabled);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ownerUuid = tag.hasUUID("OwnerUuid") ? tag.getUUID("OwnerUuid") : null;
        linkedCorePos = tag.contains("LinkedCore") ? BlockPos.of(tag.getLong("LinkedCore")) : null;
        enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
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

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "iff_transponder_controller", 2,
                state -> state.setAndContinue(enabled ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
