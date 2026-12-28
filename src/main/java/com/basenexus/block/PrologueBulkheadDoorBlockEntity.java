package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Lightweight BlockEntity for PrologueBulkheadDoorBlock.
 * Stores center-bottom anchorPos in NBT (auto-resolving from contiguous 3x3 doorway leaves
 * if unset!) and delegates setOpen/setLocked/setOpenRemote to the anchor BE so clicking
 * ANY of the 9 blocks opens/closes all 9 cleanly (never half-open!).
 */
public class PrologueBulkheadDoorBlockEntity extends BlockEntity {
    private boolean open = false;
    private boolean locked = true;
    @Nullable
    private BlockPos anchorPos = null;

    public PrologueBulkheadDoorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BE.get(), pos, state);
        if (state.hasProperty(PrologueBulkheadDoorBlock.OPEN)) {
            this.open = state.getValue(PrologueBulkheadDoorBlock.OPEN);
        }
        if (state.hasProperty(PrologueBulkheadDoorBlock.LOCKED)) {
            this.locked = state.getValue(PrologueBulkheadDoorBlock.LOCKED);
        }
    }

    public boolean isOpen() {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        return anchor != null && anchor != this ? anchor.open : open;
    }

    public boolean isLocked() {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        return anchor != null && anchor != this ? anchor.locked : locked;
    }

    @Nullable
    public BlockPos getAnchorPos() {
        return anchorPos;
    }

    public void setAnchorPos(BlockPos anchor) {
        this.anchorPos = anchor.immutable();
        setChanged();
    }

    public void setLocked(boolean locked) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.setLocked(locked);
            return;
        }
        if (this.locked == locked) return;
        this.locked = locked;
        syncStateAndLeaves(false);
    }

    public void setOpen(boolean open) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.setOpen(open);
            return;
        }
        if (this.open == open) return;
        this.open = open;
        syncStateAndLeaves(true);
    }

    public void setOpenRemote(boolean open) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.setOpenRemote(open);
            return;
        }
        this.open = open;
        this.locked = !open;
        syncStateAndLeaves(true);
    }

    public void unlockWithFeedback() {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.unlockWithFeedback();
            return;
        }
        if (!this.locked) return;
        this.locked = false;
        syncStateAndLeaves(false);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.45F);
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                    worldPosition.getX() + 0.5D, worldPosition.getY() + 1.5D, worldPosition.getZ() + 0.5D,
                    16, 0.8D, 0.8D, 0.8D, 0.05D);
        }
    }

    @Nullable
    private PrologueBulkheadDoorBlockEntity resolveAnchorEntity() {
        if (level == null || level.isClientSide) return this;
        BlockPos target = this.anchorPos != null ? this.anchorPos : detectAnchorFromContiguousLeaves();
        if (target == null || target.equals(this.worldPosition)) {
            if (this.anchorPos == null) {
                this.anchorPos = this.worldPosition.immutable();
                setChanged();
            }
            return this;
        }
        if (!level.isLoaded(target)) return this;
        if (level.getBlockEntity(target) instanceof PrologueBulkheadDoorBlockEntity be) {
            this.anchorPos = target.immutable();
            setChanged();
            return be;
        }
        return this;
    }

    /**
     * Walks down to bottom row and computes center column across contiguous bulkhead blocks
     * along FACING.getClockWise() so even pre-existing/untagged 3x3 doorways find the exact center-bottom anchor.
     */
    private BlockPos detectAnchorFromContiguousLeaves() {
        if (level == null) return worldPosition;
        BlockState self = level.getBlockState(worldPosition);
        if (!self.is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) return worldPosition;
        Direction side = self.getValue(PrologueBulkheadDoorBlock.FACING).getClockWise();
        Direction opp = side.getOpposite();

        BlockPos bottom = worldPosition;
        while (bottom.getY() > level.getMinBuildHeight()
                && level.getBlockState(bottom.below()).is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) {
            bottom = bottom.below();
        }
        BlockPos minSide = bottom;
        int stepsBack = 0;
        while (stepsBack < 4 && level.getBlockState(minSide.relative(opp)).is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) {
            minSide = minSide.relative(opp);
            stepsBack++;
        }
        BlockPos maxSide = bottom;
        int stepsFwd = 0;
        while (stepsFwd < 4 && level.getBlockState(maxSide.relative(side)).is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) {
            maxSide = maxSide.relative(side);
            stepsFwd++;
        }
        int totalOffset = stepsBack + stepsFwd;
        return minSide.relative(side, totalOffset / 2).immutable();
    }

    private void syncStateAndLeaves(boolean playSound) {
        setChanged();
        if (level == null || level.isClientSide) return;
        BlockState self = level.getBlockState(worldPosition);
        if (!self.is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) return;

        BlockPos center = this.anchorPos != null ? this.anchorPos : detectAnchorFromContiguousLeaves();
        this.anchorPos = center.immutable();
        Direction facing = self.getValue(PrologueBulkheadDoorBlock.FACING);
        Direction side = facing.getClockWise();

        // Update all 9 blocks strictly relative to the center-bottom anchor!
        for (int ds = -1; ds <= 1; ds++) {
            PrologueBulkheadDoorBlock.DoorPart part = (ds < 0)
                    ? PrologueBulkheadDoorBlock.DoorPart.LEFT
                    : (ds > 0 ? PrologueBulkheadDoorBlock.DoorPart.RIGHT : PrologueBulkheadDoorBlock.DoorPart.CENTER);
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos sibPos = center.relative(side, ds).above(dy);
                BlockState sibState = level.getBlockState(sibPos);
                if (!sibState.is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())) continue;
                BlockState updated = sibState
                        .setValue(PrologueBulkheadDoorBlock.OPEN, open)
                        .setValue(PrologueBulkheadDoorBlock.LOCKED, locked);
                if (updated.hasProperty(PrologueBulkheadDoorBlock.PART)) {
                    updated = updated.setValue(PrologueBulkheadDoorBlock.PART, part);
                }
                level.setBlock(sibPos, updated, Block.UPDATE_ALL);
                if (level.getBlockEntity(sibPos) instanceof PrologueBulkheadDoorBlockEntity sibBe) {
                    sibBe.anchorPos = center;
                    sibBe.open = open;
                    sibBe.locked = locked;
                    sibBe.setChanged();
                }
            }
        }
        if (playSound) {
            level.playSound(null, center,
                    open ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE,
                    SoundSource.BLOCKS, 1.15F, open ? 0.9F : 0.6F);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Open", open);
        tag.putBoolean("Locked", locked);
        if (anchorPos != null) {
            tag.putLong("AnchorPos", anchorPos.asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        open = tag.getBoolean("Open");
        locked = !tag.contains("Locked") || tag.getBoolean("Locked");
        anchorPos = tag.contains("AnchorPos") ? BlockPos.of(tag.getLong("AnchorPos")).immutable() : null;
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
