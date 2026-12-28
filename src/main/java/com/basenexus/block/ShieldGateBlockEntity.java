package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.menu.ShieldGateMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class ShieldGateBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider, IMultiblockMaster {
    public static final int STYLE_ARCH = 0;
    public static final int STYLE_SQUARE = 1;

    public static final int[] PRESET_WIDTHS = {1, 2, 4, 6};
    public static final int[] PRESET_HEIGHTS = {2, 3, 4, 5};
    public static final int FORCED_OPEN_TICKS = 100; // 5 seconds
    public static final double ENEMY_SCAN_RADIUS = 12.0D;
    public static final int DECONTAMINATION_FE_COST = 2000;

    private static final RawAnimation ANIM_CLOSED = RawAnimation.begin().thenLoop("animation.shield_gate.closed");
    private static final RawAnimation ANIM_OPEN = RawAnimation.begin().thenLoop("animation.shield_gate.open");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private BlockPos corePos;
    private int gateWidth = 2;
    private int gateHeight = 3;
    private int gateStyle = STYLE_ARCH;
    private int placedRadius = 0;
    private boolean open = false;
    private boolean autoMode = true;
    private boolean radiusStandby = false;
    private int lastWarnedRadius = 0;
    private int manualOverrideTicks = 0;
    private int alarmCooldownTicks = 0;
    private int gateSoundCooldownTicks = 0;
    private float openProgress = 0.0F;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int idx) {
            return switch (idx) {
                case 0 -> gateWidth;
                case 1 -> gateHeight;
                case 2 -> autoMode ? 1 : 0;
                case 3 -> open ? 1 : 0;
                case 4 -> placedRadius;
                case 5 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? Math.round(core.getShieldHp()) & 0xFFFF : 0;
                }
                case 6 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? Math.round(core.getMaxShieldHp()) & 0xFFFF : 0;
                }
                case 7 -> gateStyle;
                case 8 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? Math.round(core.getShieldHp()) >>> 16 : 0;
                }
                case 9 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? Math.round(core.getMaxShieldHp()) >>> 16 : 0;
                }
                default -> 0;
            };
        }

        @Override
        public void set(int idx, int val) {}

        @Override
        public int getCount() {
            return 10;
        }
    };

    public ShieldGateBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SHIELD_GATE_BE.get(), pos, state);
    }

    private static final VoxelShape HEADER_NS = Block.box(0, 0, 2, 16, 11, 14);
    private static final VoxelShape HEADER_EW = Block.box(2, 0, 0, 14, 11, 16);
    private static final VoxelShape POST_1X2_NEG_NS = Block.box(7, 0, 2, 16, 16, 14);
    private static final VoxelShape POST_1X2_POS_NS = Block.box(0, 0, 2, 9, 16, 14);
    private static final VoxelShape POST_1X2_NEG_EW = Block.box(2, 0, 7, 14, 16, 16);
    private static final VoxelShape POST_1X2_POS_EW = Block.box(2, 0, 0, 14, 16, 9);
    private static final VoxelShape POST_WIDE_NEG_NS = Block.box(0, 0, 2, 10, 16, 14);
    private static final VoxelShape POST_WIDE_POS_NS = Block.box(6, 0, 2, 16, 16, 14);
    private static final VoxelShape POST_WIDE_NEG_EW = Block.box(2, 0, 0, 14, 16, 10);
    private static final VoxelShape POST_WIDE_POS_EW = Block.box(2, 0, 6, 14, 16, 16);

    private final List<BlockPos> gateDummies = new ArrayList<>();
    private boolean disassembling = false;
    private boolean pendingRebuildFrame = false;

    public void rebuildGateFrame() {
        if (!(level instanceof ServerLevel sl)) return;
        disassembleGateFrame();
        int halfW = (gateWidth + 1) / 2; // 1->1, 2->1, 4->2, 6->3 (exact match to geo/block/shield_gate_*.geo.json)
        int h = Math.max(2, gateHeight);
        Direction facing = getBlockState().getValue(ShieldGateBlock.FACING);
        Direction tangent = facing.getClockWise();
        int tx = tangent.getStepX();
        int tz = tangent.getStepZ();

        // Left & right physical frame posts (dy = 0..h-1); center doorway stays 100% open
        for (int dy = 0; dy < h; dy++) {
            placeGateDummy(sl, worldPosition.offset(tx * -halfW, dy, tz * -halfW));
            placeGateDummy(sl, worldPosition.offset(tx * halfW, dy, tz * halfW));
        }
        // Top header spanning -halfW..+halfW at dy = h
        for (int w = -halfW; w <= halfW; w++) {
            placeGateDummy(sl, worldPosition.offset(tx * w, h, tz * w));
        }
        setChanged();
    }

    private void placeGateDummy(ServerLevel sl, BlockPos dp) {
        if (dp.equals(worldPosition)) return;
        var bs = sl.getBlockState(dp);
        if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
            sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                dummy.setMasterPos(worldPosition);
            }
            gateDummies.add(dp.immutable());
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            BaseCoreRegistry.registerGate(level, worldPosition);
            if (level instanceof ServerLevel sl) {
                if (corePos == null) {
                    BaseCoreBlockEntity nearest = findNearestCore(sl, worldPosition, 64.0D);
                    if (nearest != null) {
                        this.corePos = nearest.getBlockPos().immutable();
                        this.placedRadius = nearest.getShieldRadius();
                        setChanged();
                    }
                }
                this.pendingRebuildFrame = true;
            }
        }
    }

    public void disassembleGateFrame() {
        if (disassembling || !(level instanceof ServerLevel sl) || gateDummies.isEmpty()) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, gateDummies);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level == null) return InteractionResult.PASS;
        if (!level.isClientSide) {
            onInteract(player, player.isShiftKeyDown());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (gateDummies.contains(dummyPos)) {
            disassembleGateFrame();
            sl.destroyBlock(worldPosition, true);
        }
    }

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        int dy = dummyPos.getY() - worldPosition.getY();
        Direction facing = getBlockState().getValue(ShieldGateBlock.FACING);
        boolean ew = (facing == Direction.EAST || facing == Direction.WEST);
        if (dy >= gateHeight) {
            return ew ? HEADER_EW : HEADER_NS;
        }
        int delta = ew ? (dummyPos.getZ() - worldPosition.getZ()) : (dummyPos.getX() - worldPosition.getX());
        if (gateWidth <= 1) {
            if (ew) return delta < 0 ? POST_1X2_NEG_EW : POST_1X2_POS_EW;
            return delta < 0 ? POST_1X2_NEG_NS : POST_1X2_POS_NS;
        }
        if (ew) return delta < 0 ? POST_WIDE_NEG_EW : POST_WIDE_POS_EW;
        return delta < 0 ? POST_WIDE_NEG_NS : POST_WIDE_POS_NS;
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            BaseCoreRegistry.unregisterGate(level, worldPosition);
        }
        super.setRemoved();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "gate_ctrl", 4, state ->
                state.setAndContinue(open ? ANIM_OPEN : ANIM_CLOSED)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public void linkToCore(BaseCoreBlockEntity core) {
        this.corePos = core.getBlockPos().immutable();
        this.placedRadius = core.getShieldRadius();
        markDirtyAndSync();
    }

    @Nullable
    public BlockPos getCorePos() {
        return corePos;
    }

    @Nullable
    public BaseCoreBlockEntity getLinkedCore() {
        if (level == null || corePos == null || !level.isLoaded(corePos)) return null;
        if (level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core && !core.isRemoved()) {
            return core;
        }
        return null;
    }

    public int getGateWidth() { return gateWidth; }
    public int getGateHeight() { return gateHeight; }
    public int getGateStyle() { return gateStyle; }
    public int getPlacedRadius() { return placedRadius; }
    public boolean isOpen() { return open; }
    public boolean isAutoMode() { return autoMode; }
    public float getOpenProgress() { return openProgress; }

    public int getPresetIndex() {
        for (int i = 0; i < PRESET_WIDTHS.length; i++) {
            if (PRESET_WIDTHS[i] == gateWidth && PRESET_HEIGHTS[i] == gateHeight) {
                return i;
            }
        }
        return 1;
    }

    public void setSizePreset(int index) {
        int clamped = Math.max(0, Math.min(PRESET_WIDTHS.length - 1, index));
        this.gateWidth = PRESET_WIDTHS[clamped];
        this.gateHeight = PRESET_HEIGHTS[clamped];
    }

    private void snapToNearestPreset(int w, int h) {
        int bestIdx = 1;
        int bestErr = Integer.MAX_VALUE;
        for (int i = 0; i < PRESET_WIDTHS.length; i++) {
            int err = Math.abs(PRESET_WIDTHS[i] - w) + Math.abs(PRESET_HEIGHTS[i] - h);
            if (err < bestErr) {
                bestErr = err;
                bestIdx = i;
            }
        }
        setSizePreset(bestIdx);
    }

    public double getYawToCore() {
        if (corePos != null) {
            double dx = (worldPosition.getX() + 0.5D) - (corePos.getX() + 0.5D);
            double dz = (worldPosition.getZ() + 0.5D) - (corePos.getZ() + 0.5D);
            if (dx * dx + dz * dz > 1e-4) {
                return Math.atan2(dz, dx);
            }
        }
        Direction dir = getBlockState().getValue(ShieldGateBlock.FACING);
        return Math.atan2(dir.getStepZ(), dir.getStepX());
    }

    public boolean isInsidePassage(Vec3 pos) {
        double halfW = gateWidth * 0.5D + 0.65D;
        double dx = pos.x - (worldPosition.getX() + 0.5D);
        double dz = pos.z - (worldPosition.getZ() + 0.5D);
        double dy = pos.y - worldPosition.getY();
        return (dx * dx + dz * dz) <= halfW * halfW && dy >= -1.0D && dy <= gateHeight + 0.5D;
    }

    public boolean isPointInOpening(double wx, double wy, double wz) {
        double gx = worldPosition.getX() + 0.5D;
        double gy = worldPosition.getY();
        double gz = worldPosition.getZ() + 0.5D;
        double dy = wy - gy;
        if (dy < -0.05D || dy > gateHeight + 0.05D) return false;

        Direction dir = getBlockState().getValue(ShieldGateBlock.FACING);
        double nx = dir.getStepX();
        double nz = dir.getStepZ();
        double tx = -nz;
        double tz = nx;

        double rx = wx - gx;
        double rz = wz - gz;
        double radialDist = Math.abs(rx * nx + rz * nz);
        double rSafe = Math.max(4.0D, placedRadius);
        double maxRadial = Math.max(3.5D, (gateWidth * gateWidth) / (2.0D * rSafe) + (gateHeight * gateHeight) / (2.0D * rSafe) + 2.5D);
        if (radialDist > maxRadial) return false;

        double lateral = Math.abs(rx * tx + rz * tz);
        double halfW = gateWidth * 0.5D;
        if (lateral > halfW) return false;

        if (gateStyle == STYLE_ARCH) {
            double archStart = gateHeight * 0.65D;
            if (dy > archStart) {
                double normY = (dy - archStart) / Math.max(0.25D, gateHeight - archStart);
                double maxLateral = halfW * Math.sqrt(Math.max(0.0D, 1.0D - normY * normY));
                return lateral <= maxLateral;
            }
        }
        return true;
    }

    public static boolean hasBioInfection(Player player) {
        for (MobEffectInstance eff : player.getActiveEffects()) {
            if (ModIntegrations.isBioInfectionEffect(eff.getEffect().value())) {
                return true;
            }
        }
        return false;
    }

    public void decontaminatePlayer(ServerPlayer sp) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = getLinkedCore();
        if (core == null || core.isInoperable()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.core_unlinked"), true);
            return;
        }
        if (core.isSarcophagusActive()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.sarcophagus_locked"), true);
            return;
        }
        if (!hasBioInfection(sp)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.not_infected"), true);
            return;
        }
        if (core.getEnergyStored() < DECONTAMINATION_FE_COST && !core.isBackupChargeActive()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.no_energy", DECONTAMINATION_FE_COST), true);
            return;
        }
        if (!core.isBackupChargeActive()) {
            core.drawEnergy(DECONTAMINATION_FE_COST);
        }
        List<Holder<MobEffect>> toRemove = new ArrayList<>();
        for (MobEffectInstance eff : sp.getActiveEffects()) {
            if (ModIntegrations.isBioInfectionEffect(eff.getEffect().value())) {
                toRemove.add(eff.getEffect());
            }
        }
        for (Holder<MobEffect> h : toRemove) {
            sp.removeEffect(h);
        }
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, sp.getX(), sp.getY() + 1.0, sp.getZ(), 24, 0.5, 0.8, 0.5, 0.1);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.4F);
        sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.cleaned", DECONTAMINATION_FE_COST), true);
        open = true;
        manualOverrideTicks = FORCED_OPEN_TICKS;
        markDirtyAndSync();
    }

    public void onInteract(Player player, boolean openConfig) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = getLinkedCore();
        if (core == null) {
            core = findNearestCore(sl, worldPosition, 64.0D);
            if (core != null) linkToCore(core);
        }
        if (core != null && !core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.no_access"), true);
            return;
        }

        if (openConfig && player instanceof ServerPlayer sp) {
            sp.openMenu(this, worldPosition);
            return;
        }

        if (core != null && core.isSarcophagusActive()) {
            player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.sarcophagus_locked"), true);
            return;
        }
        if (core != null && core.isSiegeMode() && !open) {
            player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.siege_locked"), true);
            return;
        }

        if (hasBioInfection(player)) {
            if (player instanceof ServerPlayer sp) {
                triggerQuarantineAlarm(sl, worldPosition, sp);
            }
            return;
        }

        boolean emergencyUnpowered = (core == null) || core.isInoperable()
                || (!core.isShieldActive() && !core.isBackupChargeActive());

        if (open) {
            open = false;
            manualOverrideTicks = 0;
            float gv = BaseNexusConfig.GATE_SOUND_VOLUME.get().floatValue();
            if (gv > 0.01F) sl.playSound(null, worldPosition, BaseNexusMod.GATE_CLOSE_SOUND.get(), SoundSource.BLOCKS, 0.75F * gv, 1.0F);
        } else {
            open = true;
            manualOverrideTicks = FORCED_OPEN_TICKS;
            if (emergencyUnpowered) {
                player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.blackout_exit_override"), true);
            }
            float gv = BaseNexusConfig.GATE_SOUND_VOLUME.get().floatValue();
            if (gv > 0.01F) sl.playSound(null, worldPosition, BaseNexusMod.GATE_OPEN_SOUND.get(), SoundSource.BLOCKS, 0.75F * gv, 1.0F);
        }
        markDirtyAndSync();
    }

    public void setAutoModeRemote(boolean auto) {
        this.autoMode = auto;
        markDirtyAndSync();
    }

    public void setOpenRemote(boolean openState) {
        BaseCoreBlockEntity core = getLinkedCore();
        if (openState && core != null && (core.isSarcophagusActive() || core.isSiegeMode())) {
            openState = false;
        }
        this.open = openState;
        this.manualOverrideTicks = openState ? FORCED_OPEN_TICKS : 0;
        markDirtyAndSync();
    }

    public void handleConfigAction(ServerPlayer player, int actionId, int value) {
        BaseCoreBlockEntity core = getLinkedCore();
        if (core != null && !core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) return;

        switch (actionId) {
            case 0 -> {
                if (value >= 0 && value < PRESET_WIDTHS.length) {
                    setSizePreset(value);
                } else {
                    setSizePreset((getPresetIndex() + (value < 0 ? -1 : 1) + PRESET_WIDTHS.length) % PRESET_WIDTHS.length);
                }
                rebuildGateFrame();
            }
            case 1 -> {
                setSizePreset((getPresetIndex() + (value < 0 ? -1 : 1) + PRESET_WIDTHS.length) % PRESET_WIDTHS.length);
                rebuildGateFrame();
            }
            case 2 -> {
                autoMode = !autoMode;
                if (autoMode && radiusStandby && core != null) {
                    placedRadius = core.getShieldRadius();
                    radiusStandby = false;
                    lastWarnedRadius = placedRadius;
                }
            }
            case 3 -> {
                if (!open && core != null && core.isSarcophagusActive()) {
                    player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.sarcophagus_locked"), true);
                    return;
                }
                if (!open && core != null && core.isSiegeMode()) {
                    player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.siege_locked"), true);
                    return;
                }
                if (!open && hasBioInfection(player)) {
                    player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.clean_first"), true);
                    return;
                }
                boolean emergencyUnpowered = (core == null) || core.isInoperable()
                        || (!core.isShieldActive() && !core.isBackupChargeActive());
                open = !open;
                manualOverrideTicks = open ? FORCED_OPEN_TICKS : 0;
                if (open && emergencyUnpowered) {
                    player.displayClientMessage(Component.translatable("message.basenexus.shield_gate.blackout_exit_override"), true);
                }
                if (level instanceof ServerLevel sl) {
                    sl.playSound(null, worldPosition,
                            open ? BaseNexusMod.GATE_OPEN_SOUND.get() : BaseNexusMod.GATE_CLOSE_SOUND.get(),
                            SoundSource.BLOCKS, 0.9F, 1.0F);
                }
            }
            case 4 -> gateStyle = (gateStyle == STYLE_ARCH) ? STYLE_SQUARE : STYLE_ARCH;
            case 5 -> decontaminatePlayer(player);
        }
        markDirtyAndSync();
    }

    @Nullable
    public static BaseCoreBlockEntity findNearestCore(Level level, BlockPos pos, double maxDist) {
        return BaseCoreRegistry.findNearestCore(level, pos, maxDist);
    }

    public static void tickClient(Level level, BlockPos pos, BlockState state, ShieldGateBlockEntity gate) {
        float target = gate.open ? 1.0F : 0.0F;
        if (gate.openProgress < target) {
            gate.openProgress = Math.min(1.0F, gate.openProgress + 0.08F);
        } else if (gate.openProgress > target) {
            gate.openProgress = Math.max(0.0F, gate.openProgress - 0.08F);
        }
    }

    private void triggerQuarantineAlarm(ServerLevel sl, BlockPos pos, ServerPlayer sp) {
        if (alarmCooldownTicks <= 0) {
            sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.2F, 1.0F);
            alarmCooldownTicks = 100;
        }
        sp.displayClientMessage(Component.translatable("message.basenexus.shield_gate.quarantine.alarm", DECONTAMINATION_FE_COST), true);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, ShieldGateBlockEntity gate) {
        if (!(level instanceof ServerLevel sl)) return;
        if (gate.pendingRebuildFrame) {
            BaseCoreBlockEntity checkCore = gate.getLinkedCore();
            gate.pendingRebuildFrame = false;
            if (checkCore == null || gate.placedRadius <= 0 || checkCore.getShieldRadius() == gate.placedRadius) {
                gate.rebuildGateFrame();
            }
        }
        if (gate.alarmCooldownTicks > 0) gate.alarmCooldownTicks--;
        if (gate.gateSoundCooldownTicks > 0) gate.gateSoundCooldownTicks--;

        BaseCoreBlockEntity core = gate.getLinkedCore();
        if (core == null) {
            if (sl.getGameTime() % 20L == 0L) {
                core = findNearestCore(sl, pos, 64.0D);
                if (core != null) gate.linkToCore(core);
            }
            // Keep manual exit override usable even when unlinked so players are never trapped!
            if (gate.manualOverrideTicks > 0) {
                gate.manualOverrideTicks--;
                if (!gate.open) {
                    gate.open = true;
                    gate.markDirtyAndSync();
                }
            } else if (gate.open) {
                gate.open = false;
                gate.markDirtyAndSync();
            }
            return;
        }

        int currentR = core.getShieldRadius();
        if (gate.placedRadius > 0 && currentR != gate.placedRadius) {
            enterRadiusStandby(sl, pos, gate, core, currentR);
        } else if (gate.radiusStandby && gate.placedRadius == currentR) {
            gate.radiusStandby = false;
            gate.lastWarnedRadius = currentR;
            gate.markDirtyAndSync();
        }

        if (core.isSarcophagusActive()) {
            boolean changed = false;
            if (gate.open) {
                gate.open = false;
                changed = true;
            }
            if (gate.autoMode) {
                gate.autoMode = false;
                changed = true;
            }
            gate.manualOverrideTicks = 0;
            if (changed) gate.markDirtyAndSync();
            return;
        }

        boolean powered = !core.isInoperable() && (core.isShieldActive() || core.isBackupChargeActive());
        if (!powered || gate.radiusStandby) {
            // Blackout / unlinked / standby: keep manual exit override usable so players can always leave!
            if (gate.manualOverrideTicks > 0) {
                gate.manualOverrideTicks--;
                if (!gate.open) {
                    gate.open = true;
                    gate.markDirtyAndSync();
                }
            } else if (gate.open) {
                gate.open = false;
                gate.markDirtyAndSync();
            }
            return;
        }

        if (gate.manualOverrideTicks > 0) {
            gate.manualOverrideTicks--;
            if (!gate.open) {
                gate.open = true;
                gate.markDirtyAndSync();
            }
            return;
        }

        if (gate.autoMode && sl.getGameTime() % 5L == 0L) {
            double scanR = gate.gateWidth + 2.5D;
            AABB allyBox = new AABB(pos).inflate(scanR, gate.gateHeight + 2.0D, scanR);
            boolean allyNear = false;
            boolean infectedNear = false;
            for (Player p : sl.getEntitiesOfClass(Player.class, allyBox)) {
                if (core.isOwnerOrAlly(p.getUUID())) {
                    if (hasBioInfection(p)) {
                        infectedNear = true;
                        if (p instanceof ServerPlayer sp) {
                            gate.triggerQuarantineAlarm(sl, pos, sp);
                        }
                    } else {
                        allyNear = true;
                    }
                }
            }

            boolean hostileNear = false;
            if (allyNear && !infectedNear) {
                AABB enemyBox = new AABB(pos).inflate(ENEMY_SCAN_RADIUS, 4.0D, ENEMY_SCAN_RADIUS);
                for (Mob m : sl.getEntitiesOfClass(Mob.class, enemyBox)) {
                    if ((m instanceof Enemy || ModIntegrations.isSporeEntity(m) || ModIntegrations.isHordeEntity(m)) && m.isAlive()) {
                        if (Math.abs(m.getY() - pos.getY()) > 4.0D) continue;
                        if (ShieldShapeHelper.isInside(core, m.position(), -0.5D)) continue;
                        hostileNear = true;
                        break;
                    }
                }
            }

            boolean shouldOpen = allyNear && !infectedNear && !hostileNear;
            if (shouldOpen != gate.open) {
                gate.open = shouldOpen;
                if (gate.gateSoundCooldownTicks <= 0) {
                    float gv = BaseNexusConfig.GATE_SOUND_VOLUME.get().floatValue();
                    if (gv > 0.01F) {
                        sl.playSound(null, pos,
                                shouldOpen ? BaseNexusMod.GATE_OPEN_SOUND.get() : BaseNexusMod.GATE_CLOSE_SOUND.get(),
                                SoundSource.BLOCKS, 0.70F * gv, 1.0F);
                    }
                    gate.gateSoundCooldownTicks = 30;
                }
                gate.markDirtyAndSync();
            }
        }
    }

    private static void enterRadiusStandby(ServerLevel sl, BlockPos pos, ShieldGateBlockEntity gate, BaseCoreBlockEntity core, int newR) {
        int oldR = gate.placedRadius;
        if (gate.radiusStandby && gate.lastWarnedRadius == newR) {
            return;
        }
        // Never silently delete the gate block on radius drift — switch to toggleable standby instead.
        gate.radiusStandby = true;
        gate.autoMode = false;
        gate.lastWarnedRadius = newR;
        gate.markDirtyAndSync();

        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 16, 0.4, 0.7, 0.4, 0.05);
        sl.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.85F, 1.15F);

        Component msg = Component.translatable("message.basenexus.shield_gate.radius_drift_standby", oldR, newR);
        for (ServerPlayer sp : sl.players()) {
            if (core.isOwnerOrAlly(sp.getUUID())) {
                sp.displayClientMessage(msg, false);
            }
        }
    }

    public boolean isRadiusStandby() {
        return radiusStandby;
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (corePos != null) {
            tag.putInt("CoreX", corePos.getX());
            tag.putInt("CoreY", corePos.getY());
            tag.putInt("CoreZ", corePos.getZ());
        }
        tag.putInt("GateW", gateWidth);
        tag.putInt("GateH", gateHeight);
        tag.putInt("GateStyle", gateStyle);
        tag.putInt("PlacedR", placedRadius);
        tag.putBoolean("Open", open);
        tag.putBoolean("Auto", autoMode);
        tag.putBoolean("RadiusStandby", radiusStandby);
        tag.putInt("LastWarnedR", lastWarnedRadius);
        tag.putInt("ManualTicks", manualOverrideTicks);
        MultiblockHelper.saveDummies(tag, gateDummies);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, gateDummies);
        if (tag.contains("CoreX")) {
            corePos = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
        } else {
            corePos = null;
        }
        int w = tag.contains("GateW") ? tag.getInt("GateW") : 2;
        int h = tag.contains("GateH") ? tag.getInt("GateH") : 3;
        snapToNearestPreset(w, h);
        gateStyle = tag.getInt("GateStyle") == STYLE_SQUARE ? STYLE_SQUARE : STYLE_ARCH;
        placedRadius = tag.getInt("PlacedR");
        open = tag.getBoolean("Open");
        autoMode = !tag.contains("Auto") || tag.getBoolean("Auto");
        radiusStandby = tag.getBoolean("RadiusStandby");
        lastWarnedRadius = tag.getInt("LastWarnedR");
        manualOverrideTicks = tag.getInt("ManualTicks");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.basenexus.shield_gate");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new ShieldGateMenu(id, inv, this);
    }
}
