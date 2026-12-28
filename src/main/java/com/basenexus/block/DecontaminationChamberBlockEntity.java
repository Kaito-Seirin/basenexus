package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class DecontaminationChamberBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    public static final int MAX_ENERGY = 100_000;
    public static final int MAX_RECEIVE = 2_000;
    public static final int FE_PER_TICK = 50;
    public static final int TANK_CAPACITY = 8_000;
    public static final int FLUID_PER_CYCLE = 500;
    public static final int CYCLE_DURATION = 300; // 15 seconds (regular survival base decon)
    public static final int PROLOGUE_MIST_DURATION = 140; // 7s clean mist/SFX walk-in cycle in Site-01!

    private static final ResourceLocation TFMG_COOLING_FLUID = ResourceLocation.fromNamespaceAndPath("tfmg", "cooling_fluid");
    private static final ResourceLocation TFMG_NAPALM = ResourceLocation.fromNamespaceAndPath("tfmg", "napalm");

    private static final Set<ResourceLocation> CURE_EFFECTS = Set.of(
            ResourceLocation.fromNamespaceAndPath("spore", "mycelium_ef"),
            ResourceLocation.fromNamespaceAndPath("spore", "madness"),
            ResourceLocation.fromNamespaceAndPath("sporewithin", "player_infection"),
            ResourceLocation.fromNamespaceAndPath("sporewithin", "red_plague"),
            ResourceLocation.fromNamespaceAndPath("sporewithin", "spore_suffocation"),
            ResourceLocation.fromNamespaceAndPath("hordes", "infected")
    );

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.decon_chamber_controller.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.decon_chamber_controller.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummies = new ArrayList<>();

    private int energyStored = 0;
    private int cycleTicks = 0;
    private boolean active = false;
    private boolean prologueMistActive = false;
    private int prologueMistTicks = 0;
    private int prologueCyclesCompleted = 0;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(MAX_RECEIVE, Math.min(MAX_ENERGY - energyStored, Math.max(0, maxReceive)));
            if (!simulate && accepted > 0) {
                energyStored += accepted;
                setChanged();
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
            return MAX_ENERGY;
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    };

    private final FluidTank fluidTank = new FluidTank(TANK_CAPACITY, DecontaminationChamberBlockEntity::isAcceptedFluid) {
        @Override
        protected void onContentsChanged() {
            DecontaminationChamberBlockEntity.this.setChanged();
        }
    };

    public DecontaminationChamberBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.DECON_CHAMBER_BE.get(), pos, state);
    }

    public static boolean isAcceptedFluid(FluidStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getFluid() == Fluids.WATER || stack.is(FluidTags.WATER)) return true;
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(stack.getFluid());
        return TFMG_COOLING_FLUID.equals(id) || TFMG_NAPALM.equals(id);
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public IFluidHandler getFluidHandler() {
        return fluidTank;
    }

    public boolean isCycleActive() {
        return active;
    }

    public int getCycleTicks() {
        return cycleTicks;
    }

    private boolean disassembling = false;

    public void assembleMultiblock(ServerLevel sl) {
        if (disassembling) return;
        disassembling = true;
        try {
            MultiblockHelper.assembleBox(sl, worldPosition, dummies, 1, 0, 2, 1);
        } finally {
            disassembling = false;
        }
        markDirtyAndSync();
    }

    public void disassembleMultiblock(ServerLevel sl) {
        if (disassembling) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummies);
        } finally {
            disassembling = false;
        }
    }

    public void tryStartCycle(@Nullable Player player) {
        if (level instanceof ServerLevel sl && com.basenexus.prologue.PrologueSavedData.isInsideActiveSector01(sl, worldPosition)) {
            tryStartPrologueMist(sl, player);
            return;
        }
        if (active) {
            if (player != null) {
                int secLeft = (CYCLE_DURATION - cycleTicks + 19) / 20;
                player.displayClientMessage(Component.translatable("message.basenexus.decon.already_running", secLeft), true);
            }
            return;
        }
        if (energyStored < FE_PER_TICK * 20) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("message.basenexus.decon.no_energy", energyStored, MAX_ENERGY), true);
            }
            return;
        }
        if (fluidTank.getFluidAmount() < FLUID_PER_CYCLE) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("message.basenexus.decon.no_fluid", FLUID_PER_CYCLE), true);
            }
            return;
        }
        active = true;
        cycleTicks = 0;
        if (level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.2F, 0.8F);
            sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.4F, 1.1F);
            SelfDestructSequence.broadcastVoice(sl, worldPosition, 32.0D, "basenexus.sd.voice.decon_start");
        }
        if (player != null) {
            player.displayClientMessage(Component.translatable("message.basenexus.decon.cycle_start"), true);
        }
        markDirtyAndSync();
    }

    public void tryStartPrologueMist(ServerLevel sl, @Nullable Player player) {
        if (prologueMistActive) {
            if (player != null) {
                int secLeft = (PROLOGUE_MIST_DURATION - prologueMistTicks + 19) / 20;
                player.displayClientMessage(Component.translatable("message.basenexus.decon.mist_progress", secLeft), true);
            }
            return;
        }
        prologueMistActive = true;
        prologueMistTicks = 0;
        active = true;
        sl.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 0.9F);
        if (player != null) {
            player.displayClientMessage(Component.translatable("message.basenexus.decon.mist_start"), true);
        }
        markDirtyAndSync();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, DecontaminationChamberBlockEntity chamber) {
        if (!(level instanceof ServerLevel sl)) return;

        AABB interiorBox = new AABB(pos.getX() - 0.8D, pos.getY() - 0.2D, pos.getZ() - 0.8D,
                pos.getX() + 1.8D, pos.getY() + 2.8D, pos.getZ() + 1.8D);

        // V17 Site-01 flush walk-in decontamination mist cycle (6-8s = 7s, 1x Solo / 2x Co-op!)
        if (com.basenexus.prologue.PrologueSavedData.isInsideActiveSector01(sl, pos)) {
            var data = com.basenexus.prologue.PrologueSavedData.get(sl);
            int requiredCycles = data.isCoopMode() && !data.isPartnerDisconnected() ? 2 : 1;
            if (!chamber.prologueMistActive) {
                if (!data.isDeconUnlocked() && chamber.prologueCyclesCompleted < requiredCycles
                        && sl.getGameTime() % 10L == 0L) {
                    List<ServerPlayer> inside = sl.getEntitiesOfClass(ServerPlayer.class, interiorBox);
                    if (!inside.isEmpty()) {
                        chamber.tryStartPrologueMist(sl, inside.get(0));
                    }
                }
                return;
            }
            chamber.prologueMistTicks++;
            if (sl.getGameTime() % 3L == 0L) {
                double cx = pos.getX() + 0.5D;
                double cy = pos.getY() + 1.2D;
                double cz = pos.getZ() + 0.5D;
                sl.sendParticles(ParticleTypes.CLOUD, cx, cy, cz, 6, 0.55, 0.65, 0.55, 0.03);
                sl.sendParticles(ParticleTypes.END_ROD, cx, cy + 0.3D, cz, 2, 0.45, 0.4, 0.45, 0.01);
            }
            if (chamber.prologueMistTicks % 20 == 1) {
                int secLeft = Math.max(1, (PROLOGUE_MIST_DURATION - chamber.prologueMistTicks + 19) / 20);
                sl.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.75F, 1.1F);
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, interiorBox)) {
                    sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 40, 4, false, false));
                    sp.displayClientMessage(Component.translatable("message.basenexus.decon.mist_progress", secLeft), true);
                }
            }
            if (chamber.prologueMistTicks >= PROLOGUE_MIST_DURATION) {
                chamber.prologueMistActive = false;
                chamber.prologueMistTicks = 0;
                chamber.active = false;
                chamber.prologueCyclesCompleted++;
                sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.3F);
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, interiorBox)) {
                    curePlayer(sp);
                }
                if (chamber.prologueCyclesCompleted >= requiredCycles) {
                    com.basenexus.prologue.PrologueMeltdownDirector.unlockDeconAirlock(sl, data);
                } else {
                    for (ServerPlayer sp : com.basenexus.prologue.PrologueEvents.getOnlineParticipants(sl, data)) {
                        sp.displayClientMessage(Component.translatable("message.basenexus.decon.cycle_coop",
                                chamber.prologueCyclesCompleted, requiredCycles), false);
                    }
                }
                chamber.markDirtyAndSync();
            }
            return;
        }

        if (!chamber.active) {
            if (sl.getGameTime() % 10L == 0L
                    && chamber.energyStored >= FE_PER_TICK * 20
                    && chamber.fluidTank.getFluidAmount() >= FLUID_PER_CYCLE) {
                for (Player p : sl.getEntitiesOfClass(Player.class, interiorBox)) {
                    if (hasCurableInfection(p)) {
                        chamber.tryStartCycle(p);
                        break;
                    }
                }
            }
            return;
        }

        if (chamber.energyStored < FE_PER_TICK || chamber.fluidTank.getFluidAmount() < FLUID_PER_CYCLE) {
            chamber.active = false;
            chamber.cycleTicks = 0;
            chamber.markDirtyAndSync();
            return;
        }

        chamber.energyStored -= FE_PER_TICK;
        chamber.cycleTicks++;

        // Live countdown in actionbar for player(s) inside
        if (chamber.cycleTicks % 20 == 1) {
            int secLeft = Math.max(1, (CYCLE_DURATION - chamber.cycleTicks + 19) / 20);
            for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, interiorBox)) {
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 40, 4, false, false));
                sp.displayClientMessage(Component.translatable("message.basenexus.decon.progress", secLeft), true);
            }
        }

        // UV & steam particles inside chamber
        if (sl.getGameTime() % 4L == 0L) {
            double cx = pos.getX() + 0.5D;
            double cy = pos.getY() + 1.4D;
            double cz = pos.getZ() + 0.5D;
            sl.sendParticles(ParticleTypes.CLOUD, cx, cy, cz, 5, 0.55, 0.6, 0.55, 0.03);
            sl.sendParticles(ParticleTypes.END_ROD, cx, cy + 0.4, cz, 3, 0.5, 0.4, 0.5, 0.01);
        }

        // Loud alarm/steam attracting nearby hostiles every 40 ticks
        if (chamber.cycleTicks % 40 == 1) {
            sl.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.3F, 0.85F);
            sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.4F, 1.15F);
            attractHostiles(sl, pos);
        }

        if (chamber.cycleTicks >= CYCLE_DURATION) {
            chamber.completeCycle(sl, interiorBox);
        } else if (chamber.cycleTicks % 20 == 0) {
            chamber.markDirtyAndSync();
        }
    }

    private void completeCycle(ServerLevel sl, AABB interiorBox) {
        fluidTank.drain(FLUID_PER_CYCLE, IFluidHandler.FluidAction.EXECUTE);
        active = false;
        cycleTicks = 0;
        SelfDestructSequence.broadcastVoice(sl, worldPosition, 32.0D, "basenexus.sd.voice.decon_complete");

        int curedPlayers = 0;
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, interiorBox)) {
            curePlayer(sp);
            curedPlayers++;
            sp.displayClientMessage(Component.translatable("message.basenexus.decon.complete"), true);
        }

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.4D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, cx, cy, cz, 24, 0.6, 0.7, 0.6, 0.08);
        sl.sendParticles(ParticleTypes.CLOUD, cx, cy, cz, 28, 0.8, 0.7, 0.8, 0.08);
        sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.1F, 0.95F);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.1F, 1.35F);
        markDirtyAndSync();
    }

    private static boolean hasCurableInfection(Player player) {
        for (MobEffectInstance eff : player.getActiveEffects()) {
            MobEffect effect = eff.getEffect().value();
            ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if ((id != null && CURE_EFFECTS.contains(id))
                    || ModIntegrations.isBioInfectionEffect(effect)
                    || ModIntegrations.isMadnessEffect(effect)) {
                return true;
            }
        }
        return false;
    }

    private static void curePlayer(ServerPlayer sp) {
        List<Holder<MobEffect>> toRemove = new ArrayList<>();
        for (MobEffectInstance eff : sp.getActiveEffects()) {
            MobEffect effect = eff.getEffect().value();
            ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if ((id != null && CURE_EFFECTS.contains(id))
                    || ModIntegrations.isBioInfectionEffect(effect)
                    || ModIntegrations.isMadnessEffect(effect)) {
                toRemove.add(eff.getEffect());
            }
        }
        for (Holder<MobEffect> holder : toRemove) {
            sp.removeEffect(holder);
        }
        resetSporeWithinInfectionState(sp);
    }

    private static void resetSporeWithinInfectionState(ServerPlayer sp) {
        if (!ModList.get().isLoaded("sporewithin")) return;
        try {
            Class<?> rulesCls = Class.forName("com.github.alexmodguy.sporewithin.server.misc.InfectionRules");
            resetSporeWithinClass(rulesCls, sp);
        } catch (Throwable ignored) {
            // Try alternate package path if SporeWithin uses a different namespace
            try {
                Class<?> rulesCls = Class.forName("net.mcreator.sporewithin.InfectionRules");
                resetSporeWithinClass(rulesCls, sp);
            } catch (Throwable ignored2) {
            }
        }
    }

    private static void resetSporeWithinClass(Class<?> rulesCls, ServerPlayer sp) {
        try {
            for (Method m : rulesCls.getDeclaredMethods()) {
                if ((m.getName().toLowerCase().contains("reset") || m.getName().toLowerCase().contains("clear") || m.getName().toLowerCase().contains("cure"))
                        && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(sp.getClass())) {
                    m.setAccessible(true);
                    m.invoke(null, sp);
                    return;
                }
            }
            for (Class<?> inner : rulesCls.getDeclaredClasses()) {
                if (inner.getSimpleName().equals("State")) {
                    for (Method m : rulesCls.getDeclaredMethods()) {
                        if (m.getReturnType() == inner && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(sp.getClass())) {
                            m.setAccessible(true);
                            Object stateObj = m.invoke(null, sp);
                            if (stateObj != null) {
                                for (Field f : inner.getDeclaredFields()) {
                                    f.setAccessible(true);
                                    if (f.getType() == int.class) f.setInt(stateObj, 0);
                                    else if (f.getType() == float.class) f.setFloat(stateObj, 0.0F);
                                    else if (f.getType() == double.class) f.setDouble(stateObj, 0.0D);
                                    else if (f.getType() == boolean.class) f.setBoolean(stateObj, false);
                                }
                            }
                            return;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void attractHostiles(ServerLevel sl, BlockPos pos) {
        AABB scan = new AABB(pos).inflate(48.0D);
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, scan)) {
            if (!mob.isAlive()) continue;
            if (mob instanceof Enemy || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob)) {
                mob.getNavigation().moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 1.2D);
            }
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level != null && !level.isClientSide) {
            tryStartCycle(player);
        }
        return InteractionResult.sidedSuccess(level != null && level.isClientSide);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        disassembleMultiblock(sl);
        sl.destroyBlock(worldPosition, true);
    }

    private static final VoxelShape ROOF_HEADROOM_SHAPE = Block.box(0, 12, 0, 16, 16, 16);
    private static final VoxelShape WALL_NEG_X = Block.box(11, 0, 0, 16, 16, 16);
    private static final VoxelShape WALL_POS_X = Block.box(0, 0, 0, 5, 16, 16);
    private static final VoxelShape WALL_NEG_Z = Block.box(0, 0, 11, 16, 16, 16);
    private static final VoxelShape WALL_POS_Z = Block.box(0, 0, 0, 16, 16, 5);

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        return getDummyCollisionShape(dummyPos, state, level, ctx);
    }

    @Override
    public VoxelShape getDummyCollisionShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        int dx = dummyPos.getX() - worldPosition.getX();
        int dy = dummyPos.getY() - worldPosition.getY();
        int dz = dummyPos.getZ() - worldPosition.getZ();
        Direction facing = getBlockState().hasProperty(DecontaminationChamberBlock.FACING)
                ? getBlockState().getValue(DecontaminationChamberBlock.FACING)
                : Direction.NORTH;
        Direction right = facing.getClockWise();
        int depthDot = dx * facing.getStepX() + dz * facing.getStepZ();
        int sideDot = dx * right.getStepX() + dz * right.getStepZ();
        boolean isDoorway = sideDot == 0 && Math.abs(depthDot) == 1;
        boolean isSideWall = depthDot == 0 && Math.abs(sideDot) == 1;

        if (dy == 0) {
            if (isDoorway || (dx == 0 && dz == 0)) {
                return DecontaminationChamberBlock.FLOOR_SHAPE;
            }
            if (isSideWall) {
                return sideWallShape(dx, dz);
            }
            return Shapes.empty();
        }
        if (dy == 1) {
            if (dx == 0 && dz == 0) {
                return Shapes.empty();
            }
            // NEVER trap or suffocate players inside the doorway during prologue mist or normal operation!
            if (isDoorway) {
                return Shapes.empty();
            }
            if (isSideWall) {
                return sideWallShape(dx, dz);
            }
            return Shapes.empty();
        }
        if (dy == 2) {
            return prologueMistActive ? Shapes.empty() : ROOF_HEADROOM_SHAPE;
        }
        return Shapes.empty();
    }

    private static VoxelShape sideWallShape(int dx, int dz) {
        if (dx < 0) return WALL_NEG_X;
        if (dx > 0) return WALL_POS_X;
        if (dz < 0) return WALL_NEG_Z;
        return WALL_POS_Z;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "decon_ctrl", 4, state ->
                state.setAndContinue(active ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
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
        tag.putInt("Energy", energyStored);
        tag.putInt("CycleTicks", cycleTicks);
        tag.putBoolean("Active", active);
        tag.putBoolean("PrologueMist", prologueMistActive);
        tag.putInt("PrologueMistTicks", prologueMistTicks);
        tag.putInt("PrologueCycles", prologueCyclesCompleted);
        fluidTank.writeToNBT(registries, tag);
        MultiblockHelper.saveDummies(tag, dummies);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energyStored = Math.max(0, Math.min(MAX_ENERGY, tag.getInt("Energy")));
        cycleTicks = Math.max(0, tag.getInt("CycleTicks"));
        active = tag.getBoolean("Active");
        prologueMistActive = tag.getBoolean("PrologueMist");
        prologueMistTicks = tag.getInt("PrologueMistTicks");
        prologueCyclesCompleted = tag.getInt("PrologueCycles");
        fluidTank.readFromNBT(registries, tag);
        MultiblockHelper.loadDummies(tag, dummies);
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
