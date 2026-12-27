package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.item.CoreUpgraderItem;
import com.basenexus.item.DroneCoreItem;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Физический Ангар дронов Нексуса (мультиблок 3x2x3, Тиры T1->T3).
 * Хранит физические DroneCoreItem, заряжает их от сети Ядра и выпускает с посадочной площадки.
 */
public class DroneHangarBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.drone_hangar.idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private static final Map<Level, Set<BlockPos>> ACTIVE_HANGARS = Collections.synchronizedMap(new WeakHashMap<>());

    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    private int hangarTier = 1; // 1 -> 2 slots, 2 -> 4 slots (+LOGISTICS), 3 -> 6 slots (+EVACUATOR)
    private final SimpleContainer droneSlots = new SimpleContainer(6) {
        @Override
        public void setChanged() {
            super.setChanged();
            DroneHangarBlockEntity.this.setChanged();
        }
    };
    private final UUID[] activeDroneIds = new UUID[6];

    private final EnergyStorage storage = new EnergyStorage(50_000, 2_000, 0) {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    };

    private static final VoxelShape PAD_SHAPE = Block.box(0, 0, 0, 16, 10.5, 16);
    private static final VoxelShape GANTRY_SHAPE = Block.box(1, 0, 1, 15, 10.5, 15);

    public DroneHangarBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.DRONE_HANGAR_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public int getHangarTier() { return hangarTier; }
    public int getMaxSlots() { return Math.min(6, hangarTier * 2); }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            ACTIVE_HANGARS.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            Set<BlockPos> set = ACTIVE_HANGARS.get(level);
            if (set != null) set.remove(worldPosition);
        }
        super.setRemoved();
    }

    public static List<DroneHangarBlockEntity> findHangarsNear(ServerLevel sl, BlockPos center, double radius) {
        Set<BlockPos> set = ACTIVE_HANGARS.get(sl);
        if (set == null || set.isEmpty()) return List.of();
        double rSq = radius * radius;
        List<DroneHangarBlockEntity> res = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (p.distSqr(center) <= rSq && sl.isLoaded(p) && sl.getBlockEntity(p) instanceof DroneHangarBlockEntity h && !h.isRemoved()) {
                    res.add(h);
                }
            }
        }
        return res;
    }

    public static int countDockedBuilders(ServerLevel sl, BlockPos corePos, double radius) {
        int total = 0;
        for (DroneHangarBlockEntity h : findHangarsNear(sl, corePos, radius)) {
            for (int i = 0; i < h.getMaxSlots(); i++) {
                ItemStack st = h.droneSlots.getItem(i);
                if (st.getItem() instanceof DroneCoreItem dc && dc.getRole() == NexusDroneEntity.Role.BUILDER) {
                    total++;
                }
            }
        }
        return total;
    }

    public static boolean dispatchSosEvacuator(ServerLevel sl, BaseCoreBlockEntity core, ServerPlayer target) {
        for (DroneHangarBlockEntity h : findHangarsNear(sl, core.getBlockPos(), 128.0D)) {
            if (h.hangarTier < 3) continue;
            for (int i = 0; i < h.getMaxSlots(); i++) {
                ItemStack st = h.droneSlots.getItem(i);
                if (st.getItem() instanceof DroneCoreItem dc && dc.getRole() == NexusDroneEntity.Role.EVACUATOR) {
                    BlockPos cp = core.getBlockPos();
                    target.teleportTo(cp.getX() + 3.5D, cp.getY() + 1.0D, cp.getZ() + 3.5D);
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 140, 1, false, true));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 1, false, true));
                    sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, target.getX(), target.getY() + 1.0D, target.getZ(), 24, 0.6, 0.8, 0.6, 0.15);
                    sl.playSound(null, target.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.2F, 1.35F);
                    target.displayClientMessage(Component.literal("§d[SOS Эвакуация] §aДрон-Эвакуатор из Ангара T3 доставил вас к Ядру!"), true);
                    return true;
                }
            }
        }
        return false;
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 1, 0, 1, 1);
        setChanged();
    }

    public void dropInventoryAndDisassemble() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembling = true;
        try {
            // Recall active drones and drop physical DroneCoreItems cleanly
            for (int i = 0; i < activeDroneIds.length; i++) {
                if (activeDroneIds[i] != null) {
                    Entity e = sl.getEntity(activeDroneIds[i]);
                    if (e != null) e.discard();
                    activeDroneIds[i] = null;
                }
            }
            Containers.dropContents(sl, worldPosition, droneSlots);
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            ItemStack held = player.getMainHandItem();
            if (!held.isEmpty() && tryHandleItemUse(player, held)) {
                return InteractionResult.CONSUME;
            }
            handleEmptyInteract(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        int dy = dummyPos.getY() - worldPosition.getY();
        int dx = Math.abs(dummyPos.getX() - worldPosition.getX());
        int dz = Math.abs(dummyPos.getZ() - worldPosition.getZ());
        if (dy == 0) return PAD_SHAPE;
        if (dx == 1 && dz == 1) return GANTRY_SHAPE;
        return Shapes.empty();
    }

    @Override
    public VoxelShape getDummyCollisionShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        return getDummyShape(dummyPos, state, lvl, ctx);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            dropInventoryAndDisassemble();
            sl.destroyBlock(worldPosition, true);
        }
    }

    public boolean tryHandleItemUse(Player player, ItemStack stack) {
        if (!(level instanceof ServerLevel sl)) return false;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 96.0D);
        if (core != null && !core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет прав доступа к Ангару этого Ядра!"), true);
            return true;
        }

        // 1. Upgrade Hangar T1 -> T2 -> T3 with CoreUpgraderItem
        if (stack.getItem() instanceof CoreUpgraderItem upg) {
            int nextTier = hangarTier + 1;
            if (hangarTier >= 3) {
                player.displayClientMessage(Component.literal("§e[Ангар дронов] Максимальный тир T3 уже достигнут!"), true);
                return true;
            }
            if (upg.getTargetTier() != nextTier) {
                player.displayClientMessage(Component.literal("§e[Ангар дронов] Нужен Апгрейдер Ядра T" + nextTier + " для улучшения Ангара."), true);
                return true;
            }
            hangarTier = nextTier;
            if (!player.isCreative()) stack.shrink(1);
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.25F);
            sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, worldPosition.getX() + 0.5, worldPosition.getY() + 1.5, worldPosition.getZ() + 0.5, 24, 1.0, 0.8, 1.0, 0.1);
            player.displayClientMessage(Component.literal("§b[Ангар дронов] §aУлучшен до Тира T" + hangarTier + " (слотов: " + getMaxSlots() + ")!"), true);
            markAndSync();
            return true;
        }

        // 2. Dock a physical DroneCoreItem into the Hangar
        if (stack.getItem() instanceof DroneCoreItem dc) {
            if (hangarTier < dc.getRequiredHangarTier()) {
                player.displayClientMessage(Component.literal("§c[Ангар дронов] Для роли " + dc.getRole().name()
                        + " требуется Ангар Тира T" + dc.getRequiredHangarTier() + "!"), true);
                return true;
            }
            for (int i = 0; i < getMaxSlots(); i++) {
                if (droneSlots.getItem(i).isEmpty()) {
                    droneSlots.setItem(i, stack.copyWithCount(1));
                    if (!player.isCreative()) stack.shrink(1);
                    spawnDroneForSlot(sl, i, dc.getRole(), core);
                    sl.playSound(null, worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.65F, 1.4F);
                    player.displayClientMessage(Component.literal("§b[Ангар T" + hangarTier + "] §aУстановлен и запущен дрон: §e" + dc.getRole().name()), true);
                    markAndSync();
                    return true;
                }
            }
            player.displayClientMessage(Component.literal("§e[Ангар T" + hangarTier + "] Все слоты заняты (" + getMaxSlots() + "/" + getMaxSlots() + ")!"), true);
            return true;
        }

        return false;
    }

    public void handleEmptyInteract(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 96.0D);
        if (core != null && !core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет прав доступа к Ангару!"), true);
            return;
        }

        if (player.isShiftKeyDown()) {
            // Recall and retrieve last docked DroneCoreItem
            for (int i = getMaxSlots() - 1; i >= 0; i--) {
                ItemStack st = droneSlots.getItem(i);
                if (!st.isEmpty()) {
                    if (activeDroneIds[i] != null) {
                        Entity e = sl.getEntity(activeDroneIds[i]);
                        if (e != null) e.discard();
                        activeDroneIds[i] = null;
                    }
                    ItemStack taken = droneSlots.removeItemNoUpdate(i);
                    if (!player.getInventory().add(taken)) {
                        player.drop(taken, false);
                    }
                    player.displayClientMessage(Component.literal("§b[Ангар T" + hangarTier + "] §eОтозван и извлечён корпус дрона."), true);
                    markAndSync();
                    return;
                }
            }
            player.displayClientMessage(Component.literal("§7[Ангар T" + hangarTier + "] В ангаре нет дронов."), true);
            return;
        }

        // Report status and ensure all docked drones are dispatched
        int docked = 0;
        StringBuilder roles = new StringBuilder();
        for (int i = 0; i < getMaxSlots(); i++) {
            ItemStack st = droneSlots.getItem(i);
            if (!st.isEmpty() && st.getItem() instanceof DroneCoreItem dc) {
                docked++;
                if (!roles.isEmpty()) roles.append(", ");
                roles.append(dc.getRole().name());
                ensureDroneAlive(sl, i, dc.getRole(), core);
            }
        }
        player.displayClientMessage(Component.literal(
                "§b[Ангар дронов T" + hangarTier + "] §fСлоты: §e" + docked + "/" + getMaxSlots()
                        + (docked > 0 ? " §7[" + roles + "]" : " §7(ПКМ корпусом дрона для установки; Shift+ПКМ извлечь)")
        ), true);
    }

    private void ensureDroneAlive(ServerLevel sl, int slot, NexusDroneEntity.Role role, @Nullable BaseCoreBlockEntity core) {
        if (activeDroneIds[slot] != null) {
            Entity existing = sl.getEntity(activeDroneIds[slot]);
            if (existing != null && existing.isAlive()) {
                return;
            }
            activeDroneIds[slot] = null;
        }
        spawnDroneForSlot(sl, slot, role, core);
    }

    private void spawnDroneForSlot(ServerLevel sl, int slot, NexusDroneEntity.Role role, @Nullable BaseCoreBlockEntity core) {
        NexusDroneEntity drone = BaseNexusMod.NEXUS_DRONE_ENTITY.get().create(sl);
        if (drone == null) return;
        drone.setRole(role);
        drone.setHomeCorePos(core != null ? core.getBlockPos() : worldPosition);
        drone.setHangarPos(worldPosition);
        double ang = (Math.PI * 2.0D * slot) / Math.max(1, getMaxSlots());
        drone.moveTo(worldPosition.getX() + 0.5D + Math.cos(ang) * 0.8D,
                worldPosition.getY() + 2.2D,
                worldPosition.getZ() + 0.5D + Math.sin(ang) * 0.8D,
                0.0F, 0.0F);
        sl.addFreshEntity(drone);
        activeDroneIds[slot] = drone.getUUID();
        sl.sendParticles(ParticleTypes.END_ROD, worldPosition.getX() + 0.5, worldPosition.getY() + 1.8, worldPosition.getZ() + 0.5, 10, 0.5, 0.4, 0.5, 0.04);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, DroneHangarBlockEntity be) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 60L != 0L) return;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, pos, 96.0D);
        if (core != null && core.isInoperable()) return;
        for (int i = 0; i < be.getMaxSlots(); i++) {
            ItemStack st = be.droneSlots.getItem(i);
            if (!st.isEmpty() && st.getItem() instanceof DroneCoreItem dc) {
                be.ensureDroneAlive(sl, i, dc.getRole(), core);
            }
        }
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
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putInt("HangarTier", hangarTier);
        ContainerHelper.saveAllItems(tag, droneSlots.getItems(), registries);
        for (int i = 0; i < activeDroneIds.length; i++) {
            if (activeDroneIds[i] != null) {
                tag.putUUID("DroneUUID_" + i, activeDroneIds[i]);
            }
        }
        tag.putInt("Energy", storage.getEnergyStored());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
        hangarTier = Math.max(1, Math.min(3, tag.contains("HangarTier") ? tag.getInt("HangarTier") : 1));
        ContainerHelper.loadAllItems(tag, droneSlots.getItems(), registries);
        for (int i = 0; i < activeDroneIds.length; i++) {
            activeDroneIds[i] = tag.hasUUID("DroneUUID_" + i) ? tag.getUUID("DroneUUID_" + i) : null;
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

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "hangar_ctrl", 5, s -> s.setAndContinue(ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
