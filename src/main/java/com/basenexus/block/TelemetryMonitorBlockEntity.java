package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.item.BaseModuleItem.ModuleType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

import javax.annotation.Nullable;

/**
 * Контроллер настенного 3D-голоэкрана телеметрии (#9 + #10):
 * - Синхронизирует живую телеметрию Ядра для клиентского 3D рендера.
 * - Выдаёт аналоговый сигнал компаратора (0..15) по выбранному режиму.
 * - Реагирует на редстоун-сигнал (закрыть ворота / переключить осадный режим / овердрайв).
 * - Работает как локальный PA-громкоговоритель для тревог и уведомлений стройки.
 */
public class TelemetryMonitorBlockEntity extends BlockEntity {
    public static final int MODE_ENERGY = 0;
    public static final int MODE_SHIELD = 1;
    public static final int MODE_THREATS = 2;
    public static final int MODE_BUILD_QUEUE = 3;
    public static final int MODE_ALARM = 4;

    public static final int RS_NONE = 0;
    public static final int RS_CLOSE_GATES = 1;
    public static final int RS_TOGGLE_SIEGE = 2;
    public static final int RS_BIO_PURGE = 3;

    private int comparatorMode = MODE_ENERGY;
    private int redstoneAction = RS_NONE;
    private boolean paSpeakerEnabled = true;
    private boolean lastRedstoneHigh = false;
    private int comparatorSignal = 0;

    // Synced display snapshot for 3D Holo-Display BER
    private boolean coreLinked = false;
    private int coreTier = 0;
    private float hpPct = 0.0F;
    private float shieldPct = 0.0F;
    private float fePct = 0.0F;
    private int threatCount = 0;
    private int queueCount = 0;
    private boolean alarmActive = false;
    private boolean siegeActive = false;
    private String lastPaNotice = "";

    // JTAC artillery telemetry
    private boolean jtacActive = false;
    private BlockPos jtacTargetPos = BlockPos.ZERO;
    private float jtacAzimuth = 0.0F;
    private float jtacPitch = 0.0F;
    private int jtacDistance = 0;
    private int jtacDeltaY = 0;
    private String jtacLabel = "";

    private final EnergyStorage storage = new EnergyStorage(10_000, 1_000, 0) {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    };

    public TelemetryMonitorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.TELEMETRY_MONITOR_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public int getComparatorMode() { return comparatorMode; }
    public int getRedstoneAction() { return redstoneAction; }
    public int getComparatorSignal() { return comparatorSignal; }
    public boolean isCoreLinked() { return coreLinked; }
    public int getCoreTier() { return coreTier; }
    public float getHpPct() { return hpPct; }
    public float getShieldPct() { return shieldPct; }
    public float getFePct() { return fePct; }
    public int getThreatCount() { return threatCount; }
    public int getQueueCount() { return queueCount; }
    public boolean isAlarmActive() { return alarmActive; }
    public boolean isSiegeActive() { return siegeActive; }
    public String getLastPaNotice() { return lastPaNotice; }
    public boolean isJtacActive() { return jtacActive; }
    public BlockPos getJtacTargetPos() { return jtacTargetPos; }
    public float getJtacAzimuth() { return jtacAzimuth; }
    public float getJtacPitch() { return jtacPitch; }
    public int getJtacDistance() { return jtacDistance; }
    public int getJtacDeltaY() { return jtacDeltaY; }
    public String getJtacLabel() { return jtacLabel; }

    public void setJtacSolution(BlockPos targetPos, float azimuth, float pitch, int distance, int deltaY, String label) {
        this.jtacActive = true;
        this.jtacTargetPos = targetPos.immutable();
        this.jtacAzimuth = azimuth;
        this.jtacPitch = pitch;
        this.jtacDistance = distance;
        this.jtacDeltaY = deltaY;
        this.jtacLabel = label != null ? label : "";
        this.lastPaNotice = "JTAC " + targetPos.getX() + "," + targetPos.getY() + "," + targetPos.getZ();
        markAndSync();
    }

