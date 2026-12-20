package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.item.BaseModuleItem;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.*;

public class BaseCoreBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int MAX_TIER = 3;
    public static final int[] TIER_RADII = {8, 14, 22, 32};
    public static final float[] TIER_MAX_SHIELD = {450F, 1200F, 3200F, 7500F};
    public static final float[] TIER_REGEN_PER_SEC = {2.0F, 6.0F, 14.0F, 30.0F};
    public static final int[] TIER_FE_UPKEEP = {20, 80, 320, 1200};
    public static final float[] TIER_CORE_HP = {500F, 1200F, 2500F, 5000F};
    public static final int[] TIER_SLOTS = {1, 2, 4, 6};
    public static final int[] TIER_MAX_ENERGY = {50_000, 200_000, 800_000, 3_000_000};
    public static final float[] TIER_EXPEL_MAX_HP = {25F, 40F, 65F, 100F};
    public static final int OVERHEAT_COOLDOWN_TICKS = 300; // 15 seconds
    public static final int BACKUP_CHARGE_DURATION = 600; // 30 seconds
    public static final int EMERGENCY_INVULN_TICKS = 100; // 5 seconds
    public static final int MANUAL_TOGGLE_COOLDOWN_TICKS = 100; // 5 seconds

    private static final RawAnimation[] ANIM_IDLE_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.idle")
    };
    private static final RawAnimation[] ANIM_OVERDRIVE_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.overdrive")
    };
    private static final RawAnimation ANIM_BROKEN = RawAnimation.begin().thenLoop("animation.base_core_broken.broken");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final SelfDestructSequence selfDestruct = new SelfDestructSequence();
    private final DroneBuildQueue droneBuildQueue = new DroneBuildQueue();

    private int tier = 0;
    private float coreHp = TIER_CORE_HP[0];
    private float shieldHp = TIER_MAX_SHIELD[0];
    private int energyStored = 0;

    private boolean shieldActive = false;
    private boolean manualDisabled = false;
    private int toggleCooldownTicks = 0;

    private float overheatProgress = 0.0F; // 0..100
    private int overheatCooldownTicks = 0; // 15s (300 ticks) when 100% reached
    private int backupChargeTicks = 0;     // 30s (600 ticks) after shield breach
    private int invulnerableTicks = 0;     // 5s (100 ticks) from Emergency module
    private boolean overloaded = false;    // Halves regen until repaired with core_repair_kit

    private boolean strictWall = true;
    private int moduleEnabledMask = 0b111111;
    private int shieldColorRgb = 0x00E5FF;
    private int shieldShapeMode = 0; // 0=Sphere, 1=Cube, 2=Contour

    @Nullable
    private UUID ownerUuid;
    private final Set<UUID> allies = new HashSet<>();
    private final SimpleContainer modules = new SimpleContainer(6) {
        @Override
        public void setChanged() {
            super.setChanged();
            BaseCoreBlockEntity.this.setChanged();
        }
    };

    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;
    private boolean upgradingMove = false;

    @Nullable
    private UUID lastRepairer;
    private long lastRepairTick = -100L;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (maxReceive <= 0 || isBroken()) return 0;
            int space = getMaxEnergyStored() - energyStored;
            int accepted = Math.min(space, maxReceive);
            if (!simulate && accepted > 0) {
                energyStored += accepted;
                if (level != null && !level.isClientSide && level.getGameTime() % 10L == 0L) {
                    markDirtyAndSync();
                } else {
                    setChanged();
                }
            }
            return accepted;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return energyStored;
        }

        @Override
        public int getMaxEnergyStored() {
            return BaseCoreBlockEntity.this.getMaxEnergy();
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return !isBroken();
        }
    };

    public BaseCoreBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.BASE_CORE_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public int packFlags() {
        int f = 0;
        if (shieldActive) f |= 1;
        if (isBroken()) f |= 2;
        if (strictWall) f |= 4;
        if (overloaded) f |= 8;
        if (backupChargeTicks > 0) f |= 16;
        if (hasModule(ModuleType.OVERDRIVE)) f |= 32;
        if (overheatCooldownTicks > 0) f |= 64;
        return f;
    }

    public void fillContainerData(ContainerData target, int idx, int val) {}

    public int getTerminalData(int idx) {
        return switch (idx) {
            case 0 -> 1; // linked
            case 1 -> tier;
            case 2 -> Math.round(coreHp);
            case 3 -> Math.round(getMaxCoreHp());
            case 4 -> Math.round(shieldHp);
            case 5 -> Math.round(getMaxShieldHp());
            case 6 -> energyStored;
            case 7 -> getMaxEnergy();
            case 8 -> getShieldRadius();
            case 9 -> shieldShapeMode;
            case 10 -> packFlags();
            case 11 -> Math.round(overheatProgress);
            case 12 -> (overheatCooldownTicks + 19) / 20;
            case 13 -> (backupChargeTicks + 19) / 20;
            case 14 -> countLinkedGates();
            case 15 -> allies.size();
            case 16 -> getInstalledModulesMask();
            case 17 -> getEnabledModulesMask();
            default -> 0;
        };
    }

    private int countLinkedGates() {
        if (level == null) return 0;
        int c = 0;
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(level)) {
            if (worldPosition.equals(gate.getCorePos())) c++;
        }
        return c;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            BaseCoreRegistry.register(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            BaseCoreRegistry.unregister(level, worldPosition);
        }
        super.setRemoved();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 5, state -> {
            if (isBroken()) return state.setAndContinue(ANIM_BROKEN);
            int t = Math.max(0, Math.min(MAX_TIER, tier));
            if (hasModule(ModuleType.OVERDRIVE) && isShieldActive()) return state.setAndContinue(ANIM_OVERDRIVE_TIERS[t]);
            return state.setAndContinue(ANIM_IDLE_TIERS[t]);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public int getTier() { return tier; }
    public float getCoreHp() { return coreHp; }
    public float getShieldHp() { return shieldHp; }
    public float getMaxCoreHp() { return TIER_CORE_HP[Math.min(tier, MAX_TIER)]; }

    private static final int[] TIER_CABLE_RANGE = {24, 32, 48, 64, 80, 96};

    public int getCableRange() {
        return TIER_CABLE_RANGE[Math.min(Math.max(0, tier), MAX_TIER)];
    }

    public boolean isStealthActive() {
        return false;
    }

    public boolean isMiniDomeActive() {
        return false;
    }

    public boolean isBroken() { return coreHp <= 0.0F; }
    public boolean isShieldActive() { return shieldActive && !isBroken() && overheatCooldownTicks <= 0 && shieldHp > 0.0F; }
    public boolean isBackupChargeActive() { return !isBroken() && backupChargeTicks > 0; }
    public int getBackupChargeTicks() { return backupChargeTicks; }
    public boolean isOverloaded() { return overloaded; }
    public float getOverheatProgress() { return overheatProgress; }
    public int getOverheatCooldownTicks() { return overheatCooldownTicks; }
    public boolean isStrictWall() { return strictWall; }
    public int getShieldShapeMode() { return shieldShapeMode; }
    public SimpleContainer getModules() { return modules; }
    public boolean isUpgradingMove() { return upgradingMove; }
    public Set<UUID> getAllies() { return Collections.unmodifiableSet(allies); }
    @Nullable public UUID getOwnerUuid() { return ownerUuid; }

    public void setShieldShapeMode(int mode) {
        this.shieldShapeMode = Math.max(0, Math.min(2, mode));
        markDirtyAndSync();
    }

    public int getPaintColor() {
        if (isBroken() || overheatCooldownTicks > 0 || shieldHp < getMaxShieldHp() * 0.20F) {
            return 0xFF3344;
        }
        if (hasModule(ModuleType.OVERDRIVE) && overheatProgress >= 65.0F) {
            return 0xFF9922;
        }
        return shieldColorRgb & 0xFFFFFF;
    }

    public int getShieldRadius() {
        int base = TIER_RADII[Math.min(tier, MAX_TIER)];
        return base + countModule(ModuleType.RANGE) * 6;
    }

    public float getMaxShieldHp() {
        float base = TIER_MAX_SHIELD[Math.min(tier, MAX_TIER)];
        return base * BaseNexusConfig.SHIELD_MULT.get().floatValue();
    }

    public int getUpkeepFePerTick() {
        return TIER_FE_UPKEEP[Math.min(tier, MAX_TIER)];
    }

    public int receiveEnergy(int maxReceive) {
        return energyStorage.receiveEnergy(maxReceive, false);
    }

    public int drawEnergy(int maxExtract) {
        if (maxExtract <= 0 || isBroken()) return 0;
        int drawn = Math.min(energyStored, maxExtract);
        if (drawn > 0) {
            energyStored -= drawn;
            setChanged();
        }
        return drawn;
    }

    public int getEnergyStored() { return energyStored; }

    public int getMaxEnergy() {
        return TIER_MAX_ENERGY[Math.min(tier, MAX_TIER)];
    }

    public int countInstalledModule(ModuleType type) {
        int c = 0;
        int unlocked = TIER_SLOTS[Math.min(tier, MAX_TIER)];
        for (int i = 0; i < Math.min(unlocked, modules.getContainerSize()); i++) {
            ItemStack st = modules.getItem(i);
            if (st.getItem() instanceof BaseModuleItem bm && bm.getModuleType() == type) c++;
        }
        return c;
    }

    public boolean hasInstalledModule(ModuleType type) {
        return countInstalledModule(type) > 0;
    }

    public boolean isModuleEnabled(ModuleType type) {
        return (moduleEnabledMask & (1 << type.ordinal())) != 0;
    }

    public int getEnabledModulesMask() {
        return moduleEnabledMask;
    }

    public int getInstalledModulesMask() {
        int mask = 0;
        int unlocked = TIER_SLOTS[Math.min(tier, MAX_TIER)];
        for (int i = 0; i < Math.min(unlocked, modules.getContainerSize()); i++) {
            ItemStack st = modules.getItem(i);
            if (st.getItem() instanceof BaseModuleItem bm) {
                mask |= (1 << bm.getModuleType().ordinal());
            }
        }
        return mask;
    }

    public void toggleModule(ModuleType type, ServerPlayer player) {
        if (!hasInstalledModule(type)) {
            player.displayClientMessage(Component.literal("§eМодуль не установлен в активный слот Ядра."), true);
            return;
        }
        int bit = 1 << type.ordinal();
        moduleEnabledMask ^= bit;
        boolean nowOn = (moduleEnabledMask & bit) != 0;
        String shortName = switch (type) {
            case OVERDRIVE -> "Овердрайв";
            case CRYO -> "Крио-контур";
            case CLIMATE -> "Климат-контроль";
            case RANGE -> "Усилитель поля";
            case BACKUP_CHARGE -> "Резервный конденсатор";
            case EMERGENCY -> "Аварийный протокол";
            case AUTO_DESTRUCT -> "Авто-ликвидация";
        };
        player.displayClientMessage(Component.literal("§b[Модуль] §f" + shortName + ": " + (nowOn ? "§aВКЛ" : "§cВЫКЛ")), true);
        markDirtyAndSync();
    }

    public int countModule(ModuleType type) {
        if (!isModuleEnabled(type)) return 0;
        return countInstalledModule(type);
    }

    public boolean hasModule(ModuleType type) {
        return countModule(type) > 0;
    }

    public void setOwnerUuid(@Nullable UUID ownerUuid) {
        this.ownerUuid = ownerUuid;
        setChanged();
    }

    public boolean isOwnerOrAlly(UUID playerId) {
        if (ownerUuid == null) return true;
        if (ownerUuid.equals(playerId) || allies.contains(playerId)) return true;
        if (level instanceof ServerLevel sl) {
            return ModIntegrations.areTeammates(sl, ownerUuid, playerId);
        }
        return false;
    }

    public boolean toggleAlly(UUID target) {
        boolean added;
        if (allies.contains(target)) {
            allies.remove(target);
            added = false;
        } else {
            allies.add(target);
            added = true;
        }
        syncAlliesToTurrets();
        markDirtyAndSync();
        return added;
    }

    public boolean addAlly(UUID target) {
        if (ownerUuid != null && ownerUuid.equals(target)) return false;
        boolean added = allies.add(target);
        if (added) {
            syncAlliesToTurrets();
            markDirtyAndSync();
        }
        return added;
    }

    public boolean removeAlly(UUID target) {
        boolean removed = allies.remove(target);
        if (removed) {
            syncAlliesToTurrets();
            markDirtyAndSync();
        }
        return removed;
    }

    private void syncAlliesToTurrets() {
        if (level instanceof ServerLevel sl) {
            ModIntegrations.syncTurretWhitelist(sl, worldPosition, getShieldRadius() + 8.0D, ownerUuid, allies);
        }
    }

    public void sendTerminalSync(ServerPlayer sp) {
        if (!(level instanceof ServerLevel sl)) return;
        List<NexusPackets.AllyEntry> allyEntries = new ArrayList<>();
        for (UUID uid : allies) {
            String name = sl.getServer().getProfileCache() != null
                    ? sl.getServer().getProfileCache().get(uid).map(gp -> gp.getName()).orElse(uid.toString().substring(0, 8))
                    : uid.toString().substring(0, 8);
            allyEntries.add(new NexusPackets.AllyEntry(uid, name));
        }
        List<NexusPackets.AllyEntry> onlineCandidates = new ArrayList<>();
        for (ServerPlayer other : sl.getServer().getPlayerList().getPlayers()) {
            UUID oid = other.getUUID();
            if (!oid.equals(ownerUuid) && !allies.contains(oid)) {
                onlineCandidates.add(new NexusPackets.AllyEntry(oid, other.getGameProfile().getName()));
            }
        }
        List<NexusPackets.RadarBlip> blips = new ArrayList<>();
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
            if (worldPosition.equals(gate.getCorePos())) {
                blips.add(new NexusPackets.RadarBlip(
                        gate.getBlockPos().getX() - worldPosition.getX(),
                        gate.getBlockPos().getZ() - worldPosition.getZ(),
                        gate.isOpen() ? 0 : 1
                ));
            }
        }
        double scanR = getShieldRadius() + 20.0D;
        AABB scanBox = new AABB(worldPosition).inflate(scanR);
        for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, scanBox)) {
            if (blips.size() >= 64) break;
            if (le instanceof Player p) {
                if (isOwnerOrAlly(p.getUUID())) {
                    blips.add(new NexusPackets.RadarBlip(
                            (int) Math.round(p.getX() - worldPosition.getX()),
                            (int) Math.round(p.getZ() - worldPosition.getZ()),
                            4
                    ));
                }
            } else if (ModIntegrations.isSporeEntity(le) || ModIntegrations.isHordeEntity(le)) {
                blips.add(new NexusPackets.RadarBlip(
                        (int) Math.round(le.getX() - worldPosition.getX()),
                        (int) Math.round(le.getZ() - worldPosition.getZ()),
                        3
                ));
            } else if (le instanceof Enemy) {
                blips.add(new NexusPackets.RadarBlip(
                        (int) Math.round(le.getX() - worldPosition.getX()),
                        (int) Math.round(le.getZ() - worldPosition.getZ()),
                        2
                ));
            }
        }
        PacketDistributor.sendToPlayer(sp, new NexusPackets.TerminalSyncPayload(worldPosition, allyEntries, onlineCandidates, blips));
    }

    public boolean repairByPlayer(Player player) {
        if (!(level instanceof ServerLevel sl)) return false;
        boolean needRepair = coreHp < getMaxCoreHp() || shieldHp < getMaxShieldHp() || overloaded;
        if (!needRepair) {
            player.displayClientMessage(Component.literal("§aЯдро и щит полностью исправны."), true);
            return false;
        }
        long now = sl.getGameTime();
        boolean coop = lastRepairer != null && !lastRepairer.equals(player.getUUID()) && (now - lastRepairTick) <= 40L;
        lastRepairer = player.getUUID();
        lastRepairTick = now;

        boolean wasBroken = isBroken();
        overloaded = false;
        float mult = coop ? 2.0F : 1.0F;
        if (coreHp < getMaxCoreHp()) {
            coreHp = Math.min(getMaxCoreHp(), coreHp + 60F * mult);
        } else {
            shieldHp = Math.min(getMaxShieldHp(), shieldHp + 150F * mult);
        }
        sl.sendParticles(coop ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.ELECTRIC_SPARK,
                worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5,
                coop ? 16 : 8, 0.7, 0.7, 0.7, 0.05);
        player.displayClientMessage(Component.literal(coop
                ? "§b[Кооп-ремонт x2!] §aHP Ядра: §f" + Math.round(coreHp) + "/" + Math.round(getMaxCoreHp())
                : "§a[Ремонт] §fHP Ядра: " + Math.round(coreHp) + "/" + Math.round(getMaxCoreHp())), true);
        if (wasBroken && !isBroken()) {
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.2F);
        }
        markDirtyAndSync();
        return true;
    }

    public boolean tryUpgradeTo(int targetTier, Player player) {
        if (!(level instanceof ServerLevel sl)) return false;
        if (!isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет прав доступа к Ядру!"), true);
            return false;
        }
        if (isBroken()) {
            player.displayClientMessage(Component.literal("§cСначала отремонтируйте Ядро!"), true);
            return false;
        }
        if (targetTier != this.tier + 1 || targetTier > MAX_TIER) {
            player.displayClientMessage(Component.literal("§eНужен улучшитель Tier " + (this.tier + 1) + " (сейчас Tier " + this.tier + ")."), true);
            return false;
        }

        // T0 -> T1 auto-lift: move master block up 1 block and clear soft blocks in 3x2x3
        if (this.tier == 0 && targetTier == 1) {
            BlockPos newMasterPos = worldPosition.above();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos check = worldPosition.offset(dx, dy, dz);
                        if (check.equals(worldPosition)) continue;
                        BlockState bs = sl.getBlockState(check);
                        if (!bs.isAir() && !bs.canBeReplaced()) {
                            player.displayClientMessage(Component.literal("§cМесто заблокировано твёрдым блоком на " + check.toShortString()), true);
                            return false;
                        }
                    }
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos check = worldPosition.offset(dx, dy, dz);
                        if (!check.equals(worldPosition)) {
                            sl.destroyBlock(check, true);
                        }
                    }
                }
            }
            CompoundTag snapshot = this.saveWithoutMetadata(sl.registryAccess());
            this.upgradingMove = true;
            BlockPos oldPos = this.worldPosition;
            sl.removeBlock(oldPos, false);
            sl.setBlock(newMasterPos, BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(newMasterPos) instanceof BaseCoreBlockEntity newCore) {
                newCore.loadWithComponents(snapshot, sl.registryAccess());
                newCore.tier = 1;
                newCore.coreHp = newCore.getMaxCoreHp();
                newCore.shieldHp = newCore.getMaxShieldHp();
                newCore.assembleMultiblock();
                BaseCoreRegistry.register(sl, newMasterPos);
                newCore.markDirtyAndSync();
            }
            player.displayClientMessage(Component.literal("§b[Base Nexus] §aЯдро поднялось и улучшено до Tier 1 (3x2x3)!"), true);
            return true;
        }

        this.tier = targetTier;
        this.coreHp = getMaxCoreHp();
        this.shieldHp = getMaxShieldHp();
        assembleMultiblock();
        markDirtyAndSync();
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5, 30, 1.0, 1.0, 1.0, 0.1);
        player.displayClientMessage(Component.literal("§b[Base Nexus] §aЯдро улучшено до Tier " + targetTier + "!"), true);
        return true;
    }

    private void placeDummyAt(ServerLevel sl, BlockPos dp) {
        BlockState bs = sl.getBlockState(dp);
        if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
            sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                dummy.setMasterPos(worldPosition);
            }
            dummyPositions.add(dp.immutable());
        }
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        disassembleMultiblock();
        if (tier == 0) return;

        // 3x3 base (T1-T3)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                placeDummyAt(sl, worldPosition.offset(dx, -1, dz));
                if (dx != 0 || dz != 0) {
                    placeDummyAt(sl, worldPosition.offset(dx, 0, dz));
                }
            }
        }
        // Central crystal column
        for (int dy = 1; dy <= 2; dy++) {
            placeDummyAt(sl, worldPosition.offset(0, dy, 0));
        }
        // Corner pillars
        for (int dy = 1; dy <= 2; dy++) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    placeDummyAt(sl, worldPosition.offset(sx, dy, sz));
                }
            }
        }
        // Auto-level foundation
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -2; dy >= -16; dy--) {
                    BlockPos fp = worldPosition.offset(dx, dy, dz);
                    BlockState fbs = sl.getBlockState(fp);
                    if (fbs.isAir() || fbs.canBeReplaced()) {
                        sl.setBlock(fp, Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Block.UPDATE_ALL);
                    } else {
                        break;
                    }
                }
            }
        }
        setChanged();
    }

    public void disassembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembling = true;
        try {
            for (BlockPos dp : dummyPositions) {
                if (sl.getBlockState(dp).getBlock() instanceof NexusDummyBlock) {
                    sl.removeBlock(dp, false);
                }
            }
            dummyPositions.clear();
        } finally {
            disassembling = false;
        }
    }

    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || upgradingMove || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    private static final VoxelShape T1_RIM_SHAPE = Block.box(0, 0, 0, 16, 6, 16);
    private static final VoxelShape CRYSTAL_COL_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape PILLAR_COL_SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    public VoxelShape getDummyShape(BlockPos dummyPos) {
        int dx = Math.abs(dummyPos.getX() - worldPosition.getX());
        int dy = dummyPos.getY() - worldPosition.getY();
        int dz = Math.abs(dummyPos.getZ() - worldPosition.getZ());
        if (dy == -1) return Shapes.block();
        if (dy == 0) {
            if (dx == 1 && dz == 1) return Shapes.block();
            return T1_RIM_SHAPE;
        }
        if (dy >= 1) {
            if (dx == 0 && dz == 0) return CRYSTAL_COL_SHAPE;
            return PILLAR_COL_SHAPE;
        }
        return Shapes.block();
    }

    public void handleAction(ServerPlayer player, int actionId) {
        if (!isOwnerOrAlly(player.getUUID()) && !player.isCreative()) return;
        switch (actionId) {
            case 0 -> { // Toggle shield
                if (isBroken()) {
                    player.displayClientMessage(Component.literal("§cЯдро сломано! Требуется ремонт."), true);
                } else if (overheatCooldownTicks > 0) {
                    player.displayClientMessage(Component.literal("§cЩит охлаждается: " + ((overheatCooldownTicks + 19) / 20) + "с"), true);
                } else if (toggleCooldownTicks > 0) {
                    player.displayClientMessage(Component.literal("§eПодождите " + ((toggleCooldownTicks + 19) / 20) + "с перед переключением."), true);
                } else if (!shieldActive) {
                    manualDisabled = false;
                    shieldActive = true;
                    toggleCooldownTicks = MANUAL_TOGGLE_COOLDOWN_TICKS;
                    if (shieldHp <= 0) shieldHp = getMaxShieldHp() * 0.10F;
                    float hv = BaseNexusConfig.SHIELD_HUM_VOLUME.get().floatValue();
                    if (hv > 0.01F && level != null) {
                        level.playSound(null, worldPosition, BaseNexusMod.SHIELD_HUM_SOUND.get(), SoundSource.BLOCKS, 0.65F * hv, 1.0F);
                    }
                    if (level instanceof ServerLevel sl) expelNonAllies(sl);
                } else {
                    manualDisabled = true;
                    shieldActive = false;
                    toggleCooldownTicks = MANUAL_TOGGLE_COOLDOWN_TICKS;
                }
            }
            case 1 -> setShieldShapeMode(0);
            case 2 -> setShieldShapeMode(1);
            case 3 -> setShieldShapeMode(2);
            case 6 -> {
                strictWall = !strictWall;
                player.displayClientMessage(Component.literal(strictWall
                        ? "§b[Стена щита] §eСтрогий режим: вход только через Ворота щита!"
                        : "§b[Стена щита] §aОбычный режим: союзники проходят свободно."), true);
            }
        }
        markDirtyAndSync();
    }

    public void damageCoreOrShield(float amount, @Nullable Entity attacker, boolean isExplosion) {
        if (isBroken() || amount <= 0 || !(level instanceof ServerLevel sl)) return;

        if (isShieldActive() && shieldHp > 0) {
            shieldHp -= amount;
            if (shieldHp <= 0) {
                shieldHp = 0;
                shieldActive = false;
                if (hasModule(ModuleType.BACKUP_CHARGE)) {
                    backupChargeTicks = BACKUP_CHARGE_DURATION;
                    notifyAllies(sl, Component.literal("§e[Резервный конденсатор] §fЩит пробит! Питание Ворот и турелей продлено на 30с."));
                }
                sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.3F, 1.0F);
            }
        } else {
            if (invulnerableTicks > 0) return;
            coreHp -= amount;

            // Emergency Protocol module trigger (< 15% Core HP)
            if (coreHp > 0 && coreHp < getMaxCoreHp() * 0.15F && hasModule(ModuleType.EMERGENCY)) {
                triggerEmergencyProtocol(sl);
            }

            // Auto-Destruct module trigger (shield down & HP < 1%)
            if (coreHp < getMaxCoreHp() * 0.01F && hasModule(ModuleType.AUTO_DESTRUCT) && !selfDestruct.isActive()) {
                selfDestruct.triggerAutoDestruct(sl, worldPosition);
            }

            if (coreHp <= 0) {
                coreHp = 0;
                shieldActive = false;
                sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.8F, 0.7F);
                notifyAllies(sl, Component.literal("§c[КРИТИЧНО] Ядро Базы разрушено (BROKEN)! Требуется ремкомплект."));
            }
        }
        markDirtyAndSync();
    }

    private void triggerEmergencyProtocol(ServerLevel sl) {
        // Consume 1 EMERGENCY module
        int unlocked = TIER_SLOTS[Math.min(tier, MAX_TIER)];
        for (int i = 0; i < Math.min(unlocked, modules.getContainerSize()); i++) {
            ItemStack st = modules.getItem(i);
            if (st.getItem() instanceof BaseModuleItem bm && bm.getModuleType() == ModuleType.EMERGENCY) {
                modules.setItem(i, ItemStack.EMPTY);
                break;
            }
        }

        invulnerableTicks = EMERGENCY_INVULN_TICKS; // 5 seconds
        overloaded = true; // Halves regen until repaired

        double waveRadius = Math.max(16.0D, getShieldRadius());
        Vec3 center = Vec3.atCenterOf(worldPosition);
        AABB box = new AABB(worldPosition).inflate(waveRadius);
        for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, box)) {
            if (le instanceof Player p && isOwnerOrAlly(p.getUUID())) continue;
            if (le instanceof Enemy || ModIntegrations.isSporeEntity(le) || ModIntegrations.isHordeEntity(le)) {
                Vec3 push = le.position().subtract(center);
                double d = push.length();
                Vec3 dir = d > 1e-4 ? push.scale(1.0D / d) : new Vec3(1, 0, 0);
                le.setDeltaMovement(dir.x * 2.2D, 0.65D, dir.z * 2.2D);
                le.hurtMarked = true;
                le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 140, 3));
                le.setTicksFrozen(200);
                le.hurt(sl.damageSources().freeze(), 12.0F);
            }
        }
        sl.sendParticles(ParticleTypes.SNOWFLAKE, center.x, center.y + 1.0D, center.z, 80, 4.0, 2.0, 4.0, 0.15);
        sl.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.8F, 0.65F);
        notifyAllies(sl, Component.literal("§b[АВАРИЙНЫЙ ПРОТОКОЛ] §eКрио-волна выпущена! Ядро неуязвимо 5с (Перегрузка: реген -50% до ремонта)."));
    }

    private void notifyAllies(ServerLevel sl, Component msg) {
        for (ServerPlayer sp : sl.players()) {
            if (isOwnerOrAlly(sp.getUUID()) && sp.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 4096.0D) {
                sp.displayClientMessage(msg, false);
            }
        }
    }

    public int expelNonAllies(ServerLevel sl) {
        int count = 0;
        double r = getShieldRadius();
        Vec3 center = Vec3.atCenterOf(worldPosition);
        float maxHp = TIER_EXPEL_MAX_HP[Math.min(tier, MAX_TIER)];
        AABB area = new AABB(worldPosition).inflate(r);
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, area)) {
            if ((mob instanceof Enemy || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob)) && mob.getMaxHealth() <= maxHp) {
                Vec3 delta = mob.position().subtract(center);
                double dist = delta.length();
                if (dist < r - 0.5D) {
                    Vec3 dir = dist > 1e-4 ? delta.scale(1.0D / dist) : new Vec3(1, 0, 0);
                    Vec3 eject = center.add(dir.scale(r + 1.4D));
                    sl.sendParticles(ParticleTypes.PORTAL, mob.getX(), mob.getY() + 0.5D, mob.getZ(), 10, 0.3, 0.5, 0.3, 0.05);
                    mob.teleportTo(eject.x, eject.y, eject.z);
                    count++;
                }
            }
        }
        return count;
    }

    public boolean isEntityAlly(Entity e) {
        if (e instanceof Player p) return isOwnerOrAlly(p.getUUID());
        return ModIntegrations.isFriendlyTurret(e, this);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, BaseCoreBlockEntity core) {
        if (!(level instanceof ServerLevel sl) || core.isBroken()) return;
        core.selfDestruct.tick(sl, pos, core);
        core.droneBuildQueue.tick(sl, pos);

        boolean syncNeeded = false;
        if (core.toggleCooldownTicks > 0) {
            core.toggleCooldownTicks--;
            if (core.toggleCooldownTicks % 20 == 0) syncNeeded = true;
        }
        if (core.invulnerableTicks > 0) {
            core.invulnerableTicks--;
        }
        if (core.backupChargeTicks > 0) {
            core.backupChargeTicks--;
            if (core.backupChargeTicks % 20 == 0) {
                core.powerNearbyTurrets(sl);
                syncNeeded = true;
            }
        }

        // Overheat cooldown timer (15s = 300 ticks)
        if (core.overheatCooldownTicks > 0) {
            core.overheatCooldownTicks--;
            core.overheatProgress = (core.overheatCooldownTicks / (float) OVERHEAT_COOLDOWN_TICKS) * 100.0F;
            if (core.overheatCooldownTicks == 0) {
                core.overheatProgress = 0.0F;
                if (!core.manualDisabled && core.shieldHp > 0.0F) {
                    core.shieldActive = true;
                }
            }
            if (core.overheatCooldownTicks % 20 == 0) syncNeeded = true;
        }

        int upkeep = core.getUpkeepFePerTick();

        // Autonomous activation when energy is available (especially important on blind T0)
        if (!core.manualDisabled && core.overheatCooldownTicks <= 0 && !core.shieldActive && core.energyStored >= upkeep * 20) {
            if (core.shieldHp <= 0.0F) {
                core.shieldHp = core.getMaxShieldHp() * 0.15F;
            }
            core.shieldActive = true;
            syncNeeded = true;
        }

        // Active shield upkeep, regen, overdrive & energy deficit discharge
        if (core.isShieldActive()) {
            if (core.energyStored >= upkeep) {
                core.energyStored -= upkeep;
                boolean hasOverdrive = core.hasModule(ModuleType.OVERDRIVE);
                boolean hasCryo = core.hasModule(ModuleType.CRYO);

                if (core.shieldHp < core.getMaxShieldHp()) {
                    float regenPerSec = TIER_REGEN_PER_SEC[Math.min(core.tier, MAX_TIER)];
                    if (hasOverdrive) regenPerSec *= 1.70F;
                    if (core.overloaded) regenPerSec *= 0.50F;
                    core.shieldHp = Math.min(core.getMaxShieldHp(), core.shieldHp + regenPerSec / 20.0F);
                }

                // Overdrive heat accumulation
                if (hasOverdrive) {
                    float heatPerTick = hasCryo ? 0.075F : 0.15F; // Cryo halves heat buildup
                    core.overheatProgress = Math.min(100.0F, core.overheatProgress + heatPerTick);
                    if (sl.getGameTime() % 20L == 0L) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 1.6, pos.getZ() + 0.5, 4, 0.4, 0.4, 0.4, 0.03);
                    }
                    if (core.overheatProgress >= 100.0F) {
                        core.overheatCooldownTicks = OVERHEAT_COOLDOWN_TICKS;
                        core.shieldActive = false;
                        sl.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 24, 0.8, 0.8, 0.8, 0.04);
                        float sv = BaseNexusConfig.SHIELD_HUM_VOLUME.get().floatValue();
                        if (sv > 0.01F) sl.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.BLOCKS, 0.85F * sv, 1.0F);
                        core.notifyAllies(sl, Component.literal("§c[Овердрайв] Перегрев 100%! Щит отключён на 15с для охлаждения."));
                        syncNeeded = true;
                    }
                } else if (core.overheatProgress > 0.0F) {
                    core.overheatProgress = Math.max(0.0F, core.overheatProgress - 0.15F);
                }
            } else {
                // Energy deficit: stop regen & slowly discharge shield
                float drain = Math.max(0.1F, core.getMaxShieldHp() * 0.00025F);
                core.shieldHp = Math.max(0.0F, core.shieldHp - drain);
                if (core.shieldHp <= 0.0F) {
                    core.shieldActive = false;
                    syncNeeded = true;
                }
            }
        } else if (core.overheatCooldownTicks <= 0 && core.overheatProgress > 0.0F) {
            core.overheatProgress = Math.max(0.0F, core.overheatProgress - 0.15F);
        }

        // Periodic module effects every 20 ticks (1 sec)
        if (sl.getGameTime() % 20L == 0L) {
            double r = core.getShieldRadius();
            AABB area = new AABB(pos).inflate(r);

            // Cryo module: Frostbite on Spore parasites near boundary + Madness protection inside dome
            if (core.hasModule(ModuleType.CRYO) && core.isShieldActive()) {
                Vec3 center = Vec3.atCenterOf(pos);
                AABB boundaryScan = new AABB(pos).inflate(r + 4.0D);
                for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, boundaryScan)) {
                    if (le instanceof Player p && core.isOwnerOrAlly(p.getUUID())) {
                        if (p.position().distanceTo(center) <= r) {
                            removeMadnessEffects(p);
                        }
                    } else if (ModIntegrations.isSporeEntity(le)) {
                        double d = le.position().distanceTo(center);
                        if (d <= r + 4.5D) {
                            le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 2));
                            le.setTicksFrozen(Math.min(200, le.getTicksFrozen() + 40));
                            le.hurt(sl.damageSources().freeze(), 1.5F);
                        }
                    }
                }
                // Suppress mycelium & Spore biomass inside radius
                if (sl.getGameTime() % 100L == 0L) {
                    int ir = Math.min(16, (int) Math.round(r));
                    BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
                    for (int sample = 0; sample < 16; sample++) {
                        int dx = sl.random.nextInt(ir * 2 + 1) - ir;
                        int dy = sl.random.nextInt(9) - 4;
                        int dz = sl.random.nextInt(ir * 2 + 1) - ir;
                        if (dx * dx + dz * dz > r * r) continue;
                        mp.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                        if (!sl.isLoaded(mp)) continue;
                        BlockState bs = sl.getBlockState(mp);
                        if (bs.is(Blocks.MYCELIUM)) {
                            sl.setBlock(mp, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                        } else {
                            String bid = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(bs.getBlock()).getNamespace();
                            if ("spore".equals(bid) || "sporewithin".equals(bid)) {
                                sl.removeBlock(mp, false);
                            }
                        }
                    }
                }
            }

            // Tier-scaled mob aggro: T0-T1 rare close-range hits with alert; T2-T5 active shield assault
            if (!core.isBroken()) {
                Vec3 center = Vec3.atCenterOf(pos);
                double aggroRange = core.tier <= 1 ? r + 5.0D : r + 18.0D;
                AABB aggroBox = new AABB(pos).inflate(aggroRange);
                int alerted = 0;
                for (Mob mob : sl.getEntitiesOfClass(Mob.class, aggroBox)) {
                    if (!(mob instanceof Enemy || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob))) continue;
                    double dist = mob.position().distanceTo(center);
                    if (core.tier <= 1) {
                        if (dist <= r + 5.0D && sl.random.nextFloat() < 0.15F) {
                            mob.getNavigation().moveTo(center.x, center.y, center.z, 1.0D);
                            if (dist <= Math.max(2.5D, r + 1.2D)) {
                                core.damageCoreOrShield(1.5F, mob, false);
                                if (alerted == 0 && sl.getGameTime() % 100L == 0L) {
                                    core.notifyAllies(sl, Component.literal("§e[ТРЕВОГА] §fМоб приближается и атакует слабое Ядро T" + core.tier + "!"));
                                    alerted++;
                                }
                            }
                        }
                    } else {
                        mob.getNavigation().moveTo(center.x, center.y, center.z, 1.15D);
                        if (dist <= r + 2.5D && sl.random.nextFloat() < 0.45F) {
                            float siegeDmg = 2.0F + core.tier * 1.2F;
                            core.damageCoreOrShield(siegeDmg, mob, false);
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.getX(), mob.getY() + 0.8D, mob.getZ(), 4, 0.2, 0.2, 0.2, 0.04);
                        }
                    }
                }
            }

            // Climate module: Cold Sweat temperature stabilization for FE cost
            if (core.hasModule(ModuleType.CLIMATE) && core.isShieldActive()) {
                for (Player p : sl.getEntitiesOfClass(Player.class, area)) {
                    if (core.isOwnerOrAlly(p.getUUID()) && core.energyStored >= 300) {
                        core.energyStored -= 300;
                        stabilizeColdSweat(p);
                    }
                }
            }

            syncNeeded = true;
        }

        if (syncNeeded) core.markDirtyAndSync();
    }

    private void powerNearbyTurrets(ServerLevel sl) {
        double r = getShieldRadius() + 4.0D;
        int ir = (int) Math.min(36, Math.ceil(r));
        BlockPos min = worldPosition.offset(-ir, -6, -ir);
        BlockPos max = worldPosition.offset(ir, 8, ir);
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (!sl.isLoaded(bp) || bp.equals(worldPosition)) continue;
            BlockEntity be = sl.getBlockEntity(bp);
            if (be == null) continue;
            String cls = be.getClass().getName().toLowerCase();
            if (!cls.contains("turret")) continue;
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, bp, null);
            if (es != null && es.canReceive()) {
                es.receiveEnergy(1000, false);
            }
        }
    }

    private static void removeMadnessEffects(Player player) {
        List<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>> toRemove = new ArrayList<>();
        for (MobEffectInstance eff : player.getActiveEffects()) {
            if (ModIntegrations.isMadnessEffect(eff.getEffect().value())) {
                toRemove.add(eff.getEffect());
            }
        }
        for (var h : toRemove) {
            player.removeEffect(h);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static int getRequiredSuForTier(int tier) {
        return switch (tier) {
            case 0 -> 256;    // 1x Small Water Wheel
            case 1 -> 1024;   // 2x Large Water Wheel
            case 2 -> 4096;   // 8x Large Water Wheel / Windmill
            case 3 -> 16384;  // 1x Steam Engine lvl 1
            case 4 -> 32768;  // 2x Steam Engine lvl 2
            default -> 65536; // 4x Steam Engine lvl 4
        };
    }

    public static boolean areModulesIncompatible(ModuleType a, ModuleType b) {
        return (a == ModuleType.CLIMATE && b == ModuleType.CRYO)
                || (a == ModuleType.CRYO && b == ModuleType.CLIMATE);
    }

    private final java.util.Map<UUID, Long> deathGraceUntil = new java.util.HashMap<>();

    public void grantDeathGrace(UUID playerId) {
        if (level != null) {
            deathGraceUntil.put(playerId, level.getGameTime() + 18000L);
        }
    }

    public boolean hasDeathGrace(UUID playerId) {
        if (level == null) return false;
        Long until = deathGraceUntil.get(playerId);
        if (until == null) return false;
        if (level.getGameTime() > until) {
            deathGraceUntil.remove(playerId);
            return false;
        }
        return true;
    }

    private static void stabilizeColdSweat(Player player) {
        com.basenexus.compat.ColdSweatCompat.stabilizePlayer(player);
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public CompoundTag saveRelocationData(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveCoreFields(tag, registries);
        return tag;
    }

    public void loadRelocationData(CompoundTag tag, HolderLookup.Provider registries) {
        loadCoreFields(tag, registries);
        dummyPositions.clear();
    }

    private void saveCoreFields(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Tier", tier);
        tag.putFloat("CoreHp", coreHp);
        tag.putFloat("ShieldHp", shieldHp);
        tag.putInt("Energy", energyStored);
        tag.putBoolean("ShieldActive", shieldActive);
        tag.putBoolean("ManualDisabled", manualDisabled);
        tag.putInt("ToggleCD", toggleCooldownTicks);
        tag.putFloat("OverheatProg", overheatProgress);
        tag.putInt("OverheatCD", overheatCooldownTicks);
        tag.putInt("BackupTicks", backupChargeTicks);
        tag.putInt("InvulnTicks", invulnerableTicks);
        tag.putBoolean("Overloaded", overloaded);
        tag.putBoolean("StrictWall", strictWall);
        tag.putInt("ModuleMask", moduleEnabledMask);
        tag.putInt("ShieldColor", shieldColorRgb);
        tag.putInt("ShieldShape", shieldShapeMode);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);

        ListTag allyList = new ListTag();
        for (UUID u : allies) allyList.add(StringTag.valueOf(u.toString()));
        tag.put("Allies", allyList);

        ContainerHelper.saveAllItems(tag, modules.getItems(), registries);
    }

    private void loadCoreFields(CompoundTag tag, HolderLookup.Provider registries) {
        tier = Math.max(0, Math.min(MAX_TIER, tag.getInt("Tier")));
        coreHp = tag.contains("CoreHp") ? tag.getFloat("CoreHp") : getMaxCoreHp();
        shieldHp = tag.contains("ShieldHp") ? tag.getFloat("ShieldHp") : getMaxShieldHp();
        energyStored = tag.getInt("Energy");
        shieldActive = tag.getBoolean("ShieldActive");
        manualDisabled = tag.getBoolean("ManualDisabled");
        toggleCooldownTicks = tag.getInt("ToggleCD");
        overheatProgress = tag.getFloat("OverheatProg");
        overheatCooldownTicks = tag.getInt("OverheatCD");
        backupChargeTicks = tag.getInt("BackupTicks");
        invulnerableTicks = tag.getInt("InvulnTicks");
        overloaded = tag.getBoolean("Overloaded");
        strictWall = !tag.contains("StrictWall") || tag.getBoolean("StrictWall");
        moduleEnabledMask = tag.contains("ModuleMask") ? tag.getInt("ModuleMask") : 0b111111;
        shieldColorRgb = tag.contains("ShieldColor") ? tag.getInt("ShieldColor") : 0x00E5FF;
        shieldShapeMode = tag.getInt("ShieldShape");
        if (tag.hasUUID("Owner")) ownerUuid = tag.getUUID("Owner");

        allies.clear();
        ListTag allyList = tag.getList("Allies", Tag.TAG_STRING);
        for (int i = 0; i < allyList.size(); i++) {
            try { allies.add(UUID.fromString(allyList.getString(i))); } catch (Exception ignored) {}
        }
        ContainerHelper.loadAllItems(tag, modules.getItems(), registries);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        selfDestruct.save(tag);
        saveCoreFields(tag, registries);
        ListTag dummies = new ListTag();
        for (BlockPos p : dummyPositions) {
            CompoundTag dt = new CompoundTag();
            dt.putInt("X", p.getX());
            dt.putInt("Y", p.getY());
            dt.putInt("Z", p.getZ());
            dummies.add(dt);
        }
        tag.put("Dummies", dummies);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        selfDestruct.load(tag);
        loadCoreFields(tag, registries);
        dummyPositions.clear();
        ListTag dummies = tag.getList("Dummies", Tag.TAG_COMPOUND);
        for (int i = 0; i < dummies.size(); i++) {
            CompoundTag dt = dummies.getCompound(i);
            dummyPositions.add(new BlockPos(dt.getInt("X"), dt.getInt("Y"), dt.getInt("Z")));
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

    public SelfDestructSequence getSelfDestruct() {
        return selfDestruct;
    }

    public DroneBuildQueue getDroneBuildQueue() {
        return droneBuildQueue;
    }

    public void triggerSelfDestruct(net.minecraft.server.level.ServerPlayer sp) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            selfDestruct.armOrConfirm(sp, sl, worldPosition);
            setChanged();
        }
    }

    public void abortSelfDestruct(net.minecraft.server.level.ServerPlayer sp) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            selfDestruct.abort(sp, sl, worldPosition);
            setChanged();
        }
    }


    public void setShieldFlicker(boolean on) {
        this.shieldActive = on;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public void forceDetonationBroken(net.minecraft.server.level.ServerLevel sl, BlockPos pos) {
        this.coreHp = 0.0F;
        this.shieldHp = 0.0F;
        this.shieldActive = false;
        this.energyStored = 0;
        this.overloaded = true;
        this.overheatCooldownTicks = 600;
        // Lock & drop all linked shield gates
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
            if (pos.equals(gate.getCorePos())) {
                gate.setAutoModeRemote(false);
                gate.setOpenRemote(false);
            }
        }
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

}
