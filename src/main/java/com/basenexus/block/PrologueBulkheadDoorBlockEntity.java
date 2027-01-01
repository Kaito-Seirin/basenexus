package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lightweight BlockEntity for PrologueBulkheadDoorBlock.
 * Stores center-bottom anchorPos in NBT (auto-resolving from contiguous 3x3 doorway leaves
 * if unset!) and delegates setOpen/setLocked/setOpenRemote to the anchor BE so clicking
 * ANY of the 9 blocks opens/closes all 9 cleanly (never half-open!).
 */
public class PrologueBulkheadDoorBlockEntity extends BlockEntity {
    private static final int PRY_DURATION_BARE = 48; // 2.4s bare-handed
    private static final int PRY_DURATION_TOOL = 24; // 1.2s with thermal cutter / pickaxe
    private static final long PRY_TIMEOUT_TICKS = 12L;
    private static final SoundEvent BULKHEAD_PRY_SFX = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "bulkhead_pry"));
    private static final Map<ResourceKey<Level>, Set<BlockPos>> ACTIVE_PRY_ANCHORS = new HashMap<>();

    private boolean open = false;
    private boolean locked = true;
    private boolean unpoweredJammed = false;
    @Nullable
    private BlockPos anchorPos = null;
    @Nullable
    private UUID pryPlayerUuid = null;
    private int pryTicks = 0;
    private int pryRequiredTicks = PRY_DURATION_BARE;
    private long pryLastHeartbeatTick = 0L;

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

    public boolean isUnpoweredJammed() {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        return anchor != null && anchor != this ? anchor.unpoweredJammed : unpoweredJammed;
    }

    public void setUnpoweredJammed(boolean jammed) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.setUnpoweredJammed(jammed);
            return;
        }
        this.unpoweredJammed = jammed;
        if (jammed) {
            this.locked = true;
            this.open = false;
        }
        syncStateAndLeaves(false);
    }

    /**
     * Server-authoritative manual pry-open heartbeat for post-ESCAPED unpowered jammed bulkheads.
     */
    public void handlePryHeartbeat(ServerLevel sl, ServerPlayer sp) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.handlePryHeartbeat(sl, sp);
            return;
        }
        if (!this.unpoweredJammed || this.open) return;
        long now = sl.getGameTime();
        if (this.pryPlayerUuid == null || !this.pryPlayerUuid.equals(sp.getUUID())
                || (now - this.pryLastHeartbeatTick) > PRY_TIMEOUT_TICKS) {
            this.pryPlayerUuid = sp.getUUID();
            this.pryTicks = 0;
            this.pryRequiredTicks = hasPryTool(sp) ? PRY_DURATION_TOOL : PRY_DURATION_BARE;
            this.pryLastHeartbeatTick = now;
            ACTIVE_PRY_ANCHORS.computeIfAbsent(sl.dimension(), k -> new HashSet<>())
                    .add(this.worldPosition.immutable());
            sl.playSound(null, worldPosition, BULKHEAD_PRY_SFX, SoundSource.BLOCKS, 1.0F, 1.0F);
            com.basenexus.prologue.PrologueMeltdownDirector.emitEffectPlayer(
                    sl, sp, "bulkhead_pry_start", this.pryRequiredTicks, 1.0F);
            sp.displayClientMessage(Component.translatable("message.basenexus.bulkhead.pry_start"), true);
        } else {
            this.pryLastHeartbeatTick = now;
        }
    }

    public void finishPry(ServerLevel sl, @Nullable ServerPlayer sp) {
        PrologueBulkheadDoorBlockEntity anchor = resolveAnchorEntity();
        if (anchor != null && anchor != this) {
            anchor.finishPry(sl, sp);
            return;
        }
        this.pryPlayerUuid = null;
        this.pryTicks = 0;
        removeActivePry(sl.dimension(), this.worldPosition);
        this.unpoweredJammed = false;
        this.locked = false;
        this.open = true;
        syncStateAndLeaves(true);
        sl.playSound(null, worldPosition, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.9F, 0.58F);
        sl.sendParticles(ParticleTypes.CLOUD,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.4D, worldPosition.getZ() + 0.5D,
                22, 0.8D, 0.9D, 0.8D, 0.05D);
        sl.sendParticles(ParticleTypes.WHITE_ASH,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 2.2D, worldPosition.getZ() + 0.5D,
                16, 0.9D, 0.5D, 0.9D, 0.03D);
        if (sp != null) {
            com.basenexus.prologue.PrologueMeltdownDirector.emitEffectPlayer(
                    sl, sp, "bulkhead_pry_complete", 12, 1.0F);
            sp.displayClientMessage(Component.translatable("message.basenexus.bulkhead.pry_done"), true);
        }
    }

    private void cancelPry(ServerLevel sl, @Nullable ServerPlayer sp) {
        this.pryPlayerUuid = null;
        this.pryTicks = 0;
        removeActivePry(sl.dimension(), this.worldPosition);
        if (sp != null) {
            com.basenexus.prologue.PrologueMeltdownDirector.emitEffectPlayer(
                    sl, sp, "bulkhead_pry_cancel", 0, 0.0F);
        }
    }

    private static void removeActivePry(ResourceKey<Level> dim, BlockPos pos) {
        Set<BlockPos> set = ACTIVE_PRY_ANCHORS.get(dim);
        if (set == null) return;
        set.remove(pos);
        if (set.isEmpty()) ACTIVE_PRY_ANCHORS.remove(dim);
    }

    public static void clearActivePries() {
        ACTIVE_PRY_ANCHORS.clear();
    }

    public static void tickActivePries(ServerLevel sl) {
        ResourceKey<Level> dim = sl.dimension();
        Set<BlockPos> dimSet = ACTIVE_PRY_ANCHORS.get(dim);
        if (dimSet == null || dimSet.isEmpty()) return;
        long now = sl.getGameTime();
        for (BlockPos pos : new HashSet<>(dimSet)) {
            if (!sl.isLoaded(pos) || !(sl.getBlockEntity(pos) instanceof PrologueBulkheadDoorBlockEntity be)) {
                removeActivePry(dim, pos);
                continue;
            }
            if (be.pryPlayerUuid == null || !be.unpoweredJammed || be.open) {
                removeActivePry(dim, pos);
                continue;
            }
            ServerPlayer sp = sl.getServer().getPlayerList().getPlayer(be.pryPlayerUuid);
            if (sp == null || !sp.isAlive() || sp.hurtTime > 0
                    || sp.blockPosition().distSqr(pos) > 16.0D
                    || (now - be.pryLastHeartbeatTick) > PRY_TIMEOUT_TICKS) {
                be.cancelPry(sl, sp);
                continue;
            }
            be.pryTicks++;
            if (be.pryTicks % 50 == 0) {
                sl.playSound(null, pos, BULKHEAD_PRY_SFX, SoundSource.BLOCKS, 0.8F, 0.92F + be.pryTicks * 0.004F);
            }
            if (be.pryTicks % 10 == 0) {
                sl.playSound(null, pos, SoundEvents.IRON_GOLEM_HURT, SoundSource.BLOCKS, 0.45F, 0.45F);
                sl.sendParticles(ParticleTypes.WHITE_ASH,
                        pos.getX() + 0.5D, pos.getY() + 1.5D, pos.getZ() + 0.5D,
                        6, 0.6D, 0.7D, 0.6D, 0.02D);
                int pct = Math.min(99, (be.pryTicks * 100) / Math.max(1, be.pryRequiredTicks));
                sp.displayClientMessage(Component.translatable("message.basenexus.bulkhead.pry_progress", pct), true);
            }
            if (be.pryTicks >= be.pryRequiredTicks) {
                be.finishPry(sl, sp);
            }
        }
    }

    private static boolean hasPryTool(ServerPlayer sp) {
        ItemStack main = sp.getMainHandItem();
        return main.getItem() instanceof com.basenexus.item.ThermalCutterItem
                || main.getItem() instanceof PickaxeItem;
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
                    sibBe.unpoweredJammed = unpoweredJammed;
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
        tag.putBoolean("UnpoweredJammed", unpoweredJammed);
        if (anchorPos != null) {
            tag.putLong("AnchorPos", anchorPos.asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        open = tag.getBoolean("Open");
        locked = !tag.contains("Locked") || tag.getBoolean("Locked");
        unpoweredJammed = tag.getBoolean("UnpoweredJammed");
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
