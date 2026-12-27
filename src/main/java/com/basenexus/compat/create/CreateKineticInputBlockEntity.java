package com.basenexus.compat.create;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.IEnergyPortMaster;
import com.basenexus.block.IMultiblockMaster;
import com.basenexus.block.MultiblockHelper;
import com.basenexus.block.MultiblockRelocator;
import com.basenexus.block.NexusDummyBlock;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.config.BaseNexusConfig;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.*;

public class CreateKineticInputBlockEntity extends KineticBlockEntity implements GeoBlockEntity, IMultiblockMaster, IEnergyPortMaster {
    public static final int T0_CAPACITY = 16_000;
    public static final int T0_MAX_EXTRACT = 2_000;
    public static final int MK2_CAPACITY = 64_000;
    public static final int MK2_MAX_EXTRACT = 8_000;
    public static final int UPGRADE_DURATION_TICKS = 200; // 10 seconds
    private static final long CONFIRM_WINDOW_TICKS = 300L; // 15 seconds

    private static final int COST_IRON = 8;
    private static final int COST_COPPER = 6;
    private static final int COST_REDSTONE = 4;

    private static final RawAnimation ANIM_RUN = RawAnimation.begin().thenLoop("animation.kinetic_input.run");
    private static final RawAnimation ANIM_RUN_MK2 = RawAnimation.begin().thenLoop("animation.kinetic_input_mk2.run");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private static final class KineticEnergyStorage extends EnergyStorage {
        private final Runnable onChanged;

        KineticEnergyStorage(Runnable onChanged) {
            super(T0_CAPACITY, T0_MAX_EXTRACT, T0_MAX_EXTRACT);
            this.onChanged = onChanged;
        }

        void setTierStats(int capacity, int maxExtract) {
            this.capacity = capacity;
            this.maxReceive = maxExtract;
            this.maxExtract = maxExtract;
            if (this.energy > this.capacity) {
                this.energy = this.capacity;
            }
        }

        int getMaxExtractRate() {
            return this.maxExtract;
        }

        @Override
        public boolean canReceive() {
            return false;
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            return 0;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) onChanged.run();
            return ext;
        }

