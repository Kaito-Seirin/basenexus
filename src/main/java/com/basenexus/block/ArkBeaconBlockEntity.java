package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.entity.ArkTurretEntity;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.item.BaseModuleItem;
import com.basenexus.item.DroneCoreItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.UUID;

public class ArkBeaconBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.ark_beacon.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.ark_beacon.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private BlockPos linkedCorePos;
    @Nullable
    private UUID activeDroneUuid;
    @Nullable
    private UUID turret1Uuid;
    @Nullable
    private UUID turret2Uuid;
    @Nullable
    private UUID targetPlayerUuid;
    private boolean active = false;
    private int activeTicks = 0;
    private int cooldownTicks = 0;

    public ArkBeaconBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ARK_BEACON_BE.get(), pos, state);
    }

    public boolean isActive() {
        return active;
    }

    public void autoLinkNearestCore(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity best = null;
        double bestDistSq = 4096.0D * 4096.0D;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isOwnerOrAlly(player.getUUID())) continue;
            double d = worldPosition.distSqr(core.getBlockPos());
            if (d <= bestDistSq) {
                bestDistSq = d;
                best = core;
            }
        }
        if (best != null) {
            this.linkedCorePos = best.getBlockPos().immutable();
            markDirtyAndSync();
        }
    }

    public void setLinkedCorePos(@Nullable BlockPos pos) {
        this.linkedCorePos = pos != null ? pos.immutable() : null;
        markDirtyAndSync();
    }

    public void activateEvacuation(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        if (cooldownTicks > 0) {
            player.displayClientMessage(Component.literal("§e[Маяк «Ковчег»]: Перезарядка (" + ((cooldownTicks + 19) / 20) + " с)."), true);
            return;
        }
        if (active) {
            player.displayClientMessage(Component.literal("§b[Маяк «Ковчег»]: §eЭвакуационный дрон уже в пути!"), true);
            return;
        }

        if (linkedCorePos == null) {
            autoLinkNearestCore(player);
        }
        if (linkedCorePos == null) {
            player.displayClientMessage(Component.literal("§c[Маяк «Ковчег»]: Нет привязанного Ядра Базы в этом измерении!"), true);
            return;
        }

        // Verify ownership & available drones (even when linkedCorePos is unloaded >256 blocks away)
        if (sl.isLoaded(linkedCorePos) && sl.getBlockEntity(linkedCorePos) instanceof BaseCoreBlockEntity core) {
            if (!core.isOwnerOrAlly(player.getUUID())) {
                player.displayClientMessage(Component.literal("§c[Маяк «Ковчег»]: Доступ запрещён! Вы не союзник привязанного Ядра."), true);
                return;
            }
            int totalEvacuators = countTotalEvacuators(sl, linkedCorePos, core);
            BaseCoreRegistry.updateCoreMeta(sl, linkedCorePos, core.getOwnerUuid(), core.getAllies(), totalEvacuators);
            if (!player.isCreative() && totalEvacuators <= 0) {
                player.displayClientMessage(Component.literal(
                        "§c[Маяк «Ковчег»]: Требуется Дрон-Эвакуатор! Поместите ядро эвакуатора в Ангар дронов T3 или установите модуль «Ангар дронов» в Ядро."), true);
                return;
            }
        } else {
            BaseCoreRegistry.CoreMeta meta = BaseCoreRegistry.getCoreMeta(sl, linkedCorePos);
            if (meta != null && !meta.isOwnerOrAlly(sl, player.getUUID())) {
                player.displayClientMessage(Component.literal("§c[Маяк «Ковчег»]: Доступ запрещён! Вы не союзник привязанного Ядра."), true);
                return;
            }
            if (meta == null || (!player.isCreative() && meta.evacuatorCount() <= 0)) {
                ChunkPos coreChunk = new ChunkPos(linkedCorePos);
                boolean wasForced = sl.getForcedChunks().contains(coreChunk.toLong());
                if (!wasForced) {
                    sl.setChunkForced(coreChunk.x, coreChunk.z, true);
                }
                try {
                    sl.getChunk(coreChunk.x, coreChunk.z);
                    if (!(sl.getBlockEntity(linkedCorePos) instanceof BaseCoreBlockEntity core)) {
                        player.displayClientMessage(Component.literal("§c[Маяк «Ковчег»]: Привязанное Ядро Базы не найдено!"), true);
                        return;
                    }
                    if (!core.isOwnerOrAlly(player.getUUID())) {
                        player.displayClientMessage(Component.literal("§c[Маяк «Ковчег»]: Доступ запрещён! Вы не союзник привязанного Ядра."), true);
                        return;
                    }
                    int totalEvacuators = countTotalEvacuators(sl, linkedCorePos, core);
                    BaseCoreRegistry.updateCoreMeta(sl, linkedCorePos, core.getOwnerUuid(), core.getAllies(), totalEvacuators);
                    if (!player.isCreative() && totalEvacuators <= 0) {
                        player.displayClientMessage(Component.literal(
                                "§c[Маяк «Ковчег»]: Требуется Дрон-Эвакуатор! Поместите ядро эвакуатора в Ангар дронов T3 или установите модуль «Ангар дронов» в Ядро."), true);
                        return;
                    }
                } finally {
                    if (!wasForced) {
                        sl.setChunkForced(coreChunk.x, coreChunk.z, false);
                    }
                }
            }
        }

        // 1. Deploy 2 native BaseNexus LZ defense turrets
        deployDefenseTurrets(sl, player.getUUID());

        // 2. Summon Evacuation Drone from BaseCore toward the Ark Beacon
        NexusDroneEntity drone = BaseNexusMod.NEXUS_DRONE_ENTITY.get().create(sl);
        if (drone != null) {
            double spawnX = linkedCorePos.getX() + 0.5D;
            double spawnY = linkedCorePos.getY() + 6.0D;
            double spawnZ = linkedCorePos.getZ() + 0.5D;
            // If core is very far (> 256 blocks), spawn drone at edge of loaded approach corridor so it arrives promptly
            double dist = Math.sqrt(worldPosition.distSqr(linkedCorePos));
            if (dist > 256.0D) {
                double dx = (worldPosition.getX() - linkedCorePos.getX()) / dist;
                double dz = (worldPosition.getZ() - linkedCorePos.getZ()) / dist;
                spawnX = worldPosition.getX() + 0.5D - dx * 96.0D;
                spawnZ = worldPosition.getZ() + 0.5D - dz * 96.0D;
                spawnY = worldPosition.getY() + 26.0D;
            }
            drone.moveTo(spawnX, spawnY, spawnZ, 0.0F, 0.0F);
            drone.setArkTempSpawned(true);
            drone.startArkEvacuation(player.getUUID(), worldPosition, linkedCorePos);
            sl.addFreshEntity(drone);
            this.activeDroneUuid = drone.getUUID();
        }

        this.targetPlayerUuid = player.getUUID();
        this.active = true;
        this.activeTicks = 0;
        this.cooldownTicks = 100;
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.2F, 1.1F);
        SelfDestructSequence.broadcastVoice(sl, worldPosition, 64.0D, "basenexus.sd.voice.ark_inbound");
        sl.sendParticles(ParticleTypes.END_ROD, worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D, 25, 0.4, 0.8, 0.4, 0.06);
        player.displayClientMessage(Component.literal("§b[Маяк «Ковчег»]: §aТурели развёрнуты! Дрон-эвакуатор вылетел с базы."), true);
        markDirtyAndSync();
    }

    private void deployDefenseTurrets(ServerLevel sl, UUID ownerUuid) {
        Direction facing = getBlockState().hasProperty(ArkBeaconBlock.FACING)
                ? getBlockState().getValue(ArkBeaconBlock.FACING)
                : Direction.NORTH;
        Direction right = facing.getClockWise();

        if (turret1Uuid == null || sl.getEntity(turret1Uuid) == null) {
            BlockPos p1 = findTurretGroundPos(sl, worldPosition.relative(right, 2).relative(facing, 1));
            ArkTurretEntity t1 = spawnTurret(sl, p1, ownerUuid);
            if (t1 != null) turret1Uuid = t1.getUUID();
        }
        if (turret2Uuid == null || sl.getEntity(turret2Uuid) == null) {
            BlockPos p2 = findTurretGroundPos(sl, worldPosition.relative(right.getOpposite(), 2).relative(facing, 1));
            ArkTurretEntity t2 = spawnTurret(sl, p2, ownerUuid);
            if (t2 != null) turret2Uuid = t2.getUUID();
        }
    }

    private BlockPos findTurretGroundPos(ServerLevel sl, BlockPos approx) {
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, approx.getX(), approx.getZ());
        if (Math.abs(y - worldPosition.getY()) > 4) {
            y = worldPosition.getY();
        }
        return new BlockPos(approx.getX(), y, approx.getZ());
    }

    @Nullable
    private ArkTurretEntity spawnTurret(ServerLevel sl, BlockPos pos, UUID ownerUuid) {
        ArkTurretEntity turret = BaseNexusMod.ARK_TURRET_ENTITY.get().create(sl);
        if (turret == null) return null;
        turret.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
        turret.configure(ownerUuid, worldPosition, 2400);
        sl.addFreshEntity(turret);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 12, 0.3, 0.3, 0.3, 0.04);
        return turret;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, ArkBeaconBlockEntity beacon) {
        if (!(level instanceof ServerLevel sl)) return;
        if (beacon.cooldownTicks > 0) {
            beacon.cooldownTicks--;
        }
        if (!beacon.active) return;

        beacon.activeTicks++;
        if (beacon.activeTicks % 10 == 0) {
            sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 1.5D, pos.getZ() + 0.5D, 3, 0.15, 0.5, 0.15, 0.02);
        }

        if (beacon.activeTicks % 5 == 0) {
            NexusDroneEntity drone = (beacon.activeDroneUuid != null && sl.getEntity(beacon.activeDroneUuid) instanceof NexusDroneEntity d) ? d : null;
            boolean droneAlive = drone != null && drone.isAlive() && drone.isArkEvacActive();

            if (droneAlive && (drone.getEvacPhase() == NexusDroneEntity.EvacPhase.CARRYING_PLAYER
                    || drone.getEvacPhase() == NexusDroneEntity.EvacPhase.LANDING_AT_CORE)) {
                beacon.detonateTacticalBlast(sl, pos);
                beacon.despawnTurrets(sl);
                beacon.active = false;
                beacon.activeDroneUuid = null;
                beacon.targetPlayerUuid = null;
                sl.removeBlock(pos, false);
                return;
            }

            if ((!droneAlive && beacon.activeTicks >= 20) || beacon.activeTicks > 2600) {
                if (!droneAlive && beacon.activeTicks >= 20 && beacon.targetPlayerUuid != null) {
                    Player target = sl.getPlayerByUUID(beacon.targetPlayerUuid);
                    if (target != null) {
                        Component msg = Component.literal("§c[Маяк «Ковчег»]: Дрон-эвакуатор уничтожен в полёте!");
                        target.displayClientMessage(msg, false);
                        target.displayClientMessage(msg, true);
                    }
                }
                beacon.despawnTurrets(sl);
                beacon.active = false;
                beacon.activeDroneUuid = null;
                beacon.targetPlayerUuid = null;
                sl.sendParticles(ParticleTypes.EXPLOSION, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 4, 0.3, 0.3, 0.3, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.6D, pos.getZ() + 0.5D, 18, 0.4, 0.4, 0.4, 0.08);
                sl.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.8F, 1.3F);
                sl.removeBlock(pos, false);
            }
        }
    }

    private static int countTotalEvacuators(ServerLevel sl, BlockPos corePos, BaseCoreBlockEntity core) {
        int dockedEvacuators = countDockedEvacuators(sl, corePos, 128.0D);
        int activeEvacuators = sl.getEntitiesOfClass(NexusDroneEntity.class,
                new AABB(corePos).inflate(128.0D),
                d -> d.isAlive() && !d.isArkEvacActive() && d.getRole() == NexusDroneEntity.Role.EVACUATOR).size();
        int droneBays = core.countModule(BaseModuleItem.ModuleType.DRONE_BAY);
        return dockedEvacuators + activeEvacuators + droneBays;
    }

    private static int countDockedEvacuators(ServerLevel sl, BlockPos corePos, double radius) {
        int total = 0;
        for (DroneHangarBlockEntity hangar : DroneHangarBlockEntity.findHangarsNear(sl, corePos, radius)) {
            CompoundTag hangarTag = hangar.saveWithoutMetadata(sl.registryAccess());
            NonNullList<ItemStack> items = NonNullList.withSize(Math.max(6, hangar.getMaxSlots()), ItemStack.EMPTY);
            ContainerHelper.loadAllItems(hangarTag, items, sl.registryAccess());
            for (int i = 0; i < hangar.getMaxSlots() && i < items.size(); i++) {
                ItemStack st = items.get(i);
                if (st.is(BaseNexusMod.DRONE_CORE_EVACUATOR.get())
                        || (st.getItem() instanceof DroneCoreItem dc && dc.getRole() == NexusDroneEntity.Role.EVACUATOR)) {
                    total++;
                }
            }
        }
        return total;
    }

    private void detonateTacticalBlast(ServerLevel sl, BlockPos pos) {
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.6D;
        double cz = pos.getZ() + 0.5D;
        AABB blastBox = new AABB(pos).inflate(10.0D);
        Vec3 center = new Vec3(cx, cy, cz);
        for (LivingEntity threat : sl.getEntitiesOfClass(LivingEntity.class, blastBox, ModIntegrations::isHostileThreat)) {
            if (!threat.isAlive()) continue;
            threat.hurt(sl.damageSources().explosion(null, null), 18.0F);
            Vec3 push = threat.position().subtract(center);
            if (push.lengthSqr() > 1e-4) {
                push = push.normalize().scale(1.2D);
                threat.push(push.x, 0.45D, push.z);
            }
        }
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 2, 0.4, 0.4, 0.4, 0.0);
        sl.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy + 0.4D, cz, 1, 0.0, 0.0, 0.0, 0.0);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 36, 1.5, 1.0, 1.5, 0.14);
        sl.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.4F, 0.95F);
    }

    private void despawnTurrets(ServerLevel sl) {
        if (turret1Uuid != null) {
            if (sl.getEntity(turret1Uuid) instanceof ArkTurretEntity t1) {
                sl.sendParticles(ParticleTypes.SMOKE, t1.getX(), t1.getY() + 0.6D, t1.getZ(), 10, 0.25, 0.25, 0.25, 0.02);
                t1.discard();
            }
            turret1Uuid = null;
        }
        if (turret2Uuid != null) {
            if (sl.getEntity(turret2Uuid) instanceof ArkTurretEntity t2) {
                sl.sendParticles(ParticleTypes.SMOKE, t2.getX(), t2.getY() + 0.6D, t2.getZ(), 10, 0.25, 0.25, 0.25, 0.02);
                t2.discard();
            }
            turret2Uuid = null;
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
        if (activeDroneUuid != null) tag.putUUID("ActiveDrone", activeDroneUuid);
        if (turret1Uuid != null) tag.putUUID("Turret1", turret1Uuid);
        if (turret2Uuid != null) tag.putUUID("Turret2", turret2Uuid);
        if (targetPlayerUuid != null) tag.putUUID("TargetPlayer", targetPlayerUuid);
        tag.putBoolean("Active", active);
        tag.putInt("ActiveTicks", activeTicks);
        tag.putInt("CooldownTicks", cooldownTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        linkedCorePos = tag.contains("LinkedCore") ? BlockPos.of(tag.getLong("LinkedCore")) : null;
        activeDroneUuid = tag.hasUUID("ActiveDrone") ? tag.getUUID("ActiveDrone") : null;
        turret1Uuid = tag.hasUUID("Turret1") ? tag.getUUID("Turret1") : null;
        turret2Uuid = tag.hasUUID("Turret2") ? tag.getUUID("Turret2") : null;
        targetPlayerUuid = tag.hasUUID("TargetPlayer") ? tag.getUUID("TargetPlayer") : null;
        active = tag.getBoolean("Active");
        activeTicks = tag.getInt("ActiveTicks");
        cooldownTicks = tag.getInt("CooldownTicks");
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
        controllers.add(new AnimationController<>(this, "ark_beacon_controller", 2,
                state -> state.setAndContinue(active ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
