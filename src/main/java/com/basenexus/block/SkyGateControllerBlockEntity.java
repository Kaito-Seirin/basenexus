package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.SableCompat;
import com.basenexus.entity.NexusDroneEntity;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

public class SkyGateControllerBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.sky_gate_controller.idle");
    private static final RawAnimation ANIM_OPEN = RawAnimation.begin().thenLoop("animation.sky_gate_controller.open");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private BlockPos linkedCorePos;
    private boolean gateOpen = false;
    private boolean enabled = true;
    private int holdOpenTicks = 0;
    private int tickCounter = 0;
    private String lastDetectionMode = "Elytra/Drone IFF";

    public SkyGateControllerBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SKY_GATE_CONTROLLER_BE.get(), pos, state);
    }

    public boolean isGateOpen() {
        return gateOpen;
    }

    public void autoLinkNearestCore(@Nullable Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 64.0D);
        if (core != null && (player == null || core.isOwnerOrAlly(player.getUUID()))) {
            this.linkedCorePos = core.getBlockPos().immutable();
            markDirtyAndSync();
        }
    }

    public void onInteract(Player player) {
        if (linkedCorePos == null) {
            autoLinkNearestCore(player);
        }
        if (linkedCorePos == null) {
            player.displayClientMessage(Component.literal("§c[Небесный шлюз]: Ядро Базы не найдено в радиусе 64 блоков!"), true);
            return;
        }
        if (level instanceof ServerLevel sl && sl.isLoaded(linkedCorePos)
                && sl.getBlockEntity(linkedCorePos) instanceof BaseCoreBlockEntity core) {
            if (!core.isOwnerOrAlly(player.getUUID())) {
                player.displayClientMessage(Component.literal("§c[Небесный шлюз]: Доступ запрещён!"), true);
                return;
            }
        }
        enabled = !enabled;
        if (!enabled) {
            setGateOpenState(false);
        }
        String modeStr = SableCompat.hasSable() ? "Sable SubLevel + Elytra/Drone IFF" : "Elytra/Drone IFF";
        player.displayClientMessage(Component.literal(enabled
                ? "§b[Небесный шлюз]: §aАВТО-СКАН IFF ВКЛЮЧЁН §7(" + modeStr + ")"
                : "§b[Небесный шлюз]: §7ОТКЛЮЧЁН §7(" + modeStr + ")"), true);
        markDirtyAndSync();
    }

    @Override
    public void setRemoved() {
        setGateOpenState(false);
        super.setRemoved();
    }

    private void setGateOpenState(boolean open) {
        boolean transitioned = this.gateOpen != open;
        if (transitioned) {
            this.gateOpen = open;
            if (level instanceof ServerLevel sl) {
                sl.playSound(null, worldPosition,
                        open ? BaseNexusMod.GATE_OPEN_SOUND.get() : BaseNexusMod.GATE_CLOSE_SOUND.get(),
                        SoundSource.BLOCKS, 0.85F, 1.1F);
                if (open) {
                    spawnCorridorRingParticles(sl);
                    for (Player p : sl.players()) {
                        if (p.blockPosition().distSqr(worldPosition) <= 4096.0D) {
                            p.displayClientMessage(Component.literal(
                                    "§b[Небесный шлюз]: §aОТКРЫТ §7(Режим: " + lastDetectionMode + ")"), true);
                        }
                    }
                }
            }
            markDirtyAndSync();
        }
        if (level instanceof ServerLevel sl && linkedCorePos != null && sl.isLoaded(linkedCorePos)
                && sl.getBlockEntity(linkedCorePos) instanceof BaseCoreBlockEntity core) {
            core.setSkyGateOpen(open);
        }
    }

    private void spawnCorridorRingParticles(ServerLevel sl) {
        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.5D;
        double cz = worldPosition.getZ() + 0.5D;
        for (int ring = 0; ring < 3; ring++) {
            double ry = cy + ring * 2.0D;
            for (int i = 0; i < 20; i++) {
                double angle = (i / 20.0D) * Math.PI * 2.0D;
                double px = cx + Math.cos(angle) * 2.4D;
                double pz = cz + Math.sin(angle) * 2.4D;
                sl.sendParticles(ParticleTypes.END_ROD, px, ry, pz, 1, 0.0, 0.08, 0.0, 0.02);
            }
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, SkyGateControllerBlockEntity skyGate) {
        if (!(level instanceof ServerLevel sl)) return;
        skyGate.tickCounter++;

        if (!skyGate.enabled) {
            skyGate.setGateOpenState(false);
            return;
        }

        if (skyGate.linkedCorePos == null && skyGate.tickCounter % 40 == 0) {
            skyGate.autoLinkNearestCore(null);
        }

        if (skyGate.linkedCorePos == null || !sl.isLoaded(skyGate.linkedCorePos)
                || !(sl.getBlockEntity(skyGate.linkedCorePos) instanceof BaseCoreBlockEntity core)) {
            skyGate.setGateOpenState(false);
            return;
        }

        if (!core.isShieldActive()) {
            skyGate.setGateOpenState(false);
            return;
        }

        // Scan approach volume every 8 ticks (5-10 ticks per spec)
        if (skyGate.tickCounter % 8 == 0) {
            double r = core.getShieldRadius() + 18.0D;
            AABB approachVolume = new AABB(core.getBlockPos()).inflate(r);
            boolean detected = false;

            // 1. Sable / Create: Aeronautics SubLevel scan via safe reflection
            if (SableCompat.hasAuthorizedShipInVolume(sl, approachVolume, core)) {
                detected = true;
                skyGate.lastDetectionMode = "Sable SubLevel";
            }

            // 2. Fallback: Ark Evacuation Drone or allied airborne player/vehicle approaching upper dome
            if (!detected) {
                List<NexusDroneEntity> drones = sl.getEntitiesOfClass(NexusDroneEntity.class, approachVolume, d ->
                        d.isAlive() && d.isArkEvacActive() && core.getBlockPos().equals(d.getHomeCorePos()));
                if (!drones.isEmpty()) {
                    detected = true;
                    skyGate.lastDetectionMode = "Elytra/Drone IFF";
                }
            }

            if (!detected) {
                double minAirY = core.getBlockPos().getY() + core.getShieldRadius() * 0.25D;
                List<Player> flyers = sl.getEntitiesOfClass(Player.class, approachVolume, p ->
                        p.isAlive() && !p.isSpectator()
                                && p.getY() >= minAirY
                                && (p.isFallFlying() || p.isPassenger())
                                && core.isOwnerOrAlly(p.getUUID()));
                if (!flyers.isEmpty()) {
                    detected = true;
                    skyGate.lastDetectionMode = "Elytra/Drone IFF";
                } else {
                    // Also check any non-player vehicle with an allied controlling passenger
                    List<Entity> vehicles = sl.getEntitiesOfClass(Entity.class, approachVolume, e ->
                            !(e instanceof Player) && e.getY() >= minAirY
                                    && e.getControllingPassenger() instanceof Player cp
                                    && core.isOwnerOrAlly(cp.getUUID()));
                    if (!vehicles.isEmpty()) {
                        detected = true;
                        skyGate.lastDetectionMode = "Elytra/Drone IFF";
                    }
                }
            }

            if (detected) {
                skyGate.holdOpenTicks = 40; // 2s hysteresis
                if (skyGate.tickCounter % 16 == 0) {
                    sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 1.2D, pos.getZ() + 0.5D, 4, 0.2, 0.4, 0.2, 0.02);
                }
            }
        }

        if (skyGate.holdOpenTicks > 0) {
            skyGate.holdOpenTicks--;
            skyGate.setGateOpenState(true);
        } else {
            skyGate.setGateOpenState(false);
        }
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
        if (linkedCorePos != null) tag.putLong("LinkedCore", linkedCorePos.asLong());
        tag.putBoolean("GateOpen", gateOpen);
        tag.putBoolean("Enabled", enabled);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        linkedCorePos = tag.contains("LinkedCore") ? BlockPos.of(tag.getLong("LinkedCore")) : null;
        gateOpen = tag.getBoolean("GateOpen");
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
        controllers.add(new AnimationController<>(this, "sky_gate_controller", 2,
                state -> state.setAndContinue(gateOpen ? ANIM_OPEN : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