        int addGeneratedEnergy(int amount) {
            if (amount <= 0) return 0;
            int accepted = Math.min(this.capacity - this.energy, amount);
            if (accepted > 0) {
                this.energy += accepted;
                onChanged.run();
            }
            return accepted;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final KineticEnergyStorage energyStorage = new KineticEnergyStorage(this::setChanged);

    @Nullable
    private BlockPos corePos;
    private int kineticTier = 0; // 0 = 1x1x1, 1 = 3x2x1 MK2
    private int upgradingToTier = 0;
    private int upgradeTicksRemaining = 0;
    private int upgradeTotalTicks = 0;
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;
    private final Map<UUID, Long> confirmUntilByPlayer = new HashMap<>();

    private float lastRpm = 0.0F;
    private int lastFePerTick = 0;
    private transient boolean hadActiveRpm = false;
    private transient long lastStallWarnTick = -2400L;

    public CreateKineticInputBlockEntity(BlockEntityType<?> typeIn, BlockPos pos, BlockState state) {
        super(typeIn, pos, state);
    }

    @Override
    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public int getKineticTier() {
        return kineticTier;
    }

    public boolean isUpgrading() {
        return upgradingToTier > 0 && upgradeTicksRemaining > 0;
    }

    public int getUpgradeTicksRemaining() {
        return upgradeTicksRemaining;
    }

    public int getUpgradeTotalTicks() {
        return upgradeTotalTicks;
    }

    public boolean isDisassembling() {
        return disassembling;
    }

    @Nullable
    public BlockPos getCorePos() {
        return corePos;
    }

    public void updateCorePosIfUnset(BlockPos newCorePos) {
        if (this.corePos == null && newCorePos != null) {
            this.corePos = newCorePos.immutable();
            setChanged();
        }
    }

    public void onCoreRelocated(BlockPos oldCorePos, BlockPos newCorePos) {
        if (newCorePos == null) return;
        if (oldCorePos.equals(this.corePos) || (this.corePos == null && worldPosition.distSqr(newCorePos) <= 256.0D)) {
            this.corePos = newCorePos.immutable();
            setChanged();
        }
    }

    private Direction getRightAxis() {
        Direction facing = getBlockState().getValue(CreateKineticInputBlock.FACING);
        return facing.getAxis().isHorizontal() ? facing.getClockWise() : Direction.EAST;
    }

    public Set<BlockPos> computeMk2Footprint() {
        Set<BlockPos> set = new LinkedHashSet<>();
        Direction right = getRightAxis();
        for (int w = -1; w <= 1; w++) {
            for (int dy = 0; dy <= 1; dy++) {
                if (w == 0 && dy == 0) continue;
                set.add(worldPosition.relative(right, w).above(dy).immutable());
            }
        }
        return set;
    }

    @Override
    public boolean isEnergyPortDummy(BlockPos dummyPos) {
        if (kineticTier < 1) return false;
        int dy = dummyPos.getY() - worldPosition.getY();
        if (dy < 0 || dy > 1) return false;
        Direction facing = getBlockState().getValue(CreateKineticInputBlock.FACING);
        Direction right = getRightAxis();
        int dx = dummyPos.getX() - worldPosition.getX();
        int dz = dummyPos.getZ() - worldPosition.getZ();
        if (facing.getAxis().isHorizontal()) {
            int depth = dx * facing.getStepX() + dz * facing.getStepZ();
            if (depth != 0) return false;
        } else if (dz != 0) {
            return false;
        }
        int w = dx * right.getStepX() + dz * right.getStepZ();
        // Lower side ports (-1, 0), (+1, 0) and top center port (0, 1)
        return (dy == 0 && Math.abs(w) == 1) || (dy == 1 && w == 0);
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        disassembleMultiblock();
        if (kineticTier < 1) {
            setChanged();
            return;
        }
        for (BlockPos dp : computeMk2Footprint()) {
            BlockState bs = sl.getBlockState(dp);
            if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
                sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                    dummy.setMasterPos(worldPosition);
                }
                sl.invalidateCapabilities(dp);
                sl.updateNeighborsAt(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get());
                dummyPositions.add(dp.immutable());
            }
        }
        setChanged();
    }

    public void disassembleMultiblock() {
        if (disassembling || !(level instanceof ServerLevel sl) || dummyPositions.isEmpty()) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level != null && !level.isClientSide) {
            sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level != null && level.isClientSide);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    private static final VoxelShape MK2_TOP_SHAPE = Block.box(0, 0, 0, 16, 15.6, 16);

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        if (dummyPos.getY() - worldPosition.getY() >= 1) {
            return MK2_TOP_SHAPE;
        }
        return Shapes.block();
    }

    public void handleUpgraderClick(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        if (kineticTier >= 1) {
            player.displayClientMessage(Component.literal("§a[Кинетический ввод MK2] Уже улучшен до 3×2×1!"), true);
            return;
        }
        if (getBlockState().getValue(CreateKineticInputBlock.FACING).getAxis().isVertical()) {
            player.displayClientMessage(Component.literal("§c[Кинетический ввод] Улучшение до MK2 (3×2×1) возможно только при горизонтальной установке!"), false);
            return;
        }
        if (isUpgrading()) {
            int pct = upgradeTotalTicks > 0 ? Math.min(100, Math.round(((upgradeTotalTicks - upgradeTicksRemaining) * 100.0F) / upgradeTotalTicks)) : 0;
            int sec = (upgradeTicksRemaining + 19) / 20;
            player.displayClientMessage(Component.literal("§e[Кинетический ввод] Идёт улучшение до MK2: §f" + pct + "% §7(" + sec + "с)"), true);
            return;
        }

        Set<BlockPos> footprint = computeMk2Footprint();
        Set<BlockPos> ignoreSelf = Set.of(worldPosition.immutable());
        MultiblockRelocator.RelocationResult check = MultiblockRelocator.clearZoneForMultiblock(sl, footprint, ignoreSelf, corePos, true);
        if (!check.success()) {
            player.displayClientMessage(check.errorMessage() != null
                    ? check.errorMessage()
                    : Component.literal("§cМесто для MK2 (3×2×1) заблокировано!"), false);
            return;
        }

        long now = sl.getGameTime();
        Long confirmUntil = confirmUntilByPlayer.get(player.getUUID());
        if (confirmUntil == null || now > confirmUntil) {
            confirmUntilByPlayer.put(player.getUUID(), now + CONFIRM_WINDOW_TICKS);
            String relocateHint = check.relocatedCount() > 0
                    ? " §e(будет безопасно перенесено блоков: " + check.relocatedCount() + ")"
                    : "";
            player.displayClientMessage(Component.literal(
                    "§6[Кинетический ввод → MK2 (3×2×1)] §fМесто свободно!" + relocateHint
                            + "\n§7Ресурсы: §f" + COST_IRON + "× железный слиток, " + COST_COPPER + "× медный слиток, " + COST_REDSTONE + "× редстоун"
                            + "\n§aНажмите ПКМ картой ещё раз в течение 15 сек для запуска улучшения."
            ), false);
            sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.7F, 1.25F);
            return;
        }

        // 2nd click within 15s: consume resources (free in creative) and start upgrade timer
        confirmUntilByPlayer.remove(player.getUUID());
        if (!player.isCreative()) {
            if (countItem(player.getInventory(), Items.IRON_INGOT) < COST_IRON
                    || countItem(player.getInventory(), Items.COPPER_INGOT) < COST_COPPER
                    || countItem(player.getInventory(), Items.REDSTONE) < COST_REDSTONE) {
                player.displayClientMessage(Component.literal(
                        "§cНедостаточно ресурсов! Нужно: " + COST_IRON + "× железо, "
                                + COST_COPPER + "× медь, " + COST_REDSTONE + "× редстоун."), false);
                return;
            }
            consumeItem(player.getInventory(), Items.IRON_INGOT, COST_IRON);
            consumeItem(player.getInventory(), Items.COPPER_INGOT, COST_COPPER);
            consumeItem(player.getInventory(), Items.REDSTONE, COST_REDSTONE);
        }

        this.upgradingToTier = 1;
        this.upgradeTotalTicks = UPGRADE_DURATION_TICKS;
        this.upgradeTicksRemaining = UPGRADE_DURATION_TICKS;
        BaseCoreBlockEntity core = getLinkedCore();
        if (core != null && !core.isInoperable()) {
            core.spawnBuilderDrones(sl, 1);
        }
        sl.playSound(null, worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.9F, 1.15F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5,
                16, 0.6, 0.6, 0.6, 0.08);
        player.displayClientMessage(Component.literal("§b[Кинетический ввод] §eЗапущено улучшение до MK2 (3×2×1) — 10 сек!"), true);
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private void completeMk2Upgrade(ServerLevel sl) {
        Set<BlockPos> footprint = computeMk2Footprint();
        Set<BlockPos> ignoreSelf = Set.of(worldPosition.immutable());
        MultiblockRelocator.RelocationResult rel = MultiblockRelocator.clearZoneForMultiblock(sl, footprint, ignoreSelf, corePos, false);
        if (!rel.success()) {
            this.upgradeTicksRemaining = 40;
            Component err = rel.errorMessage() != null
                    ? rel.errorMessage()
                    : Component.literal("§cУлучшение Кинетического ввода приостановлено: мешают блоки!");
            for (Player p : sl.getEntitiesOfClass(Player.class, new AABB(worldPosition).inflate(24.0D))) {
                p.displayClientMessage(err, false);
            }
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            return;
        }

        this.upgradingToTier = 0;
        this.upgradeTicksRemaining = 0;
        this.upgradeTotalTicks = 0;
        this.kineticTier = 1;
        this.energyStorage.setTierStats(MK2_CAPACITY, MK2_MAX_EXTRACT);
        assembleMultiblock();
        sl.invalidateCapabilities(worldPosition);
        sl.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.1F, 1.3F);
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5,
                28, 1.0, 0.9, 0.8, 0.1);
        for (Player p : sl.getEntitiesOfClass(Player.class, new AABB(worldPosition).inflate(24.0D))) {
            p.displayClientMessage(Component.literal("§b[Кинетический ввод] §aУлучшение до MK2 (3×2×1) завершено! Буфер: 64 000 FE, порты: боковые нижние и верхний центр."), true);
            if (p instanceof net.minecraft.server.level.ServerPlayer sp) {
                com.basenexus.event.NexusAdvancements.grant(sp, "kinetic_mk2");
            }
        }
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private static int countItem(Inventory inv, Item item) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item)) total += st.getCount();
        }
        return total;
    }

    private static void consumeItem(Inventory inv, Item item, int amount) {
        int remaining = amount;
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item)) {
                int take = Math.min(remaining, st.getCount());
                st.shrink(take);
                remaining -= take;
            }
        }
        inv.setChanged();
    }

    @Override
    public float calculateStressApplied() {
        float impact = 16.0F;
        this.lastStressApplied = impact;
        return impact;
    }

    public static int rpmToFePerTick(float absRpm) {
        if (absRpm <= 0.05F) return 0;
        int base;
        if (absRpm <= 16.0F) base = Math.max(1, Math.round(20.0F * (absRpm / 16.0F)));
        else if (absRpm <= 32.0F) base = Math.round(20.0F + (absRpm - 16.0F) / 16.0F * 60.0F);
        else if (absRpm <= 64.0F) base = Math.round(80.0F + (absRpm - 32.0F) / 32.0F * 240.0F);
        else if (absRpm <= 128.0F) base = Math.round(320.0F + (absRpm - 64.0F) / 64.0F * 880.0F);
        else base = Math.round(1200.0F + (absRpm - 128.0F) * 10.0F);

        // #3 Kinetic Overclock bonus at high RPM (128+ = +25%, 224+ = +45%)
        float ocMult = absRpm >= 224.0F ? 1.45F : (absRpm >= 128.0F ? 1.25F : 1.0F);
        return Math.max(1, Math.round(base * ocMult * BaseNexusConfig.KINETIC_FE_MULTIPLIER.get().floatValue()));
    }

    private boolean hasAdjacentCoolingFan(boolean requireActiveSpeed) {
        if (level == null) return false;
        for (Direction dir : Direction.values()) {
            BlockPos adj = worldPosition.relative(dir);
            if (level.isLoaded(adj) && level.getBlockEntity(adj) instanceof EncasedFanBlockEntity fan) {
                if (!requireActiveSpeed || Math.abs(fan.getSpeed()) >= 16.0F) {
                    return true;
                }
            }
        }
        return false;
    }

    public void sendStatusMessage(Player player) {
        float absRpm = Math.abs(getSpeed());
        String ocStr = absRpm >= 224.0F ? " §d[Разгон +45%]" : (absRpm >= 128.0F ? " §b[Разгон +25%]" : "");
        BaseCoreBlockEntity core = getLinkedCore();
        String coreStatus = core != null ? "§aПривязан к Ядру" : "§cЯдро не найдено";
        String fanStatus;
        if (hasAdjacentCoolingFan(true)) {
            boolean activelyCooling = core != null && core.getOverheatProgress() > 0.0F;
            fanStatus = activelyCooling ? " §b| §3Вентилятор: ОХЛАЖДЕНИЕ" : " §b| §3Вентилятор: OK";
        } else if (hasAdjacentCoolingFan(false)) {
            fanStatus = " §7| Вентилятор: <16 RPM";
        } else {
            fanStatus = " §7| Вентилятор: нет";
        }
        String tierTag = kineticTier >= 1 ? " MK2" : " T0";
        String upgStr = isUpgrading()
                ? " §7| §bАпгрейд: " + ((upgradeTicksRemaining + 19) / 20) + "с"
                : "";
        player.displayClientMessage(Component.literal("§6[Кинетический ввод Create" + tierTag + "] " + coreStatus
                + " §7| §fRPM: §e" + Math.round(absRpm) + ocStr
                + " §7| §a+" + lastFePerTick + " FE/тик"
                + " §7| §eБуфер: " + energyStorage.getEnergyStored() + "/" + energyStorage.getMaxEnergyStored()
                + upgStr
                + fanStatus), true);
    }

    public void linkToCore(BaseCoreBlockEntity core) {
        this.corePos = core.getBlockPos().immutable();
        setChanged();
    }

    @Nullable
    public BaseCoreBlockEntity getLinkedCore() {
        if (level == null) return null;
        if (corePos != null && level.isLoaded(corePos) && level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c && !c.isRemoved()) {
            if (worldPosition.distSqr(c.getBlockPos()) <= 256.0D) {
                return c;
            }
        }
        return BaseCoreRegistry.findNearestCore(level, worldPosition, 16.0D);
    }

    public float getLastRpm() {
        return Math.abs(getSpeed()) > 0.05F ? getSpeed() : lastRpm;
    }

    public int getLastFePerTick() {
        return lastFePerTick;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel sl)) return;

        float rpm = getSpeed();
        int fe = rpmToFePerTick(Math.abs(rpm));
        boolean changed = Math.abs(rpm - lastRpm) > 0.1F || fe != lastFePerTick;
        lastRpm = rpm;
        lastFePerTick = fe;

        if (fe > 0) {
            energyStorage.addGeneratedEnergy(fe);
            hadActiveRpm = true;
        } else if (hadActiveRpm) {
            hadActiveRpm = false;
            BaseCoreBlockEntity core = getLinkedCore();
            if (core != null && !core.isInoperable() && sl.getGameTime() - lastStallWarnTick >= 1200L) {
                lastStallWarnTick = sl.getGameTime();
                com.basenexus.block.SelfDestructSequence.broadcastVoice(sl, worldPosition, 64.0D, "basenexus.sd.voice.diag_kinetic_stall");
            }
        }

        // #3 Create Encased Fan active cooling for linked Core overheat
        if (sl.getGameTime() % 5L == 0L && hasAdjacentCoolingFan(true)) {
            BaseCoreBlockEntity core = getLinkedCore();
            if (core != null && core.getOverheatProgress() > 0.0F) {
                core.coolOverheat(1.25F);
                sl.sendParticles(ParticleTypes.SNOWFLAKE, worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5, 2, 0.25, 0.2, 0.25, 0.02);
                sl.sendParticles(ParticleTypes.CLOUD, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5, 2, 0.2, 0.15, 0.2, 0.03);
                if (sl.getGameTime() % 20L == 0L) {
                    sl.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.5F);
                }
            }
        }

        // Timed upgrade T0 -> MK2 (3x2x1)
        if (upgradingToTier > 0 && upgradeTicksRemaining > 0) {
            upgradeTicksRemaining--;
            if (sl.getGameTime() % 10L == 0L) {
                for (BlockPos fp : computeMk2Footprint()) {
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, fp.getX() + 0.5, fp.getY() + 0.5, fp.getZ() + 0.5,
                            2, 0.25, 0.25, 0.25, 0.03);
                }
            }
            if (sl.getGameTime() % 20L == 0L) {
                sl.playSound(null, worldPosition, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.25F, 1.35F);
                changed = true;
            }
            if (upgradeTicksRemaining <= 0) {
                completeMk2Upgrade(sl);
                return;
            }
        }

        // T0 direct FE feed into linked Core when touching face, edge, or corner (distSqr <= 9.0)
        if (kineticTier == 0 && energyStorage.getEnergyStored() > 0 && corePos != null
                && worldPosition.distSqr(corePos) <= 9.0D && sl.isLoaded(corePos)
                && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity directCore && !directCore.isRemoved()) {
            int canPush = Math.min(energyStorage.getEnergyStored(), energyStorage.getMaxExtractRate());
            int pushed = directCore.getEnergyStorage().receiveEnergy(canPush, false);
            if (pushed > 0) {
                energyStorage.extractEnergy(pushed, false);
            }
        }

        // Push buffered energy to physically adjacent IEnergyStorage blocks (from master & MK2 FE ports)
        if (energyStorage.getEnergyStored() > 0) {
            int maxPush = energyStorage.getMaxExtractRate();
            Set<BlockPos> selfSet = new HashSet<>(dummyPositions);
            selfSet.add(worldPosition);
            List<BlockPos> origins = new ArrayList<>();
            origins.add(worldPosition);
            if (kineticTier >= 1) {
                for (BlockPos dp : dummyPositions) {
                    if (isEnergyPortDummy(dp)) origins.add(dp);
                }
            }
            outer:
            for (BlockPos origin : origins) {
                for (Direction dir : Direction.values()) {
                    BlockPos adj = origin.relative(dir);
                    if (selfSet.contains(adj) || !sl.isLoaded(adj)) continue;
                    IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
                    if (target != null && target.canReceive()) {
                        int canPush = Math.min(energyStorage.getEnergyStored(), maxPush);
                        int pushed = target.receiveEnergy(canPush, false);
                        if (pushed > 0) {
                            energyStorage.extractEnergy(pushed, false);
                        }
                    }
                    if (energyStorage.getEnergyStored() <= 0) break outer;
                }
            }
        }

        if (changed) {
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ctrl", 2, s -> {
            float spd = Math.abs(getLastRpm());
            if (spd < 0.05F) return PlayState.STOP;
            s.setControllerSpeed(Math.max(0.25F, Math.min(4.0F, spd / 64.0F)));
            return s.setAndContinue(kineticTier >= 1 ? ANIM_RUN_MK2 : ANIM_RUN);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (corePos != null) {
            tag.putInt("CoreX", corePos.getX());
            tag.putInt("CoreY", corePos.getY());
            tag.putInt("CoreZ", corePos.getZ());
        }
        tag.putInt("KineticTier", kineticTier);
        tag.putInt("UpgradingToTier", upgradingToTier);
        tag.putInt("UpgradeTicksRem", upgradeTicksRemaining);
        tag.putInt("UpgradeTotalTicks", upgradeTotalTicks);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putFloat("LastRpm", lastRpm);
        tag.putInt("LastFe", lastFePerTick);
        tag.putInt("StoredFe", energyStorage.getEnergyStored());
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains("CoreX")) {
            corePos = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
        } else {
            corePos = null;
        }
        kineticTier = Math.max(0, Math.min(1, tag.getInt("KineticTier")));
        upgradingToTier = Math.max(0, Math.min(1, tag.getInt("UpgradingToTier")));
        upgradeTicksRemaining = Math.max(0, tag.getInt("UpgradeTicksRem"));
        upgradeTotalTicks = Math.max(0, tag.getInt("UpgradeTotalTicks"));
        MultiblockHelper.loadDummies(tag, dummyPositions);
        if (kineticTier >= 1) {
            energyStorage.setTierStats(MK2_CAPACITY, MK2_MAX_EXTRACT);
        } else {
            energyStorage.setTierStats(T0_CAPACITY, T0_MAX_EXTRACT);
        }
        lastRpm = tag.getFloat("LastRpm");
        lastFePerTick = tag.getInt("LastFe");
        if (tag.contains("StoredFe")) {
            int stored = tag.getInt("StoredFe");
            energyStorage.setStoredEnergy(stored);
        }
    }
}