    public static String modeName(int m) {
        return switch (m) {
            case MODE_SHIELD -> "gui.basenexus.telemetry.mode_shield";
            case MODE_THREATS -> "gui.basenexus.telemetry.mode_threats";
            case MODE_BUILD_QUEUE -> "gui.basenexus.telemetry.mode_queue";
            case MODE_ALARM -> "gui.basenexus.telemetry.mode_alarm";
            default -> "gui.basenexus.telemetry.mode_fe";
        };
    }

    public static String rsActionName(int a) {
        return switch (a) {
            case RS_CLOSE_GATES -> "gui.basenexus.telemetry.rs_gates";
            case RS_TOGGLE_SIEGE -> "gui.basenexus.telemetry.rs_siege";
            case RS_BIO_PURGE -> "gui.basenexus.telemetry.rs_purge";
            default -> "gui.basenexus.telemetry.rs_off";
        };
    }

    public void cycleComparatorMode(Player player) {
        comparatorMode = (comparatorMode + 1) % 5;
        markAndSync();
        player.displayClientMessage(Component.translatable("message.basenexus.telemetry.comp", Component.translatable(modeName(comparatorMode)), comparatorSignal), true);
    }

    public void cycleRedstoneAction(Player player) {
        redstoneAction = (redstoneAction + 1) % 4;
        markAndSync();
        player.displayClientMessage(Component.translatable("message.basenexus.telemetry.rs", Component.translatable(rsActionName(redstoneAction))), true);
    }

