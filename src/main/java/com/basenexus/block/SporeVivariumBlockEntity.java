package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.BioContainmentCapsuleItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Живой Био-Виварий Spore (3x4x3 мультиблок, GeckoLib 4).
 * Вмещает захваченного мутанта из Био-контейнерной капсулы, потребляет FE,
 * генерирует Био-данные (ускорение Прототипного верстака / Кода ликвидации и бонусы Ядру).
 * При Блэкауте Ядра или потере FE >10с происходит прорыв сдерживания!
 */
public class SporeVivariumBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.spore_vivarium.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.spore_vivarium.active");

    public static final int MAX_ENERGY = 200_000;
    public static final int FE_PER_TICK_NORMAL = 40;
    public static final int FE_PER_TICK_SPORE = 50;
    public static final int BREACH_THRESHOLD_TICKS = 200; // 10 seconds
    public static final int MAX_BIO_DATA = 10_000;
    private static final double CORE_LINK_RADIUS = 24.0D;

    private static final Map<Level, Set<BlockPos>> ACTIVE_VIVARIUMS = Collections.synchronizedMap(new WeakHashMap<>());

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    private boolean hasSpecimen = false;
    private String capturedEntityType = "";
    private String capturedName = "";
    private boolean capturedIsSpore = false;
    private int bioData = 0;
    private int unpoweredTicks = 0;
    private int tickCounter = 0;

    private final VivariumEnergyStorage storage = new VivariumEnergyStorage(MAX_ENERGY, 5_000, 5_000);

    private class VivariumEnergyStorage extends EnergyStorage {
        VivariumEnergyStorage(int capacity, int maxReceive, int maxExtract) {
            super(capacity, maxReceive, maxExtract);
        }

        void setStoredDirect(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int res = super.extractEnergy(maxExtract, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    }

    public SporeVivariumBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SPORE_VIVARIUM_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            ACTIVE_VIVARIUMS.computeIfAbsent(level, l -> Collections.synchronizedSet(new HashSet<>()))
                    .add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) {
            Set<BlockPos> set = ACTIVE_VIVARIUMS.get(level);
            if (set != null) set.remove(worldPosition);
        }
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public boolean hasSpecimen() {
        return hasSpecimen;
    }

    public String getCapturedName() {
        return capturedName;
    }

    public boolean isCapturedSpore() {
        return capturedIsSpore;
    }

    public int getBioData() {
        return bioData;
    }

    public boolean isContainmentPowered() {
        return hasSpecimen && unpoweredTicks == 0 && storage.getEnergyStored() >= getFeCostPerTick();
    }

    public int getFeCostPerTick() {
        return capturedIsSpore ? FE_PER_TICK_SPORE : FE_PER_TICK_NORMAL;
    }

    public boolean consumeBioData(int amount) {
        if (bioData < amount) return false;
        bioData -= amount;
        setChanged();
        return true;
    }

    /**
     * Returns true if any active, powered Vivarium housing a specimen with Bio-Data is within radius.
     */
    public static boolean hasActiveVivariumNear(ServerLevel sl, BlockPos center, double radius) {
        return getBioDataBonusLevel(sl, center, radius) > 0;
    }

    /**
     * Returns 0 if none, 1 for standard specimen, 2 for Spore mutant specimen with Bio-Data.
     */
    public static int getBioDataBonusLevel(ServerLevel sl, BlockPos center, double radius) {
        Set<BlockPos> positions = ACTIVE_VIVARIUMS.get(sl);
        if (positions == null || positions.isEmpty()) return 0;
        double rSq = radius * radius;
        int best = 0;
        for (BlockPos p : new ArrayList<>(positions)) {
            if (p.distSqr(center) <= rSq && sl.isLoaded(p) && sl.getBlockEntity(p) instanceof SporeVivariumBlockEntity viv) {
                if (viv.hasSpecimen && viv.bioData > 0 && viv.unpoweredTicks < 20) {
                    best = Math.max(best, viv.capturedIsSpore ? 2 : 1);
                }
            }
        }
        return best;
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        // 3x4x3 multiblock: X [-1..1], Y [0..3], Z [-1..1]
        MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 1, 0, 3, 1);
        setChanged();
    }

    public void disassembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        return onInteract(player, InteractionHand.MAIN_HAND);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    @Nullable
    public BaseCoreBlockEntity findLinkedCore(ServerLevel sl) {
        return BaseCoreRegistry.findNearestCore(sl, worldPosition, CORE_LINK_RADIUS);
    }

    public InteractionResult onInteract(Player player, InteractionHand hand) {
        if (level == null || level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;

        BaseCoreBlockEntity core = findLinkedCore(sl);
        if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.no_core_access"), true);
            return InteractionResult.FAIL;
        }

        ItemStack held = sp.getItemInHand(hand);
        if (held.getItem() instanceof BioContainmentCapsuleItem) {
            if (BioContainmentCapsuleItem.hasCapturedEntity(held)) {
                if (hasSpecimen) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.vivarium.occupied", capturedName)
                            .withStyle(ChatFormatting.YELLOW), true);
                    return InteractionResult.FAIL;
                }
                String typeId = BioContainmentCapsuleItem.getCapturedEntityType(held);
                if (typeId == null) return InteractionResult.FAIL;

                this.hasSpecimen = true;
                this.capturedEntityType = typeId;
                this.capturedName = BioContainmentCapsuleItem.getCapturedName(held);
                this.capturedIsSpore = BioContainmentCapsuleItem.isCapturedSpore(held);
                this.unpoweredTicks = 0;

                if (!sp.isCreative()) {
                    BioContainmentCapsuleItem.clearCapturedEntity(held);
                }
                setChanged();
                sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
                sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.9F, 1.2F);
                sp.displayClientMessage(Component.translatable("message.basenexus.vivarium.inserted", capturedName)
                        .withStyle(ChatFormatting.GREEN), true);
                return InteractionResult.CONSUME;
            } else if (hasSpecimen && sp.isShiftKeyDown()) {
                // Extract specimen back into empty capsule
                ItemStack filled = held.copyWithCount(1);
                BioContainmentCapsuleItem.setCapturedEntity(filled, capturedEntityType, capturedName, capturedIsSpore, 20.0F);
                if (held.getCount() > 1) {
                    held.shrink(1);
                    if (!sp.getInventory().add(filled)) sp.drop(filled, false);
                } else {
                    sp.setItemInHand(hand, filled);
                }
                String prevName = this.capturedName;
                clearSpecimen();
                sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.8F, 1.1F);
                sp.displayClientMessage(Component.translatable("message.basenexus.vivarium.extracted", prevName)
                        .withStyle(ChatFormatting.AQUA), true);
                return InteractionResult.CONSUME;
            }
        }

        // Status readout
        if (hasSpecimen) {
            Component status = unpoweredTicks > 0
                    ? Component.translatable("message.basenexus.vivarium.state_breach", Math.max(0, (BREACH_THRESHOLD_TICKS - unpoweredTicks) / 20))
                    : Component.translatable("message.basenexus.vivarium.stable");
            sp.displayClientMessage(Component.translatable("message.basenexus.vivarium.status_full",
                    capturedName, bioData, storage.getEnergyStored(), MAX_ENERGY, status), true);
        } else {
            sp.displayClientMessage(Component.translatable("message.basenexus.vivarium.status_empty",
                    bioData, storage.getEnergyStored(), MAX_ENERGY), true);
        }
        return InteractionResult.SUCCESS;
    }

    private void clearSpecimen() {
        this.hasSpecimen = false;
        this.capturedEntityType = "";
        this.capturedName = "";
        this.capturedIsSpore = false;
        this.unpoweredTicks = 0;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, SporeVivariumBlockEntity viv) {
        if (!(level instanceof ServerLevel sl)) return;
        viv.tickCounter++;

        if (!viv.hasSpecimen) {
            return;
        }

        BaseCoreBlockEntity core = viv.findLinkedCore(sl);
        boolean blackout = core != null && core.isBlackoutActive();
        int cost = viv.getFeCostPerTick();

        if (!blackout) {
            // Pull backup FE from linked Core if internal buffer is low
            if (viv.storage.getEnergyStored() < cost * 20 && core != null && core.getEnergyStored() > 0) {
                int space = MAX_ENERGY - viv.storage.getEnergyStored();
                int pull = Math.min(2000, space);
                if (pull > 0) {
                    int drawn = core.drawEnergy(pull);
                    if (drawn > 0) {
                        viv.storage.receiveEnergy(drawn, false);
                    }
                }
            }

            if (viv.storage.getEnergyStored() >= cost) {
                viv.storage.extractEnergy(cost, false);
                if (viv.unpoweredTicks > 0) {
                    viv.unpoweredTicks = 0;
                    viv.setChanged();
                }
                if (viv.tickCounter % 20 == 0) {
                    int gain = viv.capturedIsSpore ? 2 : 1;
                    if (viv.bioData < MAX_BIO_DATA) {
                        viv.bioData = Math.min(MAX_BIO_DATA, viv.bioData + gain);
                        viv.setChanged();
                    }
                    sl.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,
                            pos.getX() + 0.5, pos.getY() + 1.8, pos.getZ() + 0.5,
                            4, 0.5, 0.8, 0.5, 0.02);
                }
                return;
            } else {
                viv.unpoweredTicks++;
            }
        } else {
            if (viv.unpoweredTicks == 0) {
                viv.notifyNearby(sl, Component.translatable("message.basenexus.vivarium.blackout_warning")
                        .withStyle(ChatFormatting.RED));
            }
            viv.unpoweredTicks += 2;
        }

        if (viv.tickCounter % 20 == 0) {
            float leakRatio = Math.min(1.0F, viv.unpoweredTicks / (float) BREACH_THRESHOLD_TICKS);
            sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 2.0, pos.getZ() + 0.5,
                    6, 0.6, 0.8, 0.6, 0.03);
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, pos.getX() + 0.5, pos.getY() + 2.0, pos.getZ() + 0.5,
                    8 + (int) (leakRatio * 14), 0.7, 0.9, 0.7, 0.04);
            sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.7F, 0.6F + leakRatio * 0.4F);
            if (viv.unpoweredTicks >= (BREACH_THRESHOLD_TICKS * 4) / 5) {
                sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.2F, 1.35F);
            } else if (viv.unpoweredTicks >= BREACH_THRESHOLD_TICKS / 2) {
                sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
            }
        }

        if (viv.unpoweredTicks >= BREACH_THRESHOLD_TICKS) {
            viv.triggerContainmentBreach(sl);
        }
    }

    private void triggerContainmentBreach(ServerLevel sl) {
        String typeStr = this.capturedEntityType;
        String name = this.capturedName;
        clearSpecimen();

        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                worldPosition.getX() + 0.5, worldPosition.getY() + 2.0, worldPosition.getZ() + 0.5,
                2, 0.5, 0.5, 0.5, 0.0);
        sl.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,
                worldPosition.getX() + 0.5, worldPosition.getY() + 2.0, worldPosition.getZ() + 0.5,
                40, 1.5, 1.5, 1.5, 0.1);
        sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                worldPosition.getX() + 0.5, worldPosition.getY() + 2.0, worldPosition.getZ() + 0.5,
                65, 2.2, 1.8, 2.2, 0.12);
        sl.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.4F, 0.7F);
        sl.playSound(null, worldPosition, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.9F, 1.1F);

        ResourceLocation rl = ResourceLocation.tryParse(typeStr);
        if (rl != null) {
            Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(rl);
            if (opt.isPresent()) {
                BlockPos spawnPos = findBreachSpawnPos(sl);
                Entity spawned = opt.get().create(sl);
                if (spawned != null) {
                    spawned.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5,
                            sl.random.nextFloat() * 360.0F, 0.0F);
                    if (spawned instanceof Mob mob) {
                        mob.finalizeSpawn(sl, sl.getCurrentDifficultyAt(spawnPos), MobSpawnType.TRIGGERED, null);
                        mob.setPersistenceRequired();
                        Player nearest = sl.getNearestPlayer(spawned, 48.0D);
                        if (nearest != null && !nearest.isCreative() && !nearest.isSpectator()) {
                            mob.setTarget(nearest);
                        }
                    }
                    if (spawned instanceof LivingEntity living) {
                        living.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 400, 0));
                        living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0));
                    }
                    sl.addFreshEntity(spawned);
                }
            }
        }

        notifyNearby(sl, Component.translatable("message.basenexus.vivarium.breach", name)
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        SelfDestructSequence.broadcastVoice(sl, worldPosition, 64.0D, "basenexus.sd.voice.anom_vivarium_breach");
    }

    private BlockPos findBreachSpawnPos(ServerLevel sl) {
        BlockPos[] candidates = {
                worldPosition.offset(2, 0, 0),
                worldPosition.offset(-2, 0, 0),
                worldPosition.offset(0, 0, 2),
                worldPosition.offset(0, 0, -2),
                worldPosition.above(4)
        };
        for (BlockPos c : candidates) {
            if (sl.getBlockState(c).isAir() && sl.getBlockState(c.above()).isAir()) {
                return c;
            }
        }
        return worldPosition.above(4);
    }

    private void notifyNearby(ServerLevel sl, Component msg) {
        for (ServerPlayer sp : sl.players()) {
            if (sp.blockPosition().distSqr(worldPosition) <= 64.0D * 64.0D) {
                sp.displayClientMessage(msg, false);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putInt("Energy", storage.getEnergyStored());
        tag.putBoolean("HasSpecimen", hasSpecimen);
        tag.putString("CapturedEntityType", capturedEntityType);
        tag.putString("CapturedName", capturedName);
        tag.putBoolean("CapturedIsSpore", capturedIsSpore);
        tag.putInt("BioData", bioData);
        tag.putInt("UnpoweredTicks", unpoweredTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
        storage.setStoredDirect(tag.getInt("Energy"));
        hasSpecimen = tag.getBoolean("HasSpecimen");
        capturedEntityType = tag.getString("CapturedEntityType");
        capturedName = tag.getString("CapturedName");
        capturedIsSpore = tag.getBoolean("CapturedIsSpore");
        bioData = tag.getInt("BioData");
        unpoweredTicks = tag.getInt("UnpoweredTicks");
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
        controllers.add(new AnimationController<>(this, "controller", 0, state -> {
            state.setAndContinue(hasSpecimen ? ANIM_ACTIVE : ANIM_IDLE);
            return software.bernie.geckolib.animation.PlayState.CONTINUE;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
