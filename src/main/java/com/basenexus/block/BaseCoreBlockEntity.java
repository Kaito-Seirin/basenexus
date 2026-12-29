package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.item.BaseModuleItem;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.menu.ControlTerminalMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.tags.FluidTags;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.*;

public class BaseCoreBlockEntity extends BlockEntity implements GeoBlockEntity {
    public enum CoreState {
        OPERATIONAL,
        BROKEN,
        DESTROYED
    }

    public static final int MAX_TIER = 5;
    public static final int[] TIER_RADII = {8, 14, 22, 32, 44, 58};
    public static final float[] TIER_MAX_SHIELD = {450F, 1200F, 3200F, 7500F, 15000F, 30000F};
    public static final float[] TIER_REGEN_PER_SEC = {2.0F, 6.0F, 14.0F, 30.0F, 55.0F, 95.0F};
    public static final int[] TIER_FE_UPKEEP = {20, 80, 320, 1200, 3500, 8000};
    public static final float[] TIER_CORE_HP = {500F, 1200F, 2500F, 5000F, 9000F, 16000F};
    public static final int[] TIER_SLOTS = {1, 2, 4, 6, 8, 9};
    public static final int[] TIER_MAX_ENERGY = {50_000, 200_000, 800_000, 3_000_000, 10_000_000, 25_000_000};
    public static final float[] TIER_EXPEL_MAX_HP = {25F, 40F, 65F, 100F, 160F, 250F};
    public static final int OVERHEAT_COOLDOWN_TICKS = 300; // 15 seconds
    public static final int BACKUP_CHARGE_DURATION = 600; // 30 seconds
    public static final int EMERGENCY_INVULN_TICKS = 100; // 5 seconds
    public static final int MANUAL_TOGGLE_COOLDOWN_TICKS = 100; // 5 seconds
    public static final int EMERGENCY_REPAIR_DURATION = 200; // 10 seconds
    public static final int EMERGENCY_REPAIR_FE_PER_TICK = 150;
    public static final float EMERGENCY_REPAIR_HP_PER_TICK = 3.5F;