    public void postPaNotice(ServerLevel sl, String msg) {
        this.lastPaNotice = msg;
        if (paSpeakerEnabled) {
            sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.7F, 1.35F);
        }
        markAndSync();
    }

    public void onRedstoneChanged(boolean high) {
        if (!(level instanceof ServerLevel sl)) return;
        if (high && !lastRedstoneHigh && redstoneAction != RS_NONE) {
            BaseCoreBlockEntity core = findLinkedCore();
            if (core != null && !core.isInoperable()) {
                switch (redstoneAction) {
                    case RS_CLOSE_GATES -> {
                        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
                            if (core.getBlockPos().equals(gate.getCorePos())) {
                                gate.setAutoModeRemote(false);
                                gate.setOpenRemote(false);
                            }
                        }
                        postPaNotice(sl, "message.basenexus.telemetry.notice_gates");
                    }
                    case RS_TOGGLE_SIEGE -> {
                        core.setSiegeMode(!core.isSiegeMode());
                        String msg = core.isSiegeMode()
                                ? (core.isOverdriveSiege()
                                    ? "message.basenexus.telemetry.notice_siege_od"
                                    : "message.basenexus.telemetry.notice_siege_on")
                                : "message.basenexus.telemetry.notice_siege_off";
                        postPaNotice(sl, msg);
                    }
                    case RS_BIO_PURGE -> {
                        if (core.triggerBioPurge(sl, null)) {
                            postPaNotice(sl, "message.basenexus.telemetry.notice_purge");
                        }
                    }
                }
            }
        }
        lastRedstoneHigh = high;
    }

    @Nullable
    public BaseCoreBlockEntity findLinkedCore() {
        if (level == null) return null;
        return BaseCoreRegistry.findNearestCore(level, worldPosition, 96.0D);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, TelemetryMonitorBlockEntity be) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 20L != 0L) return;

        BaseCoreBlockEntity core = be.findLinkedCore();
        int prevSig = be.comparatorSignal;
        if (core == null) {
            be.coreLinked = false;
            be.comparatorSignal = 0;
            be.alarmActive = false;
        } else {
            be.coreLinked = true;
            be.coreTier = core.getTier();
            be.hpPct = core.getMaxCoreHp() > 0 ? Math.max(0.0F, Math.min(1.0F, core.getCoreHp() / core.getMaxCoreHp())) : 0.0F;
            be.shieldPct = core.getMaxShieldHp() > 0 ? Math.max(0.0F, Math.min(1.0F, core.getShieldHp() / core.getMaxShieldHp())) : 0.0F;
            be.fePct = core.getMaxEnergy() > 0 ? Math.max(0.0F, Math.min(1.0F, core.getEnergyStored() / (float) core.getMaxEnergy())) : 0.0F;
            be.queueCount = core.getDroneBuildQueue().size();
            be.siegeActive = core.isSiegeMode();
            be.alarmActive = core.getSelfDestruct().isActive() || core.isBroken() || core.isDestroyed();

            if (sl.getGameTime() % 40L == 0L) {
                double scanR = core.getShieldRadius() + 24.0D;
                be.threatCount = sl.getEntitiesOfClass(LivingEntity.class, new AABB(core.getBlockPos()).inflate(scanR),
                        ModIntegrations::isHostileThreat).size();
            }

            be.comparatorSignal = switch (be.comparatorMode) {
                case MODE_SHIELD -> core.isShieldActive() ? Math.round(be.shieldPct * 15.0F) : 0;
                case MODE_THREATS -> Math.min(15, be.threatCount);
                case MODE_BUILD_QUEUE -> Math.min(15, (be.queueCount + 3) / 4);
                case MODE_ALARM -> be.alarmActive ? 15 : (be.threatCount >= 5 ? 8 : 0);
                default -> Math.round(be.fePct * 15.0F);
            };
        }

        if (be.comparatorSignal != prevSig) {
            sl.updateNeighbourForOutputSignal(pos, state.getBlock());
        }
        be.markAndSync();
    }

    private void markAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("CompMode", comparatorMode);
        tag.putInt("RsAction", redstoneAction);
        tag.putBoolean("PaOn", paSpeakerEnabled);
        tag.putInt("CompSig", comparatorSignal);
        tag.putBoolean("Linked", coreLinked);
        tag.putInt("Tier", coreTier);
        tag.putFloat("HpPct", hpPct);
        tag.putFloat("ShPct", shieldPct);
        tag.putFloat("FePct", fePct);
        tag.putInt("Threats", threatCount);
        tag.putInt("Queue", queueCount);
        tag.putBoolean("Alarm", alarmActive);
        tag.putBoolean("Siege", siegeActive);
        tag.putString("Notice", lastPaNotice);
        tag.putBoolean("JtacActive", jtacActive);
        if (jtacActive) {
            tag.putLong("JtacPos", jtacTargetPos.asLong());
            tag.putFloat("JtacAz", jtacAzimuth);
            tag.putFloat("JtacPit", jtacPitch);
            tag.putInt("JtacDist", jtacDistance);
            tag.putInt("JtacDy", jtacDeltaY);
            tag.putString("JtacLbl", jtacLabel);
        }
        tag.putInt("Energy", storage.getEnergyStored());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        comparatorMode = tag.getInt("CompMode");
        redstoneAction = tag.getInt("RsAction");
        if (tag.contains("PaOn")) paSpeakerEnabled = tag.getBoolean("PaOn");
        comparatorSignal = tag.getInt("CompSig");
        coreLinked = tag.getBoolean("Linked");
        coreTier = tag.getInt("Tier");
        hpPct = tag.getFloat("HpPct");
        shieldPct = tag.getFloat("ShPct");
        fePct = tag.getFloat("FePct");
        threatCount = tag.getInt("Threats");
        queueCount = tag.getInt("Queue");
        alarmActive = tag.getBoolean("Alarm");
        siegeActive = tag.getBoolean("Siege");
        lastPaNotice = tag.getString("Notice");
        jtacActive = tag.getBoolean("JtacActive");
        if (jtacActive) {
            jtacTargetPos = BlockPos.of(tag.getLong("JtacPos"));
            jtacAzimuth = tag.getFloat("JtacAz");
            jtacPitch = tag.getFloat("JtacPit");
            jtacDistance = tag.getInt("JtacDist");
            jtacDeltaY = tag.getInt("JtacDy");
            jtacLabel = tag.getString("JtacLbl");
        }
        if (tag.contains("Energy")) {
            storage.deserializeNBT(registries, net.minecraft.nbt.IntTag.valueOf(Math.max(0, Math.min(storage.getMaxEnergyStored(), tag.getInt("Energy")))));
        }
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
}
