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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Логика контроллера АВР (Diesel Auto-Start ATS).
 * Отслеживает уровень FE соседнего энергохранилища или ближайшего Ядра базы (до 64 блоков)
 * и управляет редстоун-сигналом запуска дизельных генераторов.
 */
public class DieselAtsControllerBlockEntity extends BlockEntity implements GeoBlockEntity {
    public enum Polarity {
        NORMAL,   // 15 when active (TFMG), 0 when idle
        INVERTED  // 0 when active (Create: Diesel Generators), 15 when idle
    }

    private static final int[] THRESHOLD_PRESETS = {10, 15, 25, 40, 50};
    private static final Map<ResourceKey<Level>, Set<BlockPos>> ACTIVE_CONTROLLERS = new ConcurrentHashMap<>();
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.diesel_ats_controller.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.diesel_ats_controller.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private int thresholdPct = 15;
    private Polarity polarity = Polarity.NORMAL;
    private boolean emergencyActive = false;
    private int lastMeasuredPct = 100;

    public DieselAtsControllerBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.DIESEL_ATS_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            ACTIVE_CONTROLLERS.computeIfAbsent(level.dimension(), k -> ConcurrentHashMap.newKeySet())
                    .add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null && !level.isClientSide) {
            Set<BlockPos> set = ACTIVE_CONTROLLERS.get(level.dimension());
            if (set != null) {
                set.remove(worldPosition);
                if (set.isEmpty()) {
                    ACTIVE_CONTROLLERS.remove(level.dimension(), set);
                }
            }
        }
        super.setRemoved();
    }

    public static void wakeForBlackout(ServerLevel sl, BlockPos corePos) {
        Set<BlockPos> set = ACTIVE_CONTROLLERS.get(sl.dimension());
        if (set == null || set.isEmpty()) return;
        double maxDistSq = 64.0D * 64.0D;
        for (BlockPos pos : set) {
            if (pos.distSqr(corePos) > maxDistSq || !sl.isLoaded(pos)) continue;
            BlockEntity be = sl.getBlockEntity(pos);
            if (be instanceof DieselAtsControllerBlockEntity ats && !ats.isRemoved()) {
                ats.lastMeasuredPct = ats.measureGridEnergyPct(sl);
                if (!ats.emergencyActive) {
                    ats.emergencyActive = true;
                    ats.markDirtyAndSync();
                    sl.playSound(null, pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 0.7F, 1.3F);
                    sl.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.95F, 0.65F);
                    sl.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 0.55F);
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 14, 0.3D, 0.25D, 0.3D, 0.08D);
                }
                ats.updateRedstoneState(sl);
            }
        }
    }

    public boolean isEmergencyActive() {
        return emergencyActive;
    }

    public int getThresholdPct() {
        return thresholdPct;
    }

    public Polarity getPolarity() {
        return polarity;
    }

    public void cycleThreshold(Player player) {
        int nextIdx = 0;
        for (int i = 0; i < THRESHOLD_PRESETS.length; i++) {
            if (THRESHOLD_PRESETS[i] == thresholdPct) {
                nextIdx = (i + 1) % THRESHOLD_PRESETS.length;
                break;
            }
        }
        thresholdPct = THRESHOLD_PRESETS[nextIdx];
        if (level != null && !level.isClientSide) {
            level.playSound(null, worldPosition, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, 1.2F);
        }
        markDirtyAndSync();
        sendStatusMessage(player);
    }

    public void togglePolarity(Player player) {
        polarity = (polarity == Polarity.NORMAL) ? Polarity.INVERTED : Polarity.NORMAL;
        if (level != null && !level.isClientSide) {
            level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.6F, polarity == Polarity.NORMAL ? 1.1F : 0.85F);
            updateRedstoneState((ServerLevel) level);
        }
        markDirtyAndSync();
        sendStatusMessage(player);
    }

    private void sendStatusMessage(Player player) {
        Component polText = Component.translatable(polarity == Polarity.NORMAL ? "gui.basenexus.ats.pol_normal" : "gui.basenexus.ats.pol_inverted");
        Component stateText = Component.translatable(emergencyActive ? "gui.basenexus.ats.state_start" : "gui.basenexus.ats.state_standby");
        int shutoffPct = Math.min(100, thresholdPct + 15);
        player.displayClientMessage(Component.translatable("message.basenexus.ats.status",
                lastMeasuredPct, thresholdPct, shutoffPct, stateText, polText), true);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, DieselAtsControllerBlockEntity ats) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 20L != 0L) return;

        int measuredPct = ats.measureGridEnergyPct(sl);
        boolean coreBlackout = ats.isNearestCoreBlackout(sl);
        ats.lastMeasuredPct = measuredPct;

        boolean nextActive = ats.emergencyActive;
        if (coreBlackout || measuredPct <= ats.thresholdPct) {
            nextActive = true;
        } else if (measuredPct >= Math.min(100, ats.thresholdPct + 15)) {
            nextActive = false;
        }

        if (nextActive != ats.emergencyActive) {
            ats.emergencyActive = nextActive;
            ats.markDirtyAndSync();
            sl.playSound(null, pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 0.7F, nextActive ? 1.3F : 0.8F);
            if (nextActive) {
                sl.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.95F, 0.65F);
                sl.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 0.55F);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 14, 0.3D, 0.25D, 0.3D, 0.08D);
            }
        }
        ats.updateRedstoneState(sl);
    }

    private int measureGridEnergyPct(ServerLevel sl) {
        // 1. Check adjacent wired/connected FE storage first
        for (Direction dir : Direction.values()) {
            BlockPos adj = worldPosition.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            IEnergyStorage storage = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
            if (storage != null && storage.getMaxEnergyStored() > 0) {
                return (int) Math.min(100L, (storage.getEnergyStored() * 100L) / storage.getMaxEnergyStored());
            }
        }
        // 2. Fallback to nearest BaseCore within 64 blocks
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 64.0D);
        if (core != null && core.getMaxEnergy() > 0) {
            return (int) Math.min(100L, (core.getEnergyStored() * 100L) / core.getMaxEnergy());
        }
        return 100;
    }

    private boolean isNearestCoreBlackout(ServerLevel sl) {
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 64.0D);
        return core != null && core.isBlackoutActive();
    }

    private void updateRedstoneState(ServerLevel sl) {
        boolean shouldPower = (polarity == Polarity.NORMAL) ? emergencyActive : !emergencyActive;
        BlockState state = getBlockState();
        if (state.hasProperty(DieselAtsControllerBlock.POWERED)
                && state.getValue(DieselAtsControllerBlock.POWERED) != shouldPower) {
            sl.setBlock(worldPosition, state.setValue(DieselAtsControllerBlock.POWERED, shouldPower), Block.UPDATE_ALL);
            sl.updateNeighborsAt(worldPosition, state.getBlock());
        }
    }

    private void markDirtyAndSync() {
        setChanged();
        if (level instanceof ServerLevel sl) {
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("ThresholdPct", thresholdPct);
        tag.putString("Polarity", polarity.name());
        tag.putBoolean("EmergencyActive", emergencyActive);
        tag.putInt("LastMeasuredPct", lastMeasuredPct);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        thresholdPct = tag.contains("ThresholdPct") ? Math.max(5, Math.min(90, tag.getInt("ThresholdPct"))) : 15;
        try {
            polarity = tag.contains("Polarity") ? Polarity.valueOf(tag.getString("Polarity")) : Polarity.NORMAL;
        } catch (IllegalArgumentException ignored) {
            polarity = Polarity.NORMAL;
        }
        emergencyActive = tag.getBoolean("EmergencyActive");
        lastMeasuredPct = tag.contains("LastMeasuredPct") ? tag.getInt("LastMeasuredPct") : 100;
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
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ats_ctrl", 4, state ->
                state.setAndContinue(emergencyActive ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