    private static final RawAnimation[] ANIM_IDLE_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t4.idle"),
            RawAnimation.begin().thenLoop("animation.base_core_t5.idle")
    };
    private static final RawAnimation[] ANIM_OVERDRIVE_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t4.overdrive"),
            RawAnimation.begin().thenLoop("animation.base_core_t5.overdrive")
    };
    private static final RawAnimation[] ANIM_SD_ARM_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.sd_arm"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.sd_arm"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.sd_arm"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.sd_arm"),
            RawAnimation.begin().thenLoop("animation.base_core_t4.sd_arm"),
            RawAnimation.begin().thenLoop("animation.base_core_t5.sd_arm")
    };
    private static final RawAnimation[] ANIM_SD_SPINUP_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.sd_spinup"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.sd_spinup"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.sd_spinup"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.sd_spinup"),
            RawAnimation.begin().thenLoop("animation.base_core_t4.sd_spinup"),
            RawAnimation.begin().thenLoop("animation.base_core_t5.sd_spinup")
    };
    private static final RawAnimation[] ANIM_SD_CRITICAL_TIERS = {
            RawAnimation.begin().thenLoop("animation.base_core_t0.sd_critical"),
            RawAnimation.begin().thenLoop("animation.base_core_t1.sd_critical"),
            RawAnimation.begin().thenLoop("animation.base_core_t2.sd_critical"),
            RawAnimation.begin().thenLoop("animation.base_core_t3.sd_critical"),
            RawAnimation.begin().thenLoop("animation.base_core_t4.sd_critical"),
            RawAnimation.begin().thenLoop("animation.base_core_t5.sd_critical")
    };
    private static final RawAnimation[] ANIM_SD_DETONATE_TIERS = {
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t0.sd_detonate"),
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t1.sd_detonate"),
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t2.sd_detonate"),
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t3.sd_detonate"),
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t4.sd_detonate"),
            RawAnimation.begin().thenPlayAndHold("animation.base_core_t5.sd_detonate")
    };
    private static final RawAnimation ANIM_BROKEN = RawAnimation.begin().thenLoop("animation.base_core_broken.broken");
    private static final RawAnimation ANIM_DESTROYED = RawAnimation.begin().thenLoop("animation.base_core_destroyed.destroyed");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final SelfDestructSequence selfDestruct = new SelfDestructSequence();
    private final DroneBuildQueue droneBuildQueue = new DroneBuildQueue();

    private CoreState coreState = CoreState.OPERATIONAL;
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
    private int emergencyRepairTicks = 0;  // 10s (200 ticks) Emergency / Nano-Repair
    private boolean overloaded = false;    // Halves regen until repaired with core_repair_kit
    private int postAbortCooldownTicks = 0; // 2-10 min shield lock + 2.5x incoming damage after self-destruct abort
    private float stabilizerDamage = 0.0F;   // 0..1 stabilizer/hull damage from abort; reduces max shield until repaired
    private int postAbortReportDelayTicks = 0;

    private boolean strictWall = true;
    private boolean stealthActive = false;
    private boolean silentRunningActive = false;
    private boolean sarcophagusActive = false;
    private long lastActiveCoolingTick = -100L;
    private boolean miniDomeActive = false;
    private boolean siegeMode = false;
    private int upgradingToTier = 0; // 0 = idle, 1..5 = target tier
    private int upgradeTicksRemaining = 0;
    private int upgradeTotalTicks = 0;
    private boolean upgradeCreativePreview = false;
    private int bioPurgeCooldownTicks = 0;
    private UUID coreId = UUID.randomUUID();
    private int microBreachTicks = 0;
    private int moduleEnabledMask = ~0;
    private int shieldColorRgb = 0x00E5FF;
    private int shieldShapeMode = 0; // 0=Sphere, 1=Cube, 2=Contour
    private transient long lastDiagShieldLowTick = -2400L;
    private transient long lastDiagCrystalCritTick = -2400L;
    private transient long lastDiagTurretsOfflineTick = -2400L;

    private int circuitEnabledMask = 0b1111; // SHIELD, DEFENSE, CLIMATE, INDUSTRY
    private boolean blackoutActive = false;
    private boolean orpheusDropped = false;
    private boolean hadPowerOnce = false;
    private boolean facilityLocked = false;
    private boolean breachedRuin = false;
    private boolean breaker1Flipped = false;
    private boolean breaker2Flipped = false;
    private int breakerWindowTicks = 0;
    @Nullable
    private UUID breaker1Player = null;
    private int soloRestartTicks = 0;

    @Nullable
    private UUID ownerUuid;
    private final Set<UUID> allies = new HashSet<>();
    private final SimpleContainer modules = new SimpleContainer(9) {
        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (!(stack.getItem() instanceof BaseModuleItem bm)) {
                return false;
            }
            ModuleType candidate = bm.getModuleType();
            for (int i = 0; i < getContainerSize(); i++) {
                if (i == slot) continue;
                ItemStack existing = getItem(i);
                if (!existing.isEmpty() && existing.getItem() instanceof BaseModuleItem ebm
                        && areModulesIncompatible(candidate, ebm.getModuleType())) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            BaseCoreBlockEntity.this.setChanged();
        }
    };

    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;
    private boolean upgradingMove = false;

    private static final int COOLANT_BUFFER_MB = 4000;
    private final FluidTank coolantTank = new FluidTank(COOLANT_BUFFER_MB, CoreCoolingUnitBlockEntity::isAcceptedFluid) {
        @Override
        protected void onContentsChanged() {
            setChanged();
        }
    };
    private final IItemHandler moduleItemHandler = new InvWrapper(modules) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            int unlocked = TIER_SLOTS[Math.min(Math.max(0, tier), MAX_TIER)];
            if (slot < 0 || slot >= unlocked) return false;
            return modules.canPlaceItem(slot, stack);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!isItemValid(slot, stack)) return stack;
            return super.insertItem(slot, stack, simulate);
        }
    };

    @Nullable
    private UUID lastRepairer;
    private long lastRepairTick = -100L;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (maxReceive <= 0 || isDestroyed()) return 0;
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
            if (maxExtract <= 0 || isDestroyed()) return 0;
            int extracted = Math.min(energyStored, maxExtract);
            if (!simulate && extracted > 0) {
                energyStored -= extracted;
                if (level != null && !level.isClientSide && level.getGameTime() % 10L == 0L) {
                    markDirtyAndSync();
                } else {
                    setChanged();
                }
            }
            return extracted;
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
            return !isDestroyed();
        }

        @Override
        public boolean canReceive() {
            return !isDestroyed();
        }
    };

    public BaseCoreBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.BASE_CORE_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public IFluidHandler getFluidHandler() {
        return coolantTank;
    }

    public IItemHandler getItemHandler() {
        return moduleItemHandler;
    }

    public Component getUnifiedDisplayName() {
        return Component.translatable("block.basenexus.base_core.tier", tier);
    }

    public int getLoadPercent() {
        if (isDestroyed() || isBlackoutActive()) return 0;
        int load = 28;
        if (isShieldActive()) load += 14;
        if (isOverdriveSiege()) load += 58;
        else if (siegeMode) load += 34;
        else if (hasModule(ModuleType.OVERDRIVE) && isShieldActive()) load += 52;
        if (sarcophagusActive) load += 25;
        if (overloaded) load += 22;
        load += Math.round(overheatProgress * 0.35F);
        int upkeep = getUpkeepFePerTick();
        if (upkeep > 0 && energyStored < upkeep * 20) {
            load = Math.max(load, 90);
        }
        return Math.max(0, Math.min(150, load));
    }

    public boolean isOverloadArcActive() {
        if (isInoperable() || isEmergencyBlackoutMode()) return false;
        return isOverdriveSiege()
                || (hasModule(ModuleType.OVERDRIVE) && isShieldActive())
                || getLoadPercent() > 85
                || overheatProgress > 75.0F
                || isOverloaded();
    }

    public boolean isEmergencyBlackoutMode() {
        return !isDestroyed() && (isBlackoutActive() || (hadPowerOnce && energyStored <= 0));
    }

    public void openControlTerminal(ServerPlayer sp) {
        if (facilityLocked) {
            sp.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
            return;
        }
        if (!isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.core.access_denied"), true);
            return;
        }
        final BaseCoreBlockEntity self = this;
        final BlockPos cp = this.worldPosition;
        sp.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return self.getUnifiedDisplayName();
            }

            @Nullable
            @Override
            public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
                return new ControlTerminalMenu(id, inv, self, false);
            }
        }, buf -> {
            buf.writeBlockPos(cp);
            buf.writeBoolean(false);
        });
        sendTerminalSync(sp);
    }

    public int packFlags() {
        int f = 0;
        if (isShieldActive()) f |= 1;
        if (isBroken()) f |= 2;
        if (strictWall) f |= 4;
        if (overloaded) f |= 8;
        if (backupChargeTicks > 0) f |= 16;
        if (hasModule(ModuleType.OVERDRIVE)) f |= 32;
        if (overheatCooldownTicks > 0) f |= 64;
        if (isDestroyed()) f |= 128;
        if (emergencyRepairTicks > 0) f |= 256;
        if (siegeMode) f |= 512;
        if (sarcophagusActive) f |= 1024;
        if (silentRunningActive) f |= 2048;
        return f;
    }

    public void fillContainerData(ContainerData target, int idx, int val) {}

    public int getTerminalData(int idx) {
        return switch (idx) {
            case 0 -> 1; // linked
            case 1 -> tier;
            case 2 -> Math.round(coreHp) & 0xFFFF;
            case 3 -> Math.round(getMaxCoreHp()) & 0xFFFF;
            case 4 -> Math.round(shieldHp) & 0xFFFF;
            case 5 -> Math.round(getMaxShieldHp()) & 0xFFFF;
            case 6 -> energyStored & 0xFFFF;
            case 7 -> getMaxEnergy() & 0xFFFF;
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
            case 18 -> Math.round(coreHp) >>> 16;
            case 19 -> Math.round(getMaxCoreHp()) >>> 16;
            case 20 -> Math.round(shieldHp) >>> 16;
            case 21 -> Math.round(getMaxShieldHp()) >>> 16;
            case 22 -> energyStored >>> 16;
            case 23 -> getMaxEnergy() >>> 16;
            case 24 -> (circuitEnabledMask & 0xF)
                    | (blackoutActive ? 16 : 0)
                    | (breaker1Flipped ? 32 : 0)
                    | (breaker2Flipped ? 64 : 0)
                    | (soloRestartTicks > 0 ? 128 : 0);
            case 25 -> soloRestartTicks > 0 ? (soloRestartTicks + 19) / 20 : (breakerWindowTicks + 19) / 20;
            case 26 -> upgradingToTier;
            case 27 -> (upgradeTicksRemaining + 19) / 20;
            case 28 -> getUpgradeProgressPct();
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

    public static int getOverheatCooldownDuration() {
        return Math.max(20, (int) Math.round(OVERHEAT_COOLDOWN_TICKS * BaseNexusConfig.COOLDOWN_MULT.get()));
    }

    public static int getManualToggleCooldownTicks() {
        return Math.max(20, (int) Math.round(MANUAL_TOGGLE_COOLDOWN_TICKS * BaseNexusConfig.COOLDOWN_MULT.get()));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 5, state -> {
            if (isDestroyed()) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_DESTROYED);
            }
            if (isBroken()) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_BROKEN);
            }
            int t = Math.max(0, Math.min(MAX_TIER, tier));
            SelfDestructSequence.Phase sdPhase = selfDestruct.getPhase();
            if (sdPhase == SelfDestructSequence.Phase.ARMED) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_SD_ARM_TIERS[t]);
            }
            if (sdPhase == SelfDestructSequence.Phase.SPINUP) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_SD_SPINUP_TIERS[t]);
            }
            if (sdPhase == SelfDestructSequence.Phase.DESTABILIZE) {
                state.setControllerSpeed(1.6F);
                return state.setAndContinue(ANIM_SD_SPINUP_TIERS[t]);
            }
            if (sdPhase == SelfDestructSequence.Phase.CRITICAL) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_SD_CRITICAL_TIERS[t]);
            }
            if (sdPhase == SelfDestructSequence.Phase.DETONATED) {
                state.setControllerSpeed(1.0F);
                return state.setAndContinue(ANIM_SD_DETONATE_TIERS[t]);
            }
            state.setControllerSpeed(1.0F);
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

    public CoreState getCoreState() { return coreState; }

    public boolean isStealthActive() {
        return !isInoperable() && (stealthActive || silentRunningActive || hasModule(ModuleType.STEALTH));
    }

    public boolean isSilentRunningActive() {
        return silentRunningActive && !isInoperable();
    }

    public void setSilentRunningActive(boolean active) {
        this.silentRunningActive = active;
        markDirtyAndSync();
    }

    public boolean isSarcophagusActive() {
        return sarcophagusActive && !isInoperable();
    }

    public void setSarcophagusActive(boolean active) {
        this.sarcophagusActive = active;
        if (active && level instanceof ServerLevel sl) {
            for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
                if (worldPosition.equals(gate.getCorePos())) {
                    gate.setAutoModeRemote(false);
                    gate.setOpenRemote(false);
                }
            }
            sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.2F, 0.7F);
            notifyAllies(sl, Component.literal("§c[Протокол «Саркофаг»] §fАктивирован! Шлюзы заблокированы, +50% сопротивление щита, высокий нагрев Ядра!"));
        } else if (!active && level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.9F, 1.1F);
            notifyAllies(sl, Component.literal("§a[Протокол «Саркофаг»] §fОтключён."));
        }
        markDirtyAndSync();
    }

    public boolean isMiniDomeActive() {
        return miniDomeActive && !isInoperable();
    }

    public boolean isBroken() { return coreState == CoreState.BROKEN; }
    public boolean isDestroyed() { return coreState == CoreState.DESTROYED; }
    public boolean isInoperable() { return coreState != CoreState.OPERATIONAL; }
    public boolean isFacilityLocked() { return facilityLocked; }
    public boolean isPrologueSiteCore(@Nullable ServerLevel sl) {
        if (facilityLocked || breachedRuin) return true;
        return ownerUuid == null && sl != null && com.basenexus.prologue.PrologueSavedData.isPrologueActive(sl);
    }
    public void setFacilityLocked(boolean locked) {
        boolean changed = (this.facilityLocked != locked);
        this.facilityLocked = locked;
        if (locked) {
            // Keep Prologue Site-01 core pre-charged (>=85%) so it never flashes FE: 1% or trips player alerts!
            int targetFe = Math.round(getMaxEnergy() * 0.85F);
            if (this.energyStored < targetFe) {
                this.energyStored = targetFe;
                changed = true;
            }
            if (this.blackoutActive || this.circuitEnabledMask != 0b1111 || !this.hadPowerOnce) {
                this.blackoutActive = false;
                this.circuitEnabledMask = 0b1111;
                this.hadPowerOnce = true;
                changed = true;
            }
        }
        if (changed) {
            markDirtyAndSync();
        }
    }
    public static final int PROLOGUE_DOME_RADIUS = 68;

    public boolean isBreachedRuin() { return breachedRuin; }
    public void setBreachedRuin(boolean breached) {
        boolean changed = (this.breachedRuin != breached);
        this.breachedRuin = breached;
        if (breached) {
            // V25: Real post-detonation shutdown — zero dome, zero FE, zero regen, zero lingering ghost shield!
            this.shieldActive = false;
            this.shieldHp = 0.0F;
            this.energyStored = 0;
            this.manualDisabled = true;
            this.miniDomeActive = false;
            this.blackoutActive = true;
            this.circuitEnabledMask = 0;
            this.overheatCooldownTicks = 0;
            this.emergencyRepairTicks = 0;
            this.backupChargeTicks = 0;
            changed = true;
        }
        if (changed) {
            markDirtyAndSync();
        }
    }

    /** True inside the physical West Breach sector opening on Site-01's active R=68m dome (matches BaseCoreRenderer). */
    public boolean isPrologueDomeBreachedAt(double x, double y, double z) {
        if (!facilityLocked || breachedRuin) return false;
        double dx = x - (worldPosition.getX() + 0.5D);
        double dy = y - (worldPosition.getY() + 0.5D);
        double dz = z - (worldPosition.getZ() + 0.5D);
        if (dx >= 0.0D || dy < -6.0D || dy > 14.5D) return false;
        double heightFrac = Math.max(0.0D, Math.min(1.0D, (dy + 4.0D) / 18.5D));
        double halfW = 22.0D * (1.0D - 0.18D * heightFrac * heightFrac);
        return Math.abs(dz) <= halfW;
    }

    /** True along the passable East Escape exit arc on Site-01's active R=68m dome. */
    public boolean isPrologueEastExitAt(double x, double y, double z) {
        if (!facilityLocked || breachedRuin) return false;
        double dx = x - (worldPosition.getX() + 0.5D);
        double dz = z - (worldPosition.getZ() + 0.5D);
        return dx > 0.0D && Math.abs(dz) <= 20.0D;
    }

    public boolean isEmergencyRepairActive() { return emergencyRepairTicks > 0 && !isDestroyed(); }
    public int getEmergencyRepairTicks() { return emergencyRepairTicks; }
    public boolean isShieldActive() { return !breachedRuin && shieldActive && !blackoutActive && isCircuitEnabled(PowerCircuit.SHIELD) && !isInoperable() && overheatCooldownTicks <= 0 && postAbortCooldownTicks <= 0 && microBreachTicks <= 0 && shieldHp > 0.0F; }
    public UUID getCoreId() { return coreId; }

    public void triggerMicroBreach(int ticks) {
        if (ticks > microBreachTicks) {
            microBreachTicks = ticks;
            markDirtyAndSync();
        }
    }

    public void quenchAllOverheat() {
        overheatProgress = 0.0F;
        overheatCooldownTicks = 0;
        markDirtyAndSync();
    }

    public void triggerPhoenixDetonation(ServerLevel sl, Player actor) {
        com.basenexus.event.TacticalArtifactsAndPhoenixHandler.startPhoenixScorch(sl, worldPosition);
        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.2D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 90, 2.5, 2.0, 2.5, 0.15);
        sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 90, 2.5, 2.0, 2.5, 0.15);
        sl.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 6, 1.5, 1.5, 1.5, 0.0);
        sl.playSound(null, worldPosition, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.8F, 0.75F);
        this.shieldActive = false;
        this.shieldHp = 0.0F;
        this.coreHp = 0.0F;
        this.coreState = CoreState.BROKEN;
        SelfDestructSequence.broadcastVoice(sl, worldPosition, 128.0D, "basenexus.sd.voice.art_phoenix");
        notifyAllies(sl, Component.translatable("message.basenexus.phoenix.detonated", actor.getName()));
        markDirtyAndSync();
    }

    @Nullable
    public BaseCoreBlockEntity restoreFromPhoenixSeed(ServerLevel sl, int targetTier, Player actor) {
        int clamped = Math.max(0, Math.min(MAX_TIER, targetTier));
        if (clamped == 0) {
            markDirtyAndSync();
            return this;
        }
        // Perform T0 -> T1 lift if currently T0, then set remaining tier
        BaseCoreBlockEntity activeCore = this;
        if (this.tier == 0) {
            if (!tryUpgradeTo(1, actor)) {
                return null;
            }
            if (sl.getBlockEntity(worldPosition.above()) instanceof BaseCoreBlockEntity lifted) {
                activeCore = lifted;
            }
        }
        activeCore.tier = clamped;
        activeCore.coreState = CoreState.OPERATIONAL;
        activeCore.coreHp = activeCore.getMaxCoreHp();
        activeCore.shieldHp = activeCore.getMaxShieldHp();
        activeCore.orpheusDropped = false;
        activeCore.assembleMultiblock();
        double cx = activeCore.getBlockPos().getX() + 0.5D;
        double cy = activeCore.getBlockPos().getY() + 1.2D;
        double cz = activeCore.getBlockPos().getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy, cz, 60, 1.5, 1.8, 1.5, 0.25);
        sl.playSound(null, activeCore.getBlockPos(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.6F, 1.15F);
        activeCore.markDirtyAndSync();
        return activeCore;
    }
    public boolean isBlackoutActive() { return blackoutActive; }
    public boolean isCircuitEnabled(PowerCircuit c) {
        if (blackoutActive || (circuitEnabledMask & c.bit()) == 0) return false;
        if (c == PowerCircuit.INDUSTRY && siegeMode && !isOverdriveSiege()) return false;
        return true;
    }
    public float getStabilizerDamage() { return stabilizerDamage; }
    public int getPostAbortCooldownTicks() { return postAbortCooldownTicks; }
    public List<BlockPos> getDummyPositions() { return Collections.unmodifiableList(dummyPositions); }
    public boolean isBackupChargeActive() { return !isInoperable() && backupChargeTicks > 0; }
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
    private boolean skyGateOpen = false;
    public boolean isSkyGateOpen() { return skyGateOpen; }
    public void setSkyGateOpen(boolean open) {
        if (this.skyGateOpen != open) {
            this.skyGateOpen = open;
            markDirtyAndSync();
        }
    }
    public boolean isPointInSkyGateOpening(double wx, double wy, double wz) {
        if (!skyGateOpen) return false;
        double dx = wx - (worldPosition.getX() + 0.5D);
        double dy = wy - (worldPosition.getY() + 0.5D);
        double dz = wz - (worldPosition.getZ() + 0.5D);
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return len > 1.0E-4D && (dy / len) > 0.72D;
    }

    public void setShieldShapeMode(int mode) {
        this.shieldShapeMode = Math.max(0, Math.min(2, mode));
        markDirtyAndSync();
    }

    public void triggerBlackout(ServerLevel sl) {
        if (blackoutActive || isPrologueSiteCore(sl)) return;
        blackoutActive = true;
        circuitEnabledMask = 0;
        shieldActive = false;
        breaker1Flipped = false;
        breaker2Flipped = false;
        breakerWindowTicks = 0;
        breaker1Player = null;
        soloRestartTicks = 0;
        DieselAtsControllerBlockEntity.wakeForBlackout(sl, worldPosition);
        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        if (sfx > 0.01F) {
            sl.playSound(null, worldPosition, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.BLOCKS, 1.0F * sfx, 0.85F);
        }
        sl.sendParticles(ParticleTypes.LARGE_SMOKE,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D,
                22, 0.65D, 0.45D, 0.65D, 0.02D);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 0.8D, worldPosition.getZ() + 0.5D,
                18, 0.55D, 0.35D, 0.55D, 0.05D);
        sl.sendParticles(ParticleTypes.FALLING_OBSIDIAN_TEAR,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.6D, worldPosition.getZ() + 0.5D,
                16, 0.6D, 0.25D, 0.6D, 0.0D);
        notifyAllies(sl, Component.literal("§4[БЛЭКАУТ] §cЭнергия истощена — все 4 контура отключены! Сбросьте рубильники A и B в Терминале."));
        SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.blackout");
        markDirtyAndSync();
    }

    public void toggleCircuit(PowerCircuit circuit, ServerPlayer player) {
        if (blackoutActive) {
            player.displayClientMessage(Component.literal("§c[Блэкаут] Сначала выполните сброс двумя рубильниками!"), true);
            return;
        }
        boolean currentlyOn = (circuitEnabledMask & circuit.bit()) != 0;
        if (currentlyOn) {
            circuitEnabledMask &= ~circuit.bit();
            if (circuit == PowerCircuit.SHIELD) {
                shieldActive = false;
            }
        } else {
            circuitEnabledMask |= circuit.bit();
        }
        String label = switch (circuit) {
            case SHIELD -> "Щит";
            case DEFENSE -> "Оборона";
            case CLIMATE -> "Климат";
            case INDUSTRY -> "Промзона";
        };
        player.displayClientMessage(Component.literal("§b[Контур: " + label + "] " + (!currentlyOn ? "§aВКЛ" : "§cСБРОС НАГРУЗКИ (ВЫКЛ)")), true);
        markDirtyAndSync();
    }

    public void flipBreaker(int breakerIndex, ServerPlayer player) {
        if (!blackoutActive) {
            player.displayClientMessage(Component.literal("§a[Рубильники] Блэкаута нет — система работает штатно."), true);
            return;
        }
        if (soloRestartTicks > 0) {
            player.displayClientMessage(Component.literal("§e[Соло-перезапуск] Конденсаторы раскручиваются: §f" + ((soloRestartTicks + 19) / 20) + "с"), true);
            return;
        }
        if (!(level instanceof ServerLevel sl)) return;

        if (breakerIndex == 1) {
            breaker1Flipped = true;
            breakerWindowTicks = 60; // 3 seconds window
            breaker1Player = player.getUUID();
            sl.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.9F, 1.1F);
            player.displayClientMessage(Component.literal("§e[Рубильник A] §aВЗВЕДЁН! Переключите Рубильник B в течение 3с."), true);
            markDirtyAndSync();
            return;
        }

        if (breakerIndex == 2) {
            if (!breaker1Flipped || breakerWindowTicks <= 0) {
                player.displayClientMessage(Component.literal("§c[Рубильник B] Сначала взведите Рубильник A!"), true);
                return;
            }
            breaker2Flipped = true;
            boolean cooperative = breaker1Player != null && !breaker1Player.equals(player.getUUID());
            if (cooperative) {
                completeBlackoutReset(sl, player, true);
            } else {
                // Solo fallback: costs 2500 FE backup charge for instant reset, or 5s manual crank if FE < 2500
                if (energyStored >= 2500) {
                    energyStored -= 2500;
                    completeBlackoutReset(sl, player, false);
                    player.displayClientMessage(Component.literal("§e[Соло-сброс] §aПотрачено 2500 FE резервного заряда. Питание восстановлено!"), true);
                } else {
                    soloRestartTicks = 100; // 5 seconds manual spin-up
                    breakerWindowTicks = 0;
                    sl.playSound(null, worldPosition, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.8F, 0.9F);
                    player.displayClientMessage(Component.literal("§e[Соло-сброс] §fНедостаточно FE (<2500). Ручная раскрутка: §e5с..."), true);
                    markDirtyAndSync();
                }
            }
        }
    }

    private void completeBlackoutReset(ServerLevel sl, @Nullable ServerPlayer actor, boolean cooperative) {
        blackoutActive = false;
        circuitEnabledMask = 0b1111;
        breaker1Flipped = false;
        breaker2Flipped = false;
        breakerWindowTicks = 0;
        breaker1Player = null;
        soloRestartTicks = 0;
        if (!manualDisabled && energyStored > 0 && shieldHp > 0.0F) {
            shieldActive = true;
        }
        sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.0F, 1.25F);
        notifyAllies(sl, Component.literal(cooperative
                ? "§a[Два рубильника] §fКооперативный перезапуск выполнен! Все 4 контура в сети."
                : "§a[Перезапуск] §fПитание Ядра восстановлено. Все 4 контура в сети."));
        SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.breakers_restored");
        markDirtyAndSync();
    }

    public int getPaintColor() {
        if (isInoperable() || overheatCooldownTicks > 0 || shieldHp < getMaxShieldHp() * 0.20F) {
            return 0xFF3344;
        }
        if (hasModule(ModuleType.OVERDRIVE) && overheatProgress >= 65.0F) {
            return 0xFF9922;
        }
        return shieldColorRgb & 0xFFFFFF;
    }

    public int getShieldRadius() {
        if (facilityLocked && !breachedRuin) {
            return PROLOGUE_DOME_RADIUS;
        }
        int base = TIER_RADII[Math.min(tier, MAX_TIER)];
        return base + countModule(ModuleType.RANGE) * 6;
    }

    public boolean isSiegeMode() { return siegeMode; }

    public boolean isOverdriveSiege() {
        return siegeMode && hasModule(ModuleType.OVERDRIVE);
    }

    public float getTurretFireRateMultiplier() {
        return isOverdriveSiege() ? 1.40F : 1.0F;
    }

    public void setSiegeMode(boolean on) {
        boolean wasOn = this.siegeMode;
        this.siegeMode = on;
        if (level instanceof ServerLevel sl) {
            for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
                if (worldPosition.equals(gate.getCorePos())) {
                    if (on) {
                        gate.setAutoModeRemote(false);
                        gate.setOpenRemote(false);
                    } else {
                        gate.setAutoModeRemote(true);
                    }
                }
            }
            if (on && !wasOn) {
                sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 0.85F);
                sl.playSound(null, worldPosition, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.65F, 0.65F);
                if (isOverdriveSiege()) {
                    sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.1F, 0.75F);
                    SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.overdrive_siege");
                } else {
                    SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.siege_engage");
                }
            }
        }
        markDirtyAndSync();
    }

    public static int getUpgradeDurationTicks(int targetTier) {
        return switch (targetTier) {
            case 1 -> 400;   // 20s
            case 2 -> 900;   // 45s
            case 3 -> 1800;  // 90s
            case 4 -> 3000;  // 150s
            case 5 -> 4800;  // 240s
            default -> 400;
        };
    }

    public int getUpgradingToTier() { return upgradingToTier; }
    public int getUpgradeTicksRemaining() { return upgradeTicksRemaining; }
    public int getUpgradeTotalTicks() { return upgradeTotalTicks; }
    public boolean isUpgrading() { return upgradingToTier > 0 && upgradeTicksRemaining > 0; }
    public float getPowerMultiplier() { return isUpgrading() ? 0.5F : 1.0F; }

    public int getUpgradeProgressPct() {
        if (upgradingToTier <= 0 || upgradeTotalTicks <= 0) return 0;
        int done = Math.max(0, upgradeTotalTicks - upgradeTicksRemaining);
        return Math.min(100, Math.round((done * 100.0F) / upgradeTotalTicks));
    }

    public int getBioPurgeCooldownTicks() { return bioPurgeCooldownTicks; }

    public void coolOverheat(float amount) {
        if (amount > 0.0F && overheatProgress > 0.0F) {
            overheatProgress = Math.max(0.0F, overheatProgress - amount);
            setChanged();
        }
    }

    public boolean triggerBioPurge(ServerLevel sl, @Nullable ServerPlayer requester) {
        if (isInoperable()) {
            if (requester != null) requester.displayClientMessage(Component.literal("§c[Био-зачистка] Ядро неисправно!"), true);
            return false;
        }
        if (bioPurgeCooldownTicks > 0) {
            if (requester != null) requester.displayClientMessage(Component.literal("§e[Био-зачистка] Перезарядка: " + ((bioPurgeCooldownTicks + 19) / 20) + "с"), true);
            return false;
        }
        int cost = 15_000;
        if ((requester == null || !requester.isCreative()) && energyStored < cost) {
            if (requester != null) requester.displayClientMessage(Component.literal("§c[Био-зачистка] Требуется 15 000 FE!"), true);
            return false;
        }
        if (requester == null || !requester.isCreative()) {
            drawEnergy(cost);
        }
        bioPurgeCooldownTicks = 1200; // 60s cooldown

        double r = getShieldRadius() + 8.0D;
        AABB box = new AABB(worldPosition).inflate(r);
        int purgedMobs = 0;
        for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, box)) {
            if (le instanceof Player p && isOwnerOrAlly(p.getUUID())) {
                removeMadnessEffects(p);
                p.removeEffect(MobEffects.POISON);
                p.removeEffect(MobEffects.WITHER);
            } else if (ModIntegrations.isSporeEntity(le) || ModIntegrations.isHordeEntity(le)) {
                le.hurt(sl.damageSources().freeze(), 20.0F);
                le.setTicksFrozen(220);
                le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 160, 3));
                purgedMobs++;
            }
        }

        // Purge Spore biomass & mycelium around perimeter
        int ir = (int) Math.min(28, Math.round(r));
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int purgedBlocks = 0;
        for (int dx = -ir; dx <= ir; dx++) {
            for (int dz = -ir; dz <= ir; dz++) {
                if (dx * dx + dz * dz > ir * ir) continue;
                for (int dy = -4; dy <= 6; dy++) {
                    mp.set(worldPosition.getX() + dx, worldPosition.getY() + dy, worldPosition.getZ() + dz);
                    if (!sl.isLoaded(mp)) continue;
                    BlockState bs = sl.getBlockState(mp);
                    if (bs.is(Blocks.MYCELIUM)) {
                        sl.setBlock(mp, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
                        purgedBlocks++;
                    } else {
                        String ns = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(bs.getBlock()).getNamespace();
                        if ("spore".equals(ns) || "sporewithin".equals(ns)) {
                            sl.removeBlock(mp, false);
                            purgedBlocks++;
                        }
                    }
                }
            }
        }

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.5D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 8, 2.5, 1.5, 2.5, 0.0);
        sl.sendParticles(ParticleTypes.SNOWFLAKE, cx, cy, cz, 120, r * 0.45, 3.0, r * 0.45, 0.15);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2.2F, 1.45F);
        notifyAllies(sl, Component.literal("§b[Био-зачистка] §aВолна прошла! Заражённых: §e" + purgedMobs + "§a, биомассы очищено: §e" + purgedBlocks));
        markDirtyAndSync();
        return true;
    }

    public float getMaxShieldHp() {
        float base = TIER_MAX_SHIELD[Math.min(tier, MAX_TIER)];
        float mult = 1.0F + 0.35F * countModule(ModuleType.SHIELD_CAP);
        if (isOverdriveSiege()) {
            mult *= 1.50F;
        }
        if (selfDestruct.isActive()) {
            mult *= selfDestruct.getShieldOvercharge();
        }
        if (hasModule(ModuleType.STEALTH)) {
            mult *= 0.75F;
        }
        if (stabilizerDamage > 0.0F) {
            mult *= Math.max(0.35F, 1.0F - 0.45F * stabilizerDamage);
        }
        return Math.max(100.0F, base * mult * BaseNexusConfig.SHIELD_MULT.get().floatValue());
    }

    public int getUpkeepFePerTick() {
        float mult = 1.0F;
        if (isOverdriveSiege()) mult += 0.65F;
        else if (siegeMode) mult += 0.45F;
        if (hasModule(ModuleType.STEALTH)) mult += 0.20F;
        if (hasModule(ModuleType.THORNS)) mult += 0.15F;
        mult += 0.30F * countModule(ModuleType.DRONE_BAY);
        if (hasModule(ModuleType.WIRELESS_CHARGE)) mult += 0.20F;
        int energyOpt = countModule(ModuleType.ENERGY_OPT);
        if (energyOpt > 0) {
            mult *= (float) Math.pow(0.75D, energyOpt);
        }
        if (!isCircuitEnabled(PowerCircuit.CLIMATE)) mult *= 0.85F;
        if (!isCircuitEnabled(PowerCircuit.INDUSTRY)) mult *= 0.85F;
        if (!isCircuitEnabled(PowerCircuit.DEFENSE)) mult *= 0.90F;
        return Math.max(1, Math.round(TIER_FE_UPKEEP[Math.min(tier, MAX_TIER)] * mult));
    }

    public int receiveEnergy(int maxReceive) {
        return energyStorage.receiveEnergy(maxReceive, false);
    }

    public int drawEnergy(int maxExtract) {
        if (maxExtract <= 0 || isDestroyed()) return 0;
        int drawn = Math.min(energyStored, maxExtract);
        if (drawn > 0) {
            energyStored -= drawn;
            setChanged();
        }
        return drawn;
    }

    public int getEnergyStored() { return energyStored; }

    public int getMaxEnergy() {
        double base = TIER_MAX_ENERGY[Math.min(tier, MAX_TIER)];
        double mult = 1.0D + 0.30D * countModule(ModuleType.ENERGY_OPT);
        return Math.max(1000, (int) Math.min(Integer.MAX_VALUE / 2, Math.round(base * mult * BaseNexusConfig.ENERGY_MULT.get())));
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
        int validBits = (1 << ModuleType.values().length) - 1;
        return moduleEnabledMask & validBits;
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

    private static String getModuleShortName(ModuleType type) {
        return switch (type) {
            case OVERDRIVE -> "Овердрайв";
            case CRYO -> "Крио-контур";
            case CLIMATE -> "Климат-контроль";
            case RANGE -> "Усилитель поля";
            case BACKUP_CHARGE -> "Резервный конденсатор";
            case EMERGENCY -> "Аварийный протокол";
            case AUTO_DESTRUCT -> "Авто-ликвидация";
            case STEALTH -> "Стелс-поле";
            case THORNS -> "Электро-шипы";
            case NANOREPAIR -> "Нано-ремонт";
            case DRONE_BAY -> "Ангар дронов";
            case SHIELD_CAP -> "Усиление щита";
            case ENERGY_OPT -> "Оптимизатор энергии";
            case WIRELESS_CHARGE -> "Беспроводная зарядка";
        };
    }

    public void toggleModule(ModuleType type, ServerPlayer player) {
        if (!hasInstalledModule(type)) {
            player.displayClientMessage(Component.literal("§eМодуль не установлен в активный слот Ядра."), true);
            return;
        }
        String shortName = getModuleShortName(type);
        if (!isModuleEnabled(type)) {
            for (ModuleType other : ModuleType.values()) {
                if (other != type && areModulesIncompatible(type, other)
                        && hasInstalledModule(other) && isModuleEnabled(other)) {
                    player.displayClientMessage(Component.literal(
                            "§c[Конфликт модулей] Нельзя включить §e" + shortName
                                    + "§c, пока активен §e" + getModuleShortName(other) + "§c!"), true);
                    return;
                }
            }
        }
        int bit = 1 << type.ordinal();
        moduleEnabledMask ^= bit;
        boolean nowOn = (moduleEnabledMask & bit) != 0;
        if (type == ModuleType.STEALTH) {
            stealthActive = nowOn;
        }
        if (type == ModuleType.OVERDRIVE && nowOn && siegeMode && level instanceof ServerLevel sl) {
            SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.overdrive_siege");
        }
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
        if (isDestroyed()) {
            player.displayClientMessage(Component.literal("§4Ядро УНИЧТОЖЕНО! Обычный ремкомплект бессилен — требуется Реконструктор Ядра (Core Reconstructor)."), true);
            return false;
        }
        boolean needRepair = isBroken() || coreHp < getMaxCoreHp() || shieldHp < getMaxShieldHp() || overloaded || stabilizerDamage > 0.0F;
        if (!needRepair) {
            player.displayClientMessage(Component.literal("§aЯдро и щит полностью исправны."), true);
            return false;
        }
        long now = sl.getGameTime();
        boolean coop = lastRepairer != null && !lastRepairer.equals(player.getUUID()) && (now - lastRepairTick) <= 40L;
        lastRepairer = player.getUUID();
        lastRepairTick = now;

        boolean wasBroken = isBroken();
        float mult = coop ? 2.0F : 1.0F;
        if (stabilizerDamage > 0.0F) {
            stabilizerDamage = Math.max(0.0F, stabilizerDamage - 0.15F * mult);
            if (stabilizerDamage <= 0.0F) {
                overloaded = false;
            }
        } else {
            overloaded = false;
        }
        if (coreHp < getMaxCoreHp()) {
            coreHp = Math.min(getMaxCoreHp(), coreHp + 60F * mult);
        } else if (postAbortCooldownTicks <= 0) {
            shieldHp = Math.min(getMaxShieldHp(), shieldHp + 150F * mult);
        }
        if (wasBroken && coreHp > 0.0F) {
            coreState = CoreState.OPERATIONAL;
        }
        if (coreHp >= getMaxCoreHp()) {
            orpheusDropped = false;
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

    public boolean reconstructByPlayer(Player player) {
        if (!(level instanceof ServerLevel sl)) return false;
        if (!isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет прав доступа к Ядру!"), true);
            return false;
        }
        if (!isDestroyed()) {
            player.displayClientMessage(Component.literal("§eРеконструктор требуется только для УНИЧТОЖЕННОГО (DESTROYED) Ядра."), true);
            return false;
        }
        this.tier = 0;
        this.coreState = CoreState.OPERATIONAL;
        this.coreHp = Math.max(1.0F, getMaxCoreHp() * 0.25F);
        this.shieldHp = getMaxShieldHp() * 0.15F;
        this.shieldActive = false;
        this.overloaded = false;
        this.overheatProgress = 0.0F;
        this.overheatCooldownTicks = 0;
        this.emergencyRepairTicks = 0;
        this.orpheusDropped = false;
        this.selfDestruct.reset();
        assembleMultiblock();
        triggerNaniteReconstructionWave(sl);

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.2D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy, cz, 55, 1.4, 1.8, 1.4, 0.25);
        sl.sendParticles(ParticleTypes.END_ROD, cx, cy + 0.5D, cz, 35, 1.2, 2.2, 1.2, 0.08);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 30, 1.5, 1.5, 1.5, 0.12);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.6F, 1.1F);
        notifyAllies(sl, Component.literal("§b[Реконструкция Ядра] §aНанит-волна очистила кратер! Ядро восстановлено на T0 (OPERATIONAL, 25% HP, память сохранена)."));
        markDirtyAndSync();
        return true;
    }

    /**
     * Nanite Reconstruction Wave: clears lava/fire in R=6 around the Core and
     * builds a clean 5x5 stone/iron foundation platform directly underneath it.
     */
    private void triggerNaniteReconstructionWave(ServerLevel sl) {
        final int clearR = 6;
        final int clearRSq = clearR * clearR;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int dx = -clearR; dx <= clearR; dx++) {
            for (int dy = -clearR; dy <= clearR; dy++) {
                for (int dz = -clearR; dz <= clearR; dz++) {
                    if (dx * dx + dy * dy + dz * dz > clearRSq) continue;
                    mp.set(worldPosition.getX() + dx, worldPosition.getY() + dy, worldPosition.getZ() + dz);
                    if (mp.equals(worldPosition) || !sl.isLoaded(mp) || sl.isOutsideBuildHeight(mp)) continue;
                    BlockState bs = sl.getBlockState(mp);
                    if (bs.is(Blocks.LAVA) || bs.getFluidState().is(FluidTags.LAVA)
                            || bs.is(Blocks.FIRE) || bs.is(Blocks.SOUL_FIRE)) {
                        sl.setBlock(mp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }

        // Clean 5x5 stone/iron foundation platform under the Core (dy = -1)
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                mp.set(worldPosition.getX() + dx, worldPosition.getY() - 1, worldPosition.getZ() + dz);
                if (!sl.isLoaded(mp) || sl.isOutsideBuildHeight(mp)) continue;
                BlockState existing = sl.getBlockState(mp);
                if (existing.getDestroySpeed(sl, mp) < 0.0F) continue; // Keep bedrock/indestructible
                boolean isIronSupport = (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) && (dx == 0 || dz == 0);
                BlockState platformBlock = isIronSupport
                        ? Blocks.IRON_BLOCK.defaultBlockState()
                        : Blocks.STONE_BRICKS.defaultBlockState();
                sl.setBlock(mp, platformBlock, Block.UPDATE_ALL);
            }
        }

        // Expanding ring of nanite particles around the platform
        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 0.2D;
        double cz = worldPosition.getZ() + 0.5D;
        for (int i = 0; i < 24; i++) {
            double ang = (Math.PI * 2.0D * i) / 24.0D;
            sl.sendParticles(ParticleTypes.END_ROD,
                    cx + Math.cos(ang) * 3.2D, cy, cz + Math.sin(ang) * 3.2D,
                    2, 0.2, 0.3, 0.2, 0.02);
        }
    }

    public boolean tryUpgradeTo(int targetTier, Player player) {
        // Always show visible scaffolding/sparks build-up animation (even in Creative!);
        // Creative gets a brisk 6s (120t) preview instead of an instant silent swap.
        return startTimedUpgrade(targetTier, player, false);
    }

    public boolean startTimedUpgrade(int targetTier, Player player, boolean instant) {
        if (!(level instanceof ServerLevel sl)) return false;
        if (facilityLocked) {
            player.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
            return false;
        }
        if (!isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет прав доступа к Ядру!"), true);
            return false;
        }
        if (isDestroyed()) {
            player.displayClientMessage(Component.literal("§4Ядро УНИЧТОЖЕНО! Сначала восстановите его Реконструктором Ядра."), true);
            return false;
        }
        if (isBroken()) {
            player.displayClientMessage(Component.literal("§cСначала отремонтируйте Ядро!"), true);
            return false;
        }
        if (upgradingToTier > 0) {
            if (instant && targetTier == upgradingToTier) {
                return completeTierUpgrade(sl, targetTier, player);
            }
            int sec = (upgradeTicksRemaining + 19) / 20;
            player.displayClientMessage(Component.literal("§eЯдро уже улучшается до Tier " + upgradingToTier + " (" + getUpgradeProgressPct() + "%, " + sec + "с)."), true);
            return false;
        }
        if (targetTier != this.tier + 1 || targetTier > MAX_TIER) {
            player.displayClientMessage(Component.literal("§eНужен улучшитель Tier " + (this.tier + 1) + " (сейчас Tier " + this.tier + ")."), true);
            return false;
        }

        // Pre-validate multiblock clearance (dryRun = true) before starting timer
        Set<BlockPos> preFootprint = buildUpgradeFootprint(worldPosition, this.tier, targetTier);
        if (!preFootprint.isEmpty()) {
            MultiblockRelocator.RelocationResult rel = MultiblockRelocator.clearZoneForMultiblock(
                    sl, preFootprint, buildSelfSet(), worldPosition, true);
            if (!rel.success()) {
                player.displayClientMessage(rel.errorMessage() != null
                        ? rel.errorMessage()
                        : Component.literal("§cМесто заблокировано на " + (rel.blockerPos() != null ? rel.blockerPos().toShortString() : "")), false);
                return false;
            }
        }

        if (instant) {
            return completeTierUpgrade(sl, targetTier, player);
        }

        boolean creativePreview = player.isCreative();
        int total = creativePreview ? 120 : getUpgradeDurationTicks(targetTier);
        this.upgradingToTier = targetTier;
        this.upgradeTotalTicks = total;
        this.upgradeTicksRemaining = total;
        this.upgradeCreativePreview = creativePreview;
        markDirtyAndSync();
        sl.playSound(null, worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.9F, 1.1F);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.8F, 1.25F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D,
                22, 1.2D, 1.0D, 1.2D, 0.12D);
        sl.sendParticles(ParticleTypes.END_ROD,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D,
                14, 1.0D, 1.0D, 1.0D, 0.08D);
        SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.core_upgrade_start");
        player.displayClientMessage(Component.literal("§b[Base Nexus] §eНачато улучшение до Tier " + targetTier + " (" + (total / 20) + "с)..."), true);
        return true;
    }

    private boolean completeTierUpgrade(ServerLevel sl, int targetTier, @Nullable Player actor) {
        // Safely clear/relocate blocking blocks BEFORE resetting upgrade state
        Set<BlockPos> footprint = buildUpgradeFootprint(worldPosition, this.tier, targetTier);
        if (!footprint.isEmpty()) {
            MultiblockRelocator.RelocationResult rel = MultiblockRelocator.clearZoneForMultiblock(
                    sl, footprint, buildSelfSet(), worldPosition, false);
            if (!rel.success()) {
                Component err = rel.errorMessage() != null
                        ? rel.errorMessage()
                        : Component.literal("§cУлучшение до T" + targetTier + " приостановлено: мешают блоки!");
                if (actor != null) {
                    actor.displayClientMessage(err, false);
                } else {
                    this.upgradeTicksRemaining = 40;
                    notifyAllies(sl, err);
                    markDirtyAndSync();
                }
                return false;
            }
        }

        this.upgradingToTier = 0;
        this.upgradeTicksRemaining = 0;
        this.upgradeTotalTicks = 0;
        this.upgradeCreativePreview = false;

        // T0 -> T1 auto-lift: move master block up 1 block (zone already safely cleared/relocated above)
        if (this.tier == 0 && targetTier == 1) {
            BlockPos newMasterPos = worldPosition.above();
            CompoundTag snapshot = this.saveWithoutMetadata(sl.registryAccess());
            this.upgradingMove = true;
            BlockPos oldPos = this.worldPosition;
            sl.removeBlock(oldPos, false);
            sl.setBlock(newMasterPos, BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(newMasterPos) instanceof BaseCoreBlockEntity newCore) {
                newCore.loadWithComponents(snapshot, sl.registryAccess());
                newCore.upgradingToTier = 0;
                newCore.upgradeTicksRemaining = 0;
                newCore.upgradeTotalTicks = 0;
                newCore.upgradeCreativePreview = false;
                newCore.tier = 1;
                newCore.coreHp = newCore.getMaxCoreHp();
                newCore.shieldHp = newCore.getMaxShieldHp();
                newCore.assembleMultiblock();
                BaseCoreRegistry.register(sl, newMasterPos);
                relinkNearbySupportBlocks(sl, oldPos, newMasterPos);
                newCore.spawnTierUpShockwave(sl, newMasterPos, 1);
                newCore.markDirtyAndSync();
                SelfDestructSequence.broadcastVoice(sl, newMasterPos, Math.max(48.0D, newCore.getShieldRadius() + 24.0D), "basenexus.sd.voice.core_upgrade_complete");
                com.basenexus.event.NexusAdvancements.grantNearby(sl, newMasterPos, 32.0D, "tier_1_online");
            }
            if (actor != null) {
                if (actor instanceof ServerPlayer sp) {
                    com.basenexus.event.NexusAdvancements.grant(sp, "tier_1_online");
                }
                actor.displayClientMessage(Component.literal("§b[Base Nexus] §aЯдро поднялось и улучшено до Tier 1 (3x2x3)!"), true);
            }
            return true;
        }

        this.tier = targetTier;
        this.coreHp = getMaxCoreHp();
        this.shieldHp = getMaxShieldHp();
        assembleMultiblock();
        spawnTierUpShockwave(sl, worldPosition, targetTier);
        markDirtyAndSync();
        SelfDestructSequence.broadcastVoice(sl, worldPosition, Math.max(48.0D, getShieldRadius() + 24.0D), "basenexus.sd.voice.core_upgrade_complete");
        if (targetTier >= 1) {
            com.basenexus.event.NexusAdvancements.grantNearby(sl, worldPosition, 36.0D, "tier_1_online");
            if (actor instanceof ServerPlayer sp) com.basenexus.event.NexusAdvancements.grant(sp, "tier_1_online");
        }
        if (targetTier >= 5) {
            com.basenexus.event.NexusAdvancements.grantNearby(sl, worldPosition, 48.0D, "citadel_t5");
            if (actor instanceof ServerPlayer sp) com.basenexus.event.NexusAdvancements.grant(sp, "citadel_t5");
        }
        if (actor != null) {
            actor.displayClientMessage(Component.literal("§b[Base Nexus] §aЯдро улучшено до Tier " + targetTier + "!"), true);
        } else {
            notifyAllies(sl, Component.literal("§b[Base Nexus] §aЯдро улучшено до Tier " + targetTier + "!"));
        }
        return true;
    }

    private Set<BlockPos> buildSelfSet() {
        Set<BlockPos> self = new HashSet<>(dummyPositions);
        self.add(worldPosition.immutable());
        return self;
    }

    private static Set<BlockPos> buildUpgradeFootprint(BlockPos masterPos, int currentTier, int targetTier) {
        Set<BlockPos> footprint = new LinkedHashSet<>();
        if (currentTier == 0 && targetTier == 1) {
            // 3x2x3 lift zone plus T1 center spire at dy=+2
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos p = masterPos.offset(dx, dy, dz);
                        if (!p.equals(masterPos)) footprint.add(p);
                    }
                }
            }
            footprint.add(masterPos.above(2));
            return footprint;
        }
        // Higher tiers keep masterPos in place and expand upward/outward
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                footprint.add(masterPos.offset(dx, -1, dz));
            }
        }
        if (targetTier >= 5) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) continue;
                    if (Math.abs(dx) + Math.abs(dz) <= 3) {
                        footprint.add(masterPos.offset(dx, -1, dz));
                    }
                }
            }
        }
        int cornerMaxDy = switch (targetTier) {
            case 1 -> 0;
            case 2, 3 -> 1;
            case 4 -> 2;
            default -> 3;
        };
        int centerMaxDy = switch (targetTier) {
            case 1 -> 0;
            case 2, 3 -> 1;
            case 4 -> 3;
            default -> 4;
        };
        for (int dy = 0; dy <= cornerMaxDy; dy++) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    footprint.add(masterPos.offset(sx, dy, sz));
                }
            }
        }
        if (targetTier >= 5) {
            int[][] outerButtresses = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
            for (int[] ob : outerButtresses) {
                for (int dy = 0; dy <= 2; dy++) {
                    footprint.add(masterPos.offset(ob[0], dy, ob[1]));
                }
            }
        }
        for (int dy = 1; dy <= centerMaxDy; dy++) {
            footprint.add(masterPos.offset(0, dy, 0));
        }
        return footprint;
    }

    private static void relinkNearbySupportBlocks(ServerLevel sl, BlockPos oldPos, BlockPos newPos) {
        int r = 24;
        double rSq = r * r;
        int minCx = (newPos.getX() - r) >> 4;
        int maxCx = (newPos.getX() + r) >> 4;
        int minCz = (newPos.getZ() - r) >> 4;
        int maxCz = (newPos.getZ() + r) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                for (BlockEntity be : sl.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be.isRemoved()) continue;
                    BlockPos bp = be.getBlockPos();
                    if (bp.distSqr(newPos) > rSq) continue;
                    if (be instanceof CoreCoolingUnitBlockEntity cooling) {
                        if (oldPos.equals(cooling.getCorePos()) || bp.distSqr(newPos) <= 256.0D) {
                            cooling.setCorePos(newPos);
                        }
                    } else if (be.getClass().getName().equals("com.basenexus.compat.create.CreateKineticInputBlockEntity")) {
                        try {
                            Method m = be.getClass().getMethod("onCoreRelocated", BlockPos.class, BlockPos.class);
                            m.invoke(be, oldPos, newPos);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }
    }

    private void spawnTierUpShockwave(ServerLevel sl, BlockPos center, int newTier) {
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, center.getX() + 0.5, center.getY() + 1.0, center.getZ() + 0.5, 40, 1.2, 1.2, 1.2, 0.12);
        for (int deg = 0; deg < 360; deg += 15) {
            double rad = Math.toRadians(deg);
            double px = center.getX() + 0.5 + Math.cos(rad) * (1.5 + newTier * 0.4);
            double pz = center.getZ() + 0.5 + Math.sin(rad) * (1.5 + newTier * 0.4);
            sl.sendParticles(ParticleTypes.END_ROD, px, center.getY() + 0.6, pz, 2, 0.1, 0.3, 0.1, 0.05);
        }
        sl.playSound(null, center, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.4F, 1.2F);
    }

    private void placeDummyAt(ServerLevel sl, BlockPos dp) {
        placeDummyAt(sl, dp, NexusDummyBlockEntity.DummyRole.CASING, Direction.NORTH);
    }

    private void placeDummyAt(ServerLevel sl, BlockPos dp, NexusDummyBlockEntity.DummyRole role, Direction facing) {
        BlockState bs = sl.getBlockState(dp);
        if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
            sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                dummy.setMaster(worldPosition, role, facing);
            }
            dummyPositions.add(dp.immutable());
        }
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        disassembleMultiblock();
        if (tier == 0) {
            setChanged();
            return;
        }

        // 3x3 crater/base pedestal at dy = -1 (shared by T1..T5 and DESTROYED husk)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                NexusDummyBlockEntity.DummyRole role = NexusDummyBlockEntity.DummyRole.PEDESTAL;
                Direction facing = Direction.NORTH;
                if (!isDestroyed()) {
                    if (dx == 0 && dz == -1) {
                        role = tier >= 5 ? NexusDummyBlockEntity.DummyRole.CONDUIT : NexusDummyBlockEntity.DummyRole.PORT_FE;
                        facing = Direction.NORTH;
                    } else if (dx == 0 && dz == 1) {
                        role = tier >= 5 ? NexusDummyBlockEntity.DummyRole.CONDUIT : NexusDummyBlockEntity.DummyRole.PORT_FE;
                        facing = Direction.SOUTH;
                    } else if (dx == 1 && dz == 0) {
                        role = tier >= 5 ? NexusDummyBlockEntity.DummyRole.CONDUIT : NexusDummyBlockEntity.DummyRole.PORT_FE;
                        facing = Direction.EAST;
                    } else if (dx == -1 && dz == 0) {
                        role = tier >= 5 ? NexusDummyBlockEntity.DummyRole.CONDUIT : NexusDummyBlockEntity.DummyRole.PORT_FE;
                        facing = Direction.WEST;
                    } else if (dx == 1 && dz == 1) {
                        role = NexusDummyBlockEntity.DummyRole.PORT_COOLANT;
                        facing = Direction.SOUTH;
                    } else if (dx == -1 && dz == -1) {
                        role = NexusDummyBlockEntity.DummyRole.PORT_KINETIC;
                        facing = Direction.NORTH;
                    } else if (dx == 1 && dz == -1) {
                        role = NexusDummyBlockEntity.DummyRole.PORT_DATA;
                        facing = Direction.EAST;
                    }
                }
                placeDummyAt(sl, worldPosition.offset(dx, -1, dz), role, facing);
            }
        }

        // DESTROYED core keeps only the 3x3 crater pedestal
        if (isDestroyed()) {
            setChanged();
            return;
        }

        // T5 Citadel wide 5x5 octagonal plinth extensions at dy = -1
        if (tier >= 5) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) continue;
                    if (Math.abs(dx) + Math.abs(dz) <= 3) {
                        NexusDummyBlockEntity.DummyRole role = NexusDummyBlockEntity.DummyRole.PEDESTAL;
                        Direction facing = Direction.NORTH;
                        if (dx == 0 && dz == -2) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_FE;
                            facing = Direction.NORTH;
                        } else if (dx == 0 && dz == 2) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_FE;
                            facing = Direction.SOUTH;
                        } else if (dx == 2 && dz == 0) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_FE;
                            facing = Direction.EAST;
                        } else if (dx == -2 && dz == 0) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_FE;
                            facing = Direction.WEST;
                        } else if (dx == 2 && dz == -1) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_COOLANT;
                            facing = Direction.EAST;
                        } else if (dx == -2 && dz == -1) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_KINETIC;
                            facing = Direction.WEST;
                        } else if (dx == 1 && dz == 2) {
                            role = NexusDummyBlockEntity.DummyRole.PORT_DATA;
                            facing = Direction.SOUTH;
                        }
                        placeDummyAt(sl, worldPosition.offset(dx, -1, dz), role, facing);
                    }
                }
            }
        }

        // Exact per-tier inner corner pylons & center spire matching v5.2 geo bounds (Y-1 offset)
        int cornerMaxDy = switch (tier) {
            case 1 -> 0;
            case 2, 3 -> 1;
            case 4 -> 2;
            default -> 3; // T5
        };
        int centerMaxDy = switch (tier) {
            case 1 -> 0;
            case 2, 3 -> 1;
            case 4 -> 3;
            default -> 4; // T5
        };

        for (int dy = 0; dy <= cornerMaxDy; dy++) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    Direction facing = sx > 0 ? Direction.EAST : Direction.WEST;
                    placeDummyAt(sl, worldPosition.offset(sx, dy, sz), NexusDummyBlockEntity.DummyRole.CASING, facing);
                }
            }
        }

        // T5 monumental 4 outer cardinal stabilizer buttresses (total 8 pylons on T5)
        if (tier >= 5) {
            int[][] outerButtresses = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
            Direction[] buttressFaces = {Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH};
            for (int i = 0; i < outerButtresses.length; i++) {
                int[] ob = outerButtresses[i];
                Direction bf = buttressFaces[i];
                for (int dy = 0; dy <= 2; dy++) {
                    NexusDummyBlockEntity.DummyRole role = (dy == 0)
                            ? NexusDummyBlockEntity.DummyRole.CONDUIT
                            : NexusDummyBlockEntity.DummyRole.CASING;
                    placeDummyAt(sl, worldPosition.offset(ob[0], dy, ob[1]), role, bf);
                }
            }
        }

        for (int dy = 1; dy <= centerMaxDy; dy++) {
            placeDummyAt(sl, worldPosition.offset(0, dy, 0), NexusDummyBlockEntity.DummyRole.CASING, Direction.UP);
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

    private static final VoxelShape CRYSTAL_COL_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape CRYSTAL_T2_TOP_SHAPE = Block.box(2, 0, 2, 14, 7, 14);
    private static final VoxelShape CRYSTAL_T4_TOP_SHAPE = Block.box(2, 0, 2, 14, 14, 14);
    private static final VoxelShape PILLAR_COL_SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    public VoxelShape getDummyShape(BlockPos dummyPos) {
        int dx = Math.abs(dummyPos.getX() - worldPosition.getX());
        int dy = dummyPos.getY() - worldPosition.getY();
        int dz = Math.abs(dummyPos.getZ() - worldPosition.getZ());
        if (dy == -1) return Shapes.block();
        if (dx == 1 && dz == 1) return PILLAR_COL_SHAPE;
        if (dx == 0 && dz == 0 && dy >= 1) {
            if (tier == 2 && dy == 1) return CRYSTAL_T2_TOP_SHAPE;
            if (tier == 4 && dy == 3) return CRYSTAL_T4_TOP_SHAPE;
            return CRYSTAL_COL_SHAPE;
        }
        return PILLAR_COL_SHAPE;
    }

    public void handleAction(ServerPlayer player, int actionId) {
        if (!isOwnerOrAlly(player.getUUID()) && !player.isCreative()) return;
        switch (actionId) {
            case 0 -> { // Toggle shield
                if (isDestroyed()) {
                    player.displayClientMessage(Component.literal("§4Ядро УНИЧТОЖЕНО! Требуется Реконструктор Ядра."), true);
                } else if (isBroken()) {
                    player.displayClientMessage(Component.literal("§cЯдро сломано! Требуется ремонт."), true);
                } else if (postAbortCooldownTicks > 0) {
                    player.displayClientMessage(Component.literal("§4Щит заблокирован после отмены самоликвидации: §e" + ((postAbortCooldownTicks + 19) / 20) + "с"), true);
                } else if (overheatCooldownTicks > 0) {
                    player.displayClientMessage(Component.literal("§cЩит охлаждается: " + ((overheatCooldownTicks + 19) / 20) + "с"), true);
                } else if (toggleCooldownTicks > 0) {
                    player.displayClientMessage(Component.literal("§eПодождите " + ((toggleCooldownTicks + 19) / 20) + "с перед переключением."), true);
                } else if (!shieldActive) {
                    manualDisabled = false;
                    shieldActive = true;
                    toggleCooldownTicks = getManualToggleCooldownTicks();
                    if (shieldHp <= 0) shieldHp = getMaxShieldHp() * 0.10F;
                    float hv = BaseNexusConfig.SHIELD_HUM_VOLUME.get().floatValue();
                    if (hv > 0.01F && level != null) {
                        level.playSound(null, worldPosition, BaseNexusMod.SHIELD_HUM_SOUND.get(), SoundSource.BLOCKS, 0.65F * hv, 1.0F);
                    }
                    if (level instanceof ServerLevel sl) expelNonAllies(sl);
                } else {
                    manualDisabled = true;
                    shieldActive = false;
                    toggleCooldownTicks = getManualToggleCooldownTicks();
                }
            }
            case 1 -> setShieldShapeMode(0);
            case 2 -> setShieldShapeMode(1);
            case 3 -> setShieldShapeMode(2);
            case 4 -> {
                if (hasInstalledModule(ModuleType.STEALTH)) {
                    toggleModule(ModuleType.STEALTH, player);
                    return;
                }
                player.displayClientMessage(Component.literal("§eУстановите модуль Стелс-поля (STEALTH) в слот Ядра."), true);
            }
            case 5 -> {
                toggleModule(ModuleType.OVERDRIVE, player);
                return;
            }
            case 6 -> {
                strictWall = !strictWall;
                player.displayClientMessage(Component.literal(strictWall
                        ? "§b[Стена щита] §eСтрогий режим: вход только через Ворота щита!"
                        : "§b[Стена щита] §aОбычный режим: союзники проходят свободно."), true);
            }
            case 7 -> {
                miniDomeActive = !miniDomeActive;
                player.displayClientMessage(Component.literal(miniDomeActive
                        ? "§b[Аварийный мини-купол] §aВКЛ"
                        : "§b[Аварийный мини-купол] §cВЫКЛ"), true);
            }
            case 15 -> { // Emergency Repair (FE-powered rapid core hull repair)
                if (isDestroyed()) {
                    player.displayClientMessage(Component.literal("§4Ядро УНИЧТОЖЕНО! Аварийный ремонт невозможен — нужен Реконструктор Ядра."), true);
                    return;
                }
                if (!isBroken() && coreHp >= getMaxCoreHp() && !overloaded) {
                    player.displayClientMessage(Component.literal("§aЦелостность Ядра уже 100%."), true);
                    return;
                }
                if (energyStored < EMERGENCY_REPAIR_FE_PER_TICK * 5) {
                    player.displayClientMessage(Component.literal("§cНедостаточно энергии FE для аварийного ремонта (нужно ≥" + (EMERGENCY_REPAIR_FE_PER_TICK * 5) + " FE)!"), true);
                    return;
                }
                emergencyRepairTicks = EMERGENCY_REPAIR_DURATION;
                if (level instanceof ServerLevel sl) {
                    sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.9F, 1.3F);
                }
                player.displayClientMessage(Component.literal("§b[Аварийный ремонт] §aЗапущен на 10с (-150 FE/тик, +3.5 HP/тик)."), true);
            }
        }
        markDirtyAndSync();
    }

    public void damageCoreOrShield(float amount, @Nullable Entity attacker, boolean isExplosion) {
        if (selfDestruct.isActive()) return; // Core is completely invulnerable while self-destruct countdown plays
        if (isInoperable() || amount <= 0 || !(level instanceof ServerLevel sl)) return;

        if (isShieldActive() && shieldHp > 0) {
            // Thorns module retaliation on shield hit
            if (hasModule(ModuleType.THORNS) && attacker instanceof LivingEntity le && !isEntityAlly(le)) {
                float thornsDmg = 6.0F + tier * 2.0F;
                le.hurt(sl.damageSources().magic(), thornsDmg);
                Vec3 push = le.position().subtract(Vec3.atCenterOf(worldPosition));
                double dist = push.length();
                Vec3 dir = dist > 1e-4 ? push.scale(1.0D / dist) : new Vec3(1, 0, 0);
                le.setDeltaMovement(dir.x * 0.9D, 0.35D, dir.z * 0.9D);
                le.hurtMarked = true;
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        le.getX(), le.getY() + le.getBbHeight() * 0.5D, le.getZ(),
                        10, 0.3, 0.4, 0.3, 0.08);
            }

            float effectiveDmg = siegeMode ? amount * 0.65F : amount;
            if (sarcophagusActive) {
                effectiveDmg *= 0.50F;
            }
            shieldHp -= effectiveDmg;
            if (!isPrologueSiteCore(sl) && shieldHp > 0.0F && shieldHp < getMaxShieldHp() * 0.25F
                    && sl.getGameTime() - lastDiagShieldLowTick >= 1200L) {
                lastDiagShieldLowTick = sl.getGameTime();
                SelfDestructSequence.broadcastVoice(sl, worldPosition, 128.0D, "basenexus.sd.voice.diag_shield_low");
            }
            if (shieldHp <= 0) {
                shieldHp = 0;
                shieldActive = false;
                SelfDestructSequence.broadcastShieldBreach(sl, worldPosition, (float) getShieldRadius(), getPaintColor(), false);
                if (!isPrologueSiteCore(sl)) {
                    SelfDestructSequence.broadcastVoice(sl, worldPosition, 128.0D, "basenexus.sd.voice.shield_collapse");
                    if (hasModule(ModuleType.BACKUP_CHARGE)) {
                        backupChargeTicks = BACKUP_CHARGE_DURATION;
                        notifyAllies(sl, Component.literal("§e[Резервный конденсатор] §fЩит пробит! Питание Ворот и турелей продлено на 30с."));
                    }
                }
                float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
                if (sfx > 0.01F) {
                    sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.3F * sfx, 1.0F);
                }
            }
        } else {
            if (invulnerableTicks > 0) return;
            float incoming = postAbortCooldownTicks > 0 ? amount * 2.5F : amount;
            coreHp -= incoming;
            if (!isPrologueSiteCore(sl) && coreHp > 0.0F && coreHp < getMaxCoreHp() * 0.35F
                    && sl.getGameTime() - lastDiagCrystalCritTick >= 1200L) {
                lastDiagCrystalCritTick = sl.getGameTime();
                SelfDestructSequence.broadcastVoice(sl, worldPosition, 128.0D, "basenexus.sd.voice.diag_crystal_critical");
            }

            // Emergency Protocol module trigger (< 15% Core HP)
            if (coreHp > 0 && coreHp < getMaxCoreHp() * 0.15F && hasModule(ModuleType.EMERGENCY)) {
                triggerEmergencyProtocol(sl);
            }

            // Stage 4: Orpheus Emergency Drop Pod (1x per core life, tier >= 1, <= 12% HP)
            if (tier >= 1 && !orpheusDropped && coreHp > 0.0F && coreHp <= getMaxCoreHp() * 0.12F) {
                triggerOrpheusDropPod(sl);
            }

            // Auto-Destruct module trigger (shield down & 0 < HP < 1%, disabled on T0 or during post-abort cooldown)
            if (tier > 0 && postAbortCooldownTicks <= 0
                    && coreHp > 0 && coreHp < getMaxCoreHp() * 0.01F
                    && hasModule(ModuleType.AUTO_DESTRUCT) && !selfDestruct.isActive()) {
                selfDestruct.triggerAutoDestruct(sl, worldPosition);
            }

            if (coreHp <= 0) {
                coreHp = 0;
                coreState = CoreState.BROKEN;
                shieldActive = false;
                float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
                if (sfx > 0.01F) {
                    sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.8F * sfx, 0.7F);
                }
                notifyAllies(sl, Component.literal("§c[КРИТИЧНО] Ядро Базы сломано (BROKEN)! Требуется ремкомплект или Аварийный ремонт."));
            }
        }
        if (!isPrologueSiteCore(sl) && amount >= 2.0F && (!isCircuitEnabled(PowerCircuit.DEFENSE) || energyStored < 200)
                && !isInoperable() && sl.getGameTime() - lastDiagTurretsOfflineTick >= 1200L) {
            lastDiagTurretsOfflineTick = sl.getGameTime();
            SelfDestructSequence.broadcastVoice(sl, worldPosition, 128.0D, "basenexus.sd.voice.diag_turrets_offline");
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

    private void triggerOrpheusDropPod(ServerLevel sl) {
        BlockPos dropPos = findOrpheusDropPos(sl);
        if (dropPos == null) return;

        orpheusDropped = true;
        sl.setBlock(dropPos, BaseNexusMod.ORBITAL_SUPPLY_POD_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);

        double px = dropPos.getX() + 0.5D;
        double py = dropPos.getY() + 0.5D;
        double pz = dropPos.getZ() + 0.5D;

        sl.playSound(null, dropPos, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 1.8F, 0.75F);
        sl.playSound(null, dropPos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.6F, 1.2F);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.2F, 0.85F);

        for (int y = 0; y <= 24; y += 2) {
            sl.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, px, py + y, pz, 2, 0.2D, 0.4D, 0.2D, 0.02D);
            sl.sendParticles(ParticleTypes.FIREWORK, px, py + y, pz, 3, 0.25D, 0.3D, 0.25D, 0.05D);
        }
        sl.sendParticles(ParticleTypes.CLOUD, px, py + 0.5D, pz, 28, 1.1D, 0.35D, 1.1D, 0.08D);
        sl.sendParticles(ParticleTypes.FIREWORK, px, py + 1.2D, pz, 30, 0.8D, 0.8D, 0.8D, 0.16D);

        notifyAllies(sl, Component.literal(
                "§b[ОРФЕЙ] §eАварийная спасательная капсула сброшена! Координаты: §f"
                        + dropPos.getX() + ", " + dropPos.getY() + ", " + dropPos.getZ() + " §7(заберите припасы!)"));
    }

    @Nullable
    private BlockPos findOrpheusDropPos(ServerLevel sl) {
        for (int i = 0; i < 24; i++) {
            double angle = sl.random.nextDouble() * Math.PI * 2.0D;
            double dist = 12.0D + sl.random.nextDouble() * 10.0D;
            int tx = worldPosition.getX() + (int) Math.round(Math.cos(angle) * dist);
            int tz = worldPosition.getZ() + (int) Math.round(Math.sin(angle) * dist);
            BlockPos pos = checkOrpheusCandidate(sl, tx, tz, true);
            if (pos != null) return pos;
        }
        int[] radii = {16, 12, 20};
        for (int r : radii) {
            for (int deg = 0; deg < 360; deg += 45) {
                double rad = Math.toRadians(deg);
                int tx = worldPosition.getX() + (int) Math.round(Math.cos(rad) * r);
                int tz = worldPosition.getZ() + (int) Math.round(Math.sin(rad) * r);
                BlockPos pos = checkOrpheusCandidate(sl, tx, tz, false);
                if (pos != null) return pos;
            }
        }
        return null;
    }

    @Nullable
    private BlockPos checkOrpheusCandidate(ServerLevel sl, int tx, int tz, boolean strict) {
        if (!sl.hasChunk(tx >> 4, tz >> 4)) return null;
        int dx = tx - worldPosition.getX();
        int dz = tz - worldPosition.getZ();
        int distSq = dx * dx + dz * dz;
        if (distSq < 12 * 12 || distSq > 22 * 22) return null;

        int ty = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
        BlockPos candidate = new BlockPos(tx, ty, tz);
        if (sl.isOutsideBuildHeight(candidate) || sl.isOutsideBuildHeight(candidate.below())) return null;

        BlockState atPos = sl.getBlockState(candidate);
        if (!atPos.isAir() && !atPos.canBeReplaced()) return null;
        if (!atPos.getFluidState().isEmpty()) return null;

        if (strict) {
            BlockPos ground = candidate.below();
            BlockState below = sl.getBlockState(ground);
            if (!below.getFluidState().isEmpty() || !below.blocksMotion()) return null;
            if (below.is(Blocks.MAGMA_BLOCK) || below.is(Blocks.CACTUS) || below.is(Blocks.FIRE)) return null;
        }
        return candidate;
    }

    private void notifyAllies(ServerLevel sl, Component msg) {
        if (isPrologueSiteCore(sl)) return;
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
        if (e instanceof com.basenexus.entity.NexusDroneEntity) return true;
        if (e instanceof Player p) return isOwnerOrAlly(p.getUUID());
        return ModIntegrations.isFriendlyTurret(e, this);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, BaseCoreBlockEntity core) {
        if (!(level instanceof ServerLevel sl)) return;
        core.selfDestruct.tickMeltdown(sl, pos);
        if (core.isBreachedRuin()) {
            if (sl.getGameTime() % 10L == 0L) {
                double cx = pos.getX() + 0.5D;
                double cy = pos.getY() + 1.8D;
                double cz = pos.getZ() + 0.5D;
                sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy, cz, 2, 1.2, 0.8, 1.2, 0.02);
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx + 1.0D, cy, cz, 3, 1.4, 1.2, 1.4, 0.01);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx - 1.0D, cy - 0.5D, cz, 2, 1.0, 0.6, 1.0, 0.05);
            }
            return;
        }
        if (core.isDestroyed()) return;

        boolean syncNeeded = false;

        if (core.microBreachTicks > 0) {
            core.microBreachTicks--;
            if (core.microBreachTicks == 0) {
                syncNeeded = true;
            }
        }

        if (core.postAbortReportDelayTicks > 0) {
            core.postAbortReportDelayTicks--;
            if (core.postAbortReportDelayTicks == 0) {
                SelfDestructSequence.broadcastVoice(sl, pos, 180.0D, "basenexus.sd.voice.abort_damage_report");
            }
        }
        if (core.postAbortCooldownTicks > 0) {
            core.postAbortCooldownTicks--;
            if (core.postAbortCooldownTicks % 20 == 0) {
                syncNeeded = true;
                double cx = pos.getX() + 0.5D;
                double cy = pos.getY() + 1.2D;
                double cz = pos.getZ() + 0.5D;
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(14.0D))) {
                    com.basenexus.compat.ColdSweatCompat.applyOverheatWave(sp, 0.35F);
                }
                sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, 4, 0.9, 1.0, 0.9, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 5, 1.0, 1.0, 1.0, 0.06);
            }
        } else if (core.stabilizerDamage > 0.1F && sl.getGameTime() % 20L == 0L) {
            sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, pos.getY() + 1.2D, pos.getZ() + 0.5D, 3, 0.8, 0.9, 0.8, 0.02);
        }

        // Sync stealth flag from STEALTH module
        boolean shouldStealth = core.hasModule(ModuleType.STEALTH);
        if (core.stealthActive != shouldStealth) {
            core.stealthActive = shouldStealth;
            syncNeeded = true;
        }

        // Auto-trigger Emergency Repair via NANOREPAIR module (< 85% HP & not DESTROYED)
        if (core.emergencyRepairTicks <= 0
                && core.hasModule(ModuleType.NANOREPAIR)
                && core.coreHp < core.getMaxCoreHp() * 0.85F
                && core.energyStored >= EMERGENCY_REPAIR_FE_PER_TICK * 10) {
            core.emergencyRepairTicks = EMERGENCY_REPAIR_DURATION;
            syncNeeded = true;
        }

        // Active Emergency Repair / Nano-Repair tick (works on both OPERATIONAL and BROKEN cores)
        if (core.emergencyRepairTicks > 0) {
            if (!core.isBroken() && core.coreHp >= core.getMaxCoreHp() && !core.overloaded && core.stabilizerDamage <= 0.0F) {
                core.emergencyRepairTicks = 0;
                syncNeeded = true;
            } else if (core.energyStored >= EMERGENCY_REPAIR_FE_PER_TICK) {
                core.energyStored -= EMERGENCY_REPAIR_FE_PER_TICK;
                boolean wasBroken = core.isBroken();
                core.coreHp = Math.min(core.getMaxCoreHp(), core.coreHp + EMERGENCY_REPAIR_HP_PER_TICK);
                if (core.coreHp >= core.getMaxCoreHp()) {
                    core.orpheusDropped = false;
                }
                if (core.stabilizerDamage > 0.0F) {
                    core.stabilizerDamage = Math.max(0.0F, core.stabilizerDamage - 0.002F);
                }
                if (core.stabilizerDamage <= 0.0F) {
                    core.overloaded = false;
                }
                if (wasBroken && core.coreHp > 0.0F) {
                    core.coreState = CoreState.OPERATIONAL;
                    sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.1F, 1.2F);
                    syncNeeded = true;
                }
                core.emergencyRepairTicks--;
                if (sl.getGameTime() % 4L == 0L) {
                    double cx = pos.getX() + 0.5D;
                    double cy = pos.getY() + 1.0D;
                    double cz = pos.getZ() + 0.5D;
                    sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, cx, cy, cz, 4, 0.7, 0.8, 0.7, 0.04);
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 5, 0.7, 0.8, 0.7, 0.06);
                }
                if (core.emergencyRepairTicks % 10 == 0) syncNeeded = true;
            } else {
                core.emergencyRepairTicks = 0;
                syncNeeded = true;
            }
        }

        if (core.isBroken()) {
            if (syncNeeded) core.markDirtyAndSync();
            return;
        }

        core.selfDestruct.tick(sl, pos, core);
        if (core.isDestroyed()) return;

        core.droneBuildQueue.tick(sl, pos);
        if (core.energyStored > 0) {
            core.hadPowerOnce = true;
        }
        if (core.breakerWindowTicks > 0) {
            core.breakerWindowTicks--;
            if (core.breakerWindowTicks == 0) {
                core.breaker1Flipped = false;
                core.breaker2Flipped = false;
                core.breaker1Player = null;
                syncNeeded = true;
            } else if (core.breakerWindowTicks % 20 == 0) {
                syncNeeded = true;
            }
        }
        if (core.soloRestartTicks > 0) {
            core.soloRestartTicks--;
            if (core.soloRestartTicks == 0) {
                core.completeBlackoutReset(sl, null, false);
                syncNeeded = true;
            } else {
                if (core.soloRestartTicks % 10 == 0) {
                    float progress = 1.0F - (core.soloRestartTicks / 100.0F);
                    float pitch = 0.7F + progress * 0.9F;
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                            pos.getX() + 0.5D, pos.getY() + 0.7D, pos.getZ() + 0.5D,
                            10, 0.45D, 0.45D, 0.45D, 0.06D);
                    sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.65F, pitch);
                }
                if (core.soloRestartTicks % 20 == 0) {
                    syncNeeded = true;
                }
            }
        }
        if (!core.isPrologueSiteCore(sl) && core.hadPowerOnce && !core.blackoutActive && !core.isInoperable() && core.energyStored <= 0 && (core.shieldActive || core.overloaded)) {
            core.triggerBlackout(sl);
            syncNeeded = true;
        }

        if (!core.droneBuildQueue.isEmpty() && core.isCircuitEnabled(PowerCircuit.INDUSTRY) && sl.getGameTime() % 20L == 0L) {
            core.spawnBuilderDrones(sl, 1);
        }

        // Direct coolant fluid intake via PORT_COOLANT dummy pipe connections
        if (sl.getGameTime() % 10L == 0L && core.isGeneratingHeat() && core.coolantTank.getFluidAmount() >= 25) {
            FluidStack drained = core.coolantTank.drain(25, IFluidHandler.FluidAction.EXECUTE);
            if (!drained.isEmpty()) {
                boolean isSpecialCoolant = !drained.getFluid().isSame(net.minecraft.world.level.material.Fluids.WATER);
                core.applyActiveCooling(isSpecialCoolant ? 1.8F : 0.9F, isSpecialCoolant ? 6 : 3);
                syncNeeded = true;
            }
        }

        if (core.toggleCooldownTicks > 0) {
            core.toggleCooldownTicks--;
            if (core.toggleCooldownTicks % 20 == 0) syncNeeded = true;
        }
        if (core.bioPurgeCooldownTicks > 0) {
            int vivBonus = SporeVivariumBlockEntity.getBioDataBonusLevel(sl, pos, 24.0D);
            core.bioPurgeCooldownTicks = Math.max(0, core.bioPurgeCooldownTicks - (vivBonus > 0 ? 2 : 1));
        }
        if (sl.getGameTime() % 20L == 0L && core.isShieldActive() && core.shieldHp < core.getMaxShieldHp()) {
            int vivBonus = SporeVivariumBlockEntity.getBioDataBonusLevel(sl, pos, 24.0D);
            if (vivBonus > 0) {
                core.shieldHp = Math.min(core.getMaxShieldHp(), core.shieldHp + (vivBonus >= 2 ? 0.6F : 0.3F) * core.getPowerMultiplier());
            }
        }
        if (core.invulnerableTicks > 0) {
            core.invulnerableTicks--;
        }
        if (core.backupChargeTicks > 0) {
            core.backupChargeTicks--;
            if (core.backupChargeTicks % 20 == 0) {
                if (core.isCircuitEnabled(PowerCircuit.DEFENSE)) {
                    core.powerNearbyTurrets(sl);
                }
                syncNeeded = true;
            }
        }

        // Overheat cooldown timer (15s = 300 ticks)
        if (core.overheatCooldownTicks > 0) {
            core.overheatCooldownTicks--;
            core.overheatProgress = (core.overheatCooldownTicks / (float) getOverheatCooldownDuration()) * 100.0F;
            if (core.overheatCooldownTicks == 0) {
                core.overheatProgress = 0.0F;
                if (!core.manualDisabled && core.shieldHp > 0.0F) {
                    core.shieldActive = true;
                }
            }
            if (core.overheatCooldownTicks % 20 == 0) syncNeeded = true;
        }

        int upkeep = core.getUpkeepFePerTick();

        // Clamp shieldHp if max shield dropped (e.g. STEALTH enabled or SHIELD_CAP removed)
        float maxShield = core.getMaxShieldHp();
        if (core.shieldHp > maxShield) {
            core.shieldHp = maxShield;
        }

        // Autonomous activation when energy is available (especially important on blind T0)
        if (!core.blackoutActive && core.isCircuitEnabled(PowerCircuit.SHIELD) && !core.manualDisabled && core.overheatCooldownTicks <= 0 && core.postAbortCooldownTicks <= 0 && !core.shieldActive && core.energyStored >= upkeep * 20) {
            if (core.shieldHp <= 0.0F) {
                core.shieldHp = maxShield * 0.15F;
            }
            core.shieldActive = true;
            syncNeeded = true;
        }

        // Active shield upkeep, regen, overdrive & energy deficit discharge
        if (core.isShieldActive()) {
            if (core.energyStored >= upkeep) {
                core.energyStored -= upkeep;
                boolean overdriveSiege = core.isOverdriveSiege();
                boolean hasCryo = core.hasModule(ModuleType.CRYO);

                if (core.shieldHp < maxShield) {
                    float regenPerSec = TIER_REGEN_PER_SEC[Math.min(core.tier, MAX_TIER)];
                    if (overdriveSiege) regenPerSec *= 1.80F;
                    else if (core.siegeMode) regenPerSec *= 0.50F;
                    if (core.silentRunningActive) regenPerSec *= 0.80F;
                    if (core.overloaded) regenPerSec *= 0.50F;
                    if (core.emergencyRepairTicks > 0) regenPerSec *= 0.80F;
                    int shieldCapCnt = core.countModule(ModuleType.SHIELD_CAP);
                    if (shieldCapCnt > 0) regenPerSec *= (float) Math.pow(0.85D, shieldCapCnt);
                    int energyOptCnt = core.countModule(ModuleType.ENERGY_OPT);
                    if (energyOptCnt > 0) regenPerSec *= (float) Math.pow(0.90D, energyOptCnt);
                    regenPerSec *= core.getPowerMultiplier();
                    core.shieldHp = Math.min(maxShield, core.shieldHp + regenPerSec / 20.0F);
                }

                // Overdrive Siege & Sarcophagus heat accumulation (Siege alone generates NO overheat)
                boolean hasHeatSource = overdriveSiege || core.sarcophagusActive;
                if (hasHeatSource) {
                    float heatPerTick = 0.0F;
                    if (overdriveSiege) {
                        heatPerTick += hasCryo ? 0.075F : 0.15F; // Cryo halves overdrive heat buildup
                    }
                    if (core.sarcophagusActive) {
                        boolean activelyCooled = (sl.getGameTime() - core.lastActiveCoolingTick) <= 10L;
                        heatPerTick += activelyCooled ? 0.08F : 0.35F;
                        if (!activelyCooled && sl.getGameTime() % 20L == 0L) {
                            for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(16.0D))) {
                                com.basenexus.compat.ColdSweatCompat.applyOverheatWave(sp, 0.35F);
                            }
                            sl.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.4, pos.getZ() + 0.5, 4, 0.6, 0.5, 0.6, 0.02);
                        }
                    }
                    core.overheatProgress = Math.min(100.0F, core.overheatProgress + heatPerTick);
                    if (sl.getGameTime() % 20L == 0L) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 1.6, pos.getZ() + 0.5, 4, 0.4, 0.4, 0.4, 0.03);
                    }
                    if (core.overheatProgress >= 100.0F) {
                        core.overheatCooldownTicks = getOverheatCooldownDuration();
                        core.shieldActive = false;
                        boolean wasSarcophagus = core.sarcophagusActive;
                        core.sarcophagusActive = false;
                        sl.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 24, 0.8, 0.8, 0.8, 0.04);
                        float sv = BaseNexusConfig.SHIELD_HUM_VOLUME.get().floatValue();
                        if (sv > 0.01F) sl.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.BLOCKS, 0.85F * sv, 1.0F);
                        if (!core.isPrologueSiteCore(sl)) {
                            SelfDestructSequence.broadcastVoice(sl, pos, 128.0D, "basenexus.sd.voice.overload_warning");
                        }
                        core.notifyAllies(sl, Component.literal(wasSarcophagus
                                ? "§4[Саркофаг] Перегрев 100%! Аварийный сброс изоляции, щит отключён на 15с!"
                                : "§c[Овердрайв] Перегрев 100%! Щит отключён на 15с для охлаждения."));
                        syncNeeded = true;
                    }
                } else if (core.overheatProgress > 0.0F) {
                    core.overheatProgress = Math.max(0.0F, core.overheatProgress - 0.15F);
                }
            } else {
                // Energy deficit: stop regen & slowly discharge shield
                float drain = Math.max(0.1F, maxShield * 0.00025F);
                core.shieldHp = Math.max(0.0F, core.shieldHp - drain);
                if (core.shieldHp <= 0.0F) {
                    core.shieldActive = false;
                    syncNeeded = true;
                }
            }
        } else if (core.overheatCooldownTicks <= 0 && core.overheatProgress > 0.0F) {
            core.overheatProgress = Math.max(0.0F, core.overheatProgress - 0.15F);
        }

        // Timed Core Upgrade progression ("Clash of Clans" style)
        if (core.upgradingToTier > 0 && !core.isInoperable()) {
            int upgradeFe = Math.max(10, TIER_FE_UPKEEP[Math.min(core.tier, MAX_TIER)] / 2);
            if (core.upgradeCreativePreview || core.energyStored >= upgradeFe) {
                if (!core.upgradeCreativePreview) {
                    core.energyStored -= upgradeFe;
                }
                core.upgradeTicksRemaining--;
                if (sl.getGameTime() % 4L == 0L) {
                    if (core.tier == 0) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, 4, 0.45, 0.35, 0.45, 0.06);
                    } else {
                        for (int sx : new int[]{-1, 1}) {
                            for (int sz : new int[]{-1, 1}) {
                                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5 + sx, pos.getY() + 1.1, pos.getZ() + 0.5 + sz, 2, 0.15, 0.25, 0.15, 0.05);
                                sl.sendParticles(ParticleTypes.CRIT, pos.getX() + 0.5 + sx, pos.getY() + 0.9, pos.getZ() + 0.5 + sz, 1, 0.12, 0.15, 0.12, 0.02);
                            }
                        }
                    }
                }
                if (sl.getGameTime() % 20L == 0L) {
                    sl.playSound(null, pos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.25F, 1.35F);
                    int pct = core.getUpgradeProgressPct();
                    int sec = (core.upgradeTicksRemaining + 19) / 20;
                    String timeStr = String.format("%02d:%02d", sec / 60, sec % 60);
                    Component bar = Component.literal("§bУлучшение до T" + core.upgradingToTier + ": §e" + pct + "% §7[" + timeStr + "]");
                    for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(24.0D))) {
                        if (core.isOwnerOrAlly(sp.getUUID())) {
                            sp.displayClientMessage(bar, true);
                        }
                    }
                    syncNeeded = true;
                }
                if (core.upgradeTicksRemaining <= 0) {
                    core.completeTierUpgrade(sl, core.upgradingToTier, null);
                    syncNeeded = true;
                }
            } else if (sl.getGameTime() % 40L == 0L) {
                Component paused = Component.literal("§cУлучшение до T" + core.upgradingToTier + " приостановлено: нехватка FE!");
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(24.0D))) {
                    if (core.isOwnerOrAlly(sp.getUUID())) {
                        sp.displayClientMessage(paused, true);
                    }
                }
            }
        }

        // WIRELESS_CHARGE module: every 10 ticks, charge ally players' FE items inside dome
        if (sl.getGameTime() % 10L == 0L && core.isShieldActive() && core.hasModule(ModuleType.WIRELESS_CHARGE)) {
            int wirelessCnt = core.countModule(ModuleType.WIRELESS_CHARGE);
            int reserve = upkeep * 40;
            if (core.energyStored > reserve) {
                double r = core.getShieldRadius();
                AABB domeBox = new AABB(pos).inflate(r);
                int maxPerItem = Math.max(1, Math.round(2000 * wirelessCnt * core.getPowerMultiplier()));
                for (Player p : sl.getEntitiesOfClass(Player.class, domeBox)) {
                    if (!core.isOwnerOrAlly(p.getUUID())) continue;
                    if (!ShieldShapeHelper.isInside(core, p.position())) continue;
                    boolean chargedAny = false;
                    for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                        if (core.energyStored <= reserve) break;
                        ItemStack st = p.getInventory().getItem(i);
                        if (st.isEmpty()) continue;
                        IEnergyStorage itemEnergy = st.getCapability(Capabilities.EnergyStorage.ITEM);
                        if (itemEnergy != null && itemEnergy.canReceive()) {
                            int avail = Math.min(maxPerItem, core.energyStored - reserve);
                            int acc = itemEnergy.receiveEnergy(avail, false);
                            if (acc > 0) {
                                core.energyStored -= acc;
                                chargedAny = true;
                            }
                        }
                    }
                    if (chargedAny && sl.getGameTime() % 30L == 0L) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.0D, p.getZ(), 4, 0.35, 0.5, 0.35, 0.02);
                    }
                }
            }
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
                            sl.setBlock(mp, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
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
            if (!core.isInoperable()) {
                Vec3 center = Vec3.atCenterOf(pos);
                double aggroRange = core.tier <= 1 ? r + 5.0D : r + 18.0D;
                AABB aggroBox = new AABB(pos).inflate(aggroRange);
                int alerted = 0;
                double strikeRange = core.isShieldActive() ? (r + 1.5D) : 2.5D;
                for (Mob mob : sl.getEntitiesOfClass(Mob.class, aggroBox)) {
                    if (mob instanceof Slime) continue;
                    if (!(mob instanceof Monster || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob))) continue;
                    double dist = mob.position().distanceTo(center);
                    if (core.tier <= 1) {
                        if (dist <= r + 5.0D && sl.random.nextFloat() < 0.15F) {
                            mob.getNavigation().moveTo(center.x, center.y, center.z, 1.0D);
                            if (dist <= strikeRange) {
                                core.damageCoreOrShield(1.5F, mob, false);
                                if (alerted == 0 && sl.getGameTime() % 100L == 0L) {
                                    core.notifyAllies(sl, Component.literal("§e[ТРЕВОГА] §fМоб приближается и атакует слабое Ядро T" + core.tier + "!"));
                                    alerted++;
                                }
                            }
                        }
                    } else {
                        mob.getNavigation().moveTo(center.x, center.y, center.z, 1.15D);
                        if (dist <= strikeRange && sl.random.nextFloat() < 0.45F) {
                            float siegeDmg = 2.0F + core.tier * 1.2F;
                            core.damageCoreOrShield(siegeDmg, mob, false);
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.getX(), mob.getY() + 0.8D, mob.getZ(), 4, 0.2, 0.2, 0.2, 0.04);
                        }
                    }
                }
            }

            // Climate module: Cold Sweat temperature stabilization for FE cost
            if (core.hasModule(ModuleType.CLIMATE) && core.isShieldActive() && core.isCircuitEnabled(PowerCircuit.CLIMATE)) {
                for (Player p : sl.getEntitiesOfClass(Player.class, area)) {
                    if (core.isOwnerOrAlly(p.getUUID()) && core.energyStored >= 300) {
                        core.energyStored -= 300;
                        stabilizeColdSweat(p);
                    }
                }
            }

            syncNeeded = true;
        }

        // Push surplus FE into adjacent cables and external FE consumers (every 4 ticks)
        if (core.isCircuitEnabled(PowerCircuit.INDUSTRY) && sl.getGameTime() % 4L == 0L && core.energyStored > upkeep * 10) {
            core.pushEnergyToAdjacent(sl, upkeep * 10);
        }

        if (syncNeeded) core.markDirtyAndSync();
    }

    private void pushEnergyToAdjacent(ServerLevel sl, int reserve) {
        if (energyStored <= reserve) return;
        Set<BlockPos> selfSet = new HashSet<>(dummyPositions);
        selfSet.add(worldPosition);
        Set<BlockPos> visitedNeighbors = new HashSet<>();

        for (BlockPos origin : selfSet) {
            for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                BlockPos adj = origin.relative(dir);
                if (selfSet.contains(adj) || !visitedNeighbors.add(adj) || !sl.isLoaded(adj)) continue;
                BlockEntity adjBe = sl.getBlockEntity(adj);
                if (adjBe instanceof EnergyCollectorBlockEntity
                        || adjBe instanceof RelicGeneratorBlockEntity
                        || adjBe != null && adjBe.getClass().getName().contains("CreateKineticInput")) {
                    continue;
                }
                IEnergyStorage ext = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
                if (ext == null || !ext.canReceive()) continue;
                if (adjBe instanceof EnergyCableBlockEntity && ext.getEnergyStored() >= ext.getMaxEnergyStored() / 2) {
                    continue;
                }
                int maxPush = Math.min(10_000, energyStored - reserve);
                if (maxPush <= 0) return;
                int accepted = ext.receiveEnergy(maxPush, false);
                if (accepted > 0) {
                    energyStored -= accepted;
                    setChanged();
                }
            }
        }
    }

    private final List<BlockPos> cachedTurretPositions = new ArrayList<>();
    private long lastTurretScanTick = -200L;

    private void powerNearbyTurrets(ServerLevel sl) {
        long now = sl.getGameTime();
        if (now - lastTurretScanTick >= 200L) {
            lastTurretScanTick = now;
            cachedTurretPositions.clear();
            double r = Math.min(36.0D, getShieldRadius() + 4.0D);
            double rSq = r * r;
            int minCx = (worldPosition.getX() - (int) Math.ceil(r)) >> 4;
            int maxCx = (worldPosition.getX() + (int) Math.ceil(r)) >> 4;
            int minCz = (worldPosition.getZ() - (int) Math.ceil(r)) >> 4;
            int maxCz = (worldPosition.getZ() + (int) Math.ceil(r)) >> 4;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    if (!sl.hasChunk(cx, cz)) continue;
                    net.minecraft.world.level.chunk.LevelChunk chunk = sl.getChunk(cx, cz);
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        if (be.isRemoved()) continue;
                        BlockPos bp = be.getBlockPos();
                        if (bp.equals(worldPosition)) continue;
                        if (Math.abs(bp.getY() - worldPosition.getY()) > 8) continue;
                        if (bp.distSqr(worldPosition) > rSq) continue;
                        if (be.getClass().getName().toLowerCase().contains("turret")) {
                            cachedTurretPositions.add(bp.immutable());
                        }
                    }
                }
            }
        }
        for (BlockPos bp : cachedTurretPositions) {
            if (!sl.isLoaded(bp)) continue;
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, bp, null);
            if (es != null && es.canReceive()) {
                es.receiveEnergy(isOverdriveSiege() ? 1400 : 1000, false);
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
        tag.putString("CoreState", coreState.name());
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
        tag.putInt("EmergencyRepairTicks", emergencyRepairTicks);
        tag.putBoolean("Overloaded", overloaded);
        tag.putInt("PostAbortCD", postAbortCooldownTicks);
        tag.putFloat("StabilizerDmg", stabilizerDamage);
        tag.putInt("PostAbortReportDelay", postAbortReportDelayTicks);
        tag.putBoolean("StrictWall", strictWall);
        tag.putBoolean("StealthActive", stealthActive);
        tag.putBoolean("SilentRunningActive", silentRunningActive);
        tag.putBoolean("SarcophagusActive", sarcophagusActive);
        tag.putBoolean("MiniDomeActive", miniDomeActive);
        tag.putBoolean("SiegeMode", siegeMode);
        tag.putInt("UpgradingToTier", upgradingToTier);
        tag.putInt("UpgradeTicksRem", upgradeTicksRemaining);
        tag.putInt("UpgradeTotalTicks", upgradeTotalTicks);
        tag.putBoolean("UpgradeCreativePreview", upgradeCreativePreview);
        tag.putInt("BioPurgeCD", bioPurgeCooldownTicks);
        tag.putInt("ModuleMask", moduleEnabledMask);
        tag.putBoolean("ModuleMaskV2", true);
        tag.putInt("ShieldColor", shieldColorRgb);
        tag.putInt("ShieldShape", shieldShapeMode);
        tag.putInt("CircuitMask", circuitEnabledMask);
        tag.putBoolean("Blackout", blackoutActive);
        tag.putBoolean("OrpheusDropped", orpheusDropped);
        tag.putBoolean("HadPowerOnce", hadPowerOnce);
        tag.putBoolean("FacilityLocked", facilityLocked);
        tag.putBoolean("BreachedRuin", breachedRuin);
        tag.putUUID("CoreId", coreId);
        tag.putInt("MicroBreachTicks", microBreachTicks);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);

        ListTag allyList = new ListTag();
        for (UUID u : allies) allyList.add(StringTag.valueOf(u.toString()));
        tag.put("Allies", allyList);

        ContainerHelper.saveAllItems(tag, modules.getItems(), registries);
        CompoundTag coolantTag = new CompoundTag();
        coolantTank.writeToNBT(registries, coolantTag);
        if (!coolantTag.isEmpty()) {
            tag.put("CoolantTank", coolantTag);
        }
    }

    private void loadCoreFields(CompoundTag tag, HolderLookup.Provider registries) {
        tier = Math.max(0, Math.min(MAX_TIER, tag.getInt("Tier")));
        coreHp = tag.contains("CoreHp") ? tag.getFloat("CoreHp") : getMaxCoreHp();
        if (tag.contains("CoreState")) {
            try {
                coreState = CoreState.valueOf(tag.getString("CoreState"));
            } catch (IllegalArgumentException e) {
                coreState = coreHp <= 0.0F ? CoreState.BROKEN : CoreState.OPERATIONAL;
            }
        } else {
            coreState = coreHp <= 0.0F ? CoreState.BROKEN : CoreState.OPERATIONAL;
        }
        shieldHp = tag.contains("ShieldHp") ? tag.getFloat("ShieldHp") : getMaxShieldHp();
        energyStored = tag.getInt("Energy");
        shieldActive = tag.getBoolean("ShieldActive");
        manualDisabled = tag.getBoolean("ManualDisabled");
        toggleCooldownTicks = tag.getInt("ToggleCD");
        overheatProgress = tag.getFloat("OverheatProg");
        overheatCooldownTicks = tag.getInt("OverheatCD");
        backupChargeTicks = tag.getInt("BackupTicks");
        invulnerableTicks = tag.getInt("InvulnTicks");
        emergencyRepairTicks = tag.getInt("EmergencyRepairTicks");
        overloaded = tag.getBoolean("Overloaded");
        postAbortCooldownTicks = tag.getInt("PostAbortCD");
        stabilizerDamage = tag.getFloat("StabilizerDmg");
        postAbortReportDelayTicks = tag.getInt("PostAbortReportDelay");
        strictWall = !tag.contains("StrictWall") || tag.getBoolean("StrictWall");
        stealthActive = tag.getBoolean("StealthActive");
        silentRunningActive = tag.getBoolean("SilentRunningActive");
        sarcophagusActive = tag.getBoolean("SarcophagusActive");
        miniDomeActive = tag.getBoolean("MiniDomeActive");
        siegeMode = tag.getBoolean("SiegeMode");
        upgradingToTier = Math.max(0, Math.min(MAX_TIER, tag.getInt("UpgradingToTier")));
        upgradeTicksRemaining = Math.max(0, tag.getInt("UpgradeTicksRem"));
        upgradeTotalTicks = Math.max(0, tag.getInt("UpgradeTotalTicks"));
        upgradeCreativePreview = tag.getBoolean("UpgradeCreativePreview");
        bioPurgeCooldownTicks = tag.getInt("BioPurgeCD");
        if (tag.contains("ModuleMask")) {
            moduleEnabledMask = tag.getInt("ModuleMask");
            if (!tag.getBoolean("ModuleMaskV2")) {
                moduleEnabledMask |= ~0x7F; // enable newly added T0-T5 modules on migrated worlds
            }
        } else {
            moduleEnabledMask = ~0;
        }
        shieldColorRgb = tag.contains("ShieldColor") ? tag.getInt("ShieldColor") : 0x00E5FF;
        coreId = tag.hasUUID("CoreId") ? tag.getUUID("CoreId") : UUID.randomUUID();
        microBreachTicks = tag.getInt("MicroBreachTicks");
        shieldShapeMode = tag.getInt("ShieldShape");
        circuitEnabledMask = tag.contains("CircuitMask") ? (tag.getInt("CircuitMask") & 0xF) : 0b1111;
        blackoutActive = tag.getBoolean("Blackout");
        orpheusDropped = tag.getBoolean("OrpheusDropped");
        hadPowerOnce = tag.getBoolean("HadPowerOnce");
        facilityLocked = tag.getBoolean("FacilityLocked");
        breachedRuin = tag.getBoolean("BreachedRuin");
        if (tag.hasUUID("Owner")) ownerUuid = tag.getUUID("Owner");

        allies.clear();
        ListTag allyList = tag.getList("Allies", Tag.TAG_STRING);
        for (int i = 0; i < allyList.size(); i++) {
            try { allies.add(UUID.fromString(allyList.getString(i))); } catch (Exception ignored) {}
        }
        ContainerHelper.loadAllItems(tag, modules.getItems(), registries);
        if (tag.contains("CoolantTank", Tag.TAG_COMPOUND)) {
            coolantTank.readFromNBT(registries, tag.getCompound("CoolantTank"));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        selfDestruct.save(tag);
        droneBuildQueue.save(tag, registries);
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

        CompoundTag graceTag = new CompoundTag();
        for (var entry : deathGraceUntil.entrySet()) {
            graceTag.putLong(entry.getKey().toString(), entry.getValue());
        }
        tag.put("DeathGrace", graceTag);
        tag.putBoolean("SkyGateOpen", skyGateOpen);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        selfDestruct.load(tag);
        droneBuildQueue.load(tag, registries);
        loadCoreFields(tag, registries);
        dummyPositions.clear();
        ListTag dummies = tag.getList("Dummies", Tag.TAG_COMPOUND);
        for (int i = 0; i < dummies.size(); i++) {
            CompoundTag dt = dummies.getCompound(i);
            dummyPositions.add(new BlockPos(dt.getInt("X"), dt.getInt("Y"), dt.getInt("Z")));
        }
        deathGraceUntil.clear();
        if (tag.contains("DeathGrace", Tag.TAG_COMPOUND)) {
            CompoundTag graceTag = tag.getCompound("DeathGrace");
            for (String key : graceTag.getAllKeys()) {
                try {
                    deathGraceUntil.put(UUID.fromString(key), graceTag.getLong(key));
                } catch (Exception ignored) {}
            }
        }
        skyGateOpen = tag.getBoolean("SkyGateOpen");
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

    public int getMaxBuilderDrones() {
        return Math.min(2, 1 + this.tier) + 2 * countModule(ModuleType.DRONE_BAY);
    }

    public int spawnBuilderDrones(ServerLevel sl, int maxNewSpawns) {
        if (isInoperable() || maxNewSpawns <= 0) return 0;
        double scanR = getShieldRadius() + 16.0D;
        List<com.basenexus.entity.NexusDroneEntity> builders = sl.getEntitiesOfClass(
                com.basenexus.entity.NexusDroneEntity.class,
                new AABB(worldPosition).inflate(scanR),
                d -> d.isAlive() && d.getRole() == com.basenexus.entity.NexusDroneEntity.Role.BUILDER
        );
        int maxBuilders = getMaxBuilderDrones();
        int missing = Math.max(0, maxBuilders - builders.size());
        int toSpawn = Math.min(missing, maxNewSpawns);
        int spawned = 0;
        for (int i = 0; i < toSpawn; i++) {
            com.basenexus.entity.NexusDroneEntity drone = BaseNexusMod.NEXUS_DRONE_ENTITY.get().create(sl);
            if (drone != null) {
                drone.setRole(com.basenexus.entity.NexusDroneEntity.Role.BUILDER);
                drone.setHomeCorePos(worldPosition);
                double ang = (Math.PI * 2.0D * i) / Math.max(1, toSpawn);
                double spawnR = 5.0D + this.tier * 0.65D;
                double spawnY = worldPosition.getY() + 6.5D + (this.tier >= 4 ? 2.5D : 0.0D);
                drone.moveTo(worldPosition.getX() + 0.5D + Math.cos(ang) * spawnR,
                        spawnY,
                        worldPosition.getZ() + 0.5D + Math.sin(ang) * spawnR,
                        0.0F, 0.0F);
                sl.addFreshEntity(drone);
                spawned++;
            }
        }
        return spawned;
    }

    public void applyPostAbortPenalties(ServerLevel sl, float elapsedFraction) {
        float p = Math.max(0.0F, Math.min(1.0F, elapsedFraction));
        // 1. Core HP damage proportional to p (clamped to >= 25% MaxCoreHp so abort never leaves HP <= 0)
        float minPostAbortHp = getMaxCoreHp() * 0.25F;
        float hpLoss = getMaxCoreHp() * (0.15F + 0.55F * p);
        this.coreHp = Math.max(minPostAbortHp, this.coreHp - hpLoss);
        if (this.coreState == CoreState.BROKEN) {
            this.coreState = CoreState.OPERATIONAL;
        }
        // 2. Stabilizer damage proportional to p (persists until long repair)
        this.stabilizerDamage = Math.max(this.stabilizerDamage, Math.min(1.0F, 0.25F + 0.75F * p));
        this.overloaded = true;
        // 3. Burn 50-100% FE buffer proportional to p
        float burnFrac = 0.50F + 0.50F * p;
        this.energyStored = Math.max(0, Math.round(this.energyStored * (1.0F - burnFrac)));
        // 4. Lock shield for 2-10 minutes (2400..12000 ticks) proportional to p; core takes 2.5x damage during this time
        int lockTicks = Math.round((2400.0F + 9600.0F * p) * BaseNexusConfig.COOLDOWN_MULT.get().floatValue());
        this.postAbortCooldownTicks = Math.max(this.postAbortCooldownTicks, Math.max(200, lockTicks));
        this.shieldActive = false;
        this.shieldHp = 0.0F;
        this.overheatProgress = Math.max(this.overheatProgress, 40.0F + 55.0F * p);
        this.postAbortReportDelayTicks = 70; // Play abort_damage_report.wav 3.5s after abort.wav

        // 5. At p > 0.75, chance to burn out one installed module
        if (p > 0.75F && sl.random.nextFloat() < (0.35F + (p - 0.75F) * 2.0F)) {
            List<Integer> occupied = new ArrayList<>();
            for (int i = 0; i < modules.getContainerSize(); i++) {
                if (!modules.getItem(i).isEmpty()) occupied.add(i);
            }
            if (!occupied.isEmpty()) {
                int idx = occupied.get(sl.random.nextInt(occupied.size()));
                ItemStack burned = modules.getItem(idx);
                modules.setItem(idx, ItemStack.EMPTY);
                notifyAllies(sl, Component.literal("§4[ПЕРЕГРУЗКА]: §cМодуль §e" + burned.getHoverName().getString() + " §cсгорел при экстренной отмене!"));
            }
        }

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.2D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, 30, 1.2, 1.5, 1.2, 0.04);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 35, 1.4, 1.6, 1.4, 0.14);
        markDirtyAndSync();
    }

    public void applyActiveCooling(float heatReduction, int extraCooldownTicks) {
        if (level != null && (heatReduction > 0.0F || extraCooldownTicks > 0)) {
            this.lastActiveCoolingTick = level.getGameTime();
        }
        if (heatReduction > 0.0F && overheatProgress > 0.0F) {
            overheatProgress = Math.max(0.0F, overheatProgress - heatReduction);
            setChanged();
        }
        if (overheatCooldownTicks > 1 && extraCooldownTicks > 0) {
            overheatCooldownTicks = Math.max(1, overheatCooldownTicks - extraCooldownTicks);
            setChanged();
        }
    }

    public boolean isGeneratingHeat() {
        return !isInoperable() && (overheatProgress > 1.0F || overheatCooldownTicks > 0
                || (isShieldActive() && (isOverdriveSiege() || sarcophagusActive)));
    }

    public int applyThermalRecuperation(ServerLevel sl, float intensity) {
        if (isInoperable()) return 0;
        double r = Math.max(12.0D, getShieldRadius());
        AABB area = new AABB(worldPosition).inflate(r);
        int warmed = 0;
        for (Player p : sl.getEntitiesOfClass(Player.class, area)) {
            if (isOwnerOrAlly(p.getUUID())) {
                com.basenexus.compat.ColdSweatCompat.warmFreezingPlayer(p, intensity);
                warmed++;
            }
        }
        if (warmed > 0 && overheatProgress > 0.0F) {
            overheatProgress = Math.max(0.0F, overheatProgress - 0.08F);
            setChanged();
        }
        return warmed;
    }

    public void triggerSelfDestruct(net.minecraft.server.level.ServerPlayer sp) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            selfDestruct.armOrConfirm(sp, sl, worldPosition);
            markDirtyAndSync();
        }
    }

    public void abortSelfDestruct(net.minecraft.server.level.ServerPlayer sp) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            selfDestruct.abort(sp, sl, worldPosition, this);
            markDirtyAndSync();
        }
    }


    public void setShieldFlicker(boolean on) {
        this.shieldActive = on;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /**
     * Prologue meltdown helper: forces the locked facility T5 energy dome visibly active
     * (cyan shimmer -> warning violet) and cleanly shatters it to crimson at T-01:30.
     */
    public void setPrologueShieldState(boolean active, float shieldFraction, int colorRgb) {
        if (this.breachedRuin) {
            this.shieldActive = false;
            this.shieldHp = 0.0F;
            this.energyStored = 0;
            this.blackoutActive = true;
            this.manualDisabled = true;
            this.circuitEnabledMask = 0;
            markDirtyAndSync();
            return;
        }
        float clamped = Math.max(0.0F, Math.min(1.0F, shieldFraction));
        this.shieldActive = active;
        this.manualDisabled = !active;
        this.shieldHp = this.getMaxShieldHp() * clamped;
        this.shieldColorRgb = colorRgb;
        if (active) {
            this.blackoutActive = false;
            this.circuitEnabledMask = 0b1111;
            this.energyStored = Math.max(this.energyStored, Math.round(getMaxEnergy() * 0.85F));
        }
        markDirtyAndSync();
    }

    public void forceDetonationDestroyed(ServerLevel sl, BlockPos pos) {
        this.coreState = CoreState.DESTROYED;
        this.coreHp = 0.0F;
        this.shieldHp = 0.0F;
        this.shieldActive = false;
        this.energyStored = 0;
        this.overloaded = true;
        this.overheatCooldownTicks = 0;
        this.emergencyRepairTicks = 0;
        this.backupChargeTicks = 0;
        this.invulnerableTicks = 0;
        // Destroy installed modules in meltdown
        for (int i = 0; i < modules.getContainerSize(); i++) {
            modules.setItem(i, ItemStack.EMPTY);
        }
        // Lock & drop all linked shield gates
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sl)) {
            if (pos.equals(gate.getCorePos())) {
                gate.setAutoModeRemote(false);
                gate.setOpenRemote(false);
            }
        }
        // Rebuild footprint as cratered pedestal only
        assembleMultiblock();
        markDirtyAndSync();
    }

}
