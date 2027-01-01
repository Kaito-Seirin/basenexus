package com.basenexus.entity;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.EasyNpcCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reusable GeckoLib orbital/shaft drop-pod entity supporting 3 visual variants
 * ({@code aegis}, {@code rust}, {@code supply}) and 3 operational modes
 * ({@code SITE02_SHAFT}, {@code SUPPORT_SQUAD}, {@code LOOT_POD}).
 *
 * ZERO client imports and ZERO {@code level.explode()} terrain griefing!
 */
public class DropPodEntity extends Entity implements GeoEntity {
    public static final String VARIANT_AEGIS = "aegis";
    public static final String VARIANT_RUST = "rust";
    public static final String VARIANT_SUPPLY = "supply";

    public enum PodState {
        FALLING,
        IMPACT,
        OPENED;

        public static PodState byOrdinal(int idx) {
            PodState[] vals = values();
            return idx >= 0 && idx < vals.length ? vals[idx] : FALLING;
        }
    }

    public enum PodMode {
        SITE02_SHAFT,
        SUPPORT_SQUAD,
        LOOT_POD;

        public static PodMode byOrdinal(int idx) {
            PodMode[] vals = values();
            return idx >= 0 && idx < vals.length ? vals[idx] : LOOT_POD;
        }
    }

    private static final EntityDataAccessor<String> DATA_VARIANT =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_POD_STATE =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_POD_MODE =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_IS_CARGO =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LOOTED =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_TARGET_Y =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.FLOAT);

    private static final RawAnimation DESCENT_ANIM = RawAnimation.begin().thenLoop("descent");
    private static final RawAnimation IMPACT_ANIM = RawAnimation.begin().thenPlay("impact");
    private static final RawAnimation OPEN_HOLD_ANIM = RawAnimation.begin().thenPlayAndHold("open_hold");

    private static final ResourceKey<LootTable> ORBITAL_SALVAGE_LOOT = ResourceKey.create(
            Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "chests/orbital_salvage_pod"));
    private static final SoundEvent DROP_POD_SLAM_SFX = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "drop_pod_slam"));

    private static final int IMPACT_DURATION_TICKS = 12;        // 0.6s shock compression
    private static final int POST_LOOT_DESPAWN_TICKS = 1200;    // 60s opened husk after looting
    private static final int NON_CARGO_DESPAWN_TICKS = 6000;    // 5 min for player/squad pods

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private float startY = 0.0F;
    private int descentDurationTicks = 85;
    private int elapsedFallTicks = 0;
    private int impactTimer = 0;
    private int openedTimer = 0;
    private int supplyRole = 0; // 0 = ammo/repair, 1 = capacitor/shield
    private boolean squadSpawned = false;

    public DropPodEntity(EntityType<? extends DropPodEntity> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
        this.noPhysics = true;
    }

    public static String normalizeVariant(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case VARIANT_AEGIS -> VARIANT_AEGIS;
            case VARIANT_RUST -> VARIANT_RUST;
            case VARIANT_SUPPLY -> VARIANT_SUPPLY;
            default -> fallback;
        };
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_VARIANT, VARIANT_AEGIS);
        builder.define(DATA_POD_STATE, PodState.FALLING.ordinal());
        builder.define(DATA_POD_MODE, PodMode.LOOT_POD.ordinal());
        builder.define(DATA_IS_CARGO, false);
        builder.define(DATA_LOOTED, false);
        builder.define(DATA_TARGET_Y, 64.0F);
    }

    public String getVariant() { return entityData.get(DATA_VARIANT); }
    public void setVariant(String variant) { entityData.set(DATA_VARIANT, normalizeVariant(variant, VARIANT_AEGIS)); }

    public PodState getPodState() { return PodState.byOrdinal(entityData.get(DATA_POD_STATE)); }
    public void setPodState(PodState state) { entityData.set(DATA_POD_STATE, state.ordinal()); }

    public PodMode getPodMode() { return PodMode.byOrdinal(entityData.get(DATA_POD_MODE)); }
    public void setPodMode(PodMode mode) { entityData.set(DATA_POD_MODE, mode.ordinal()); }

    public boolean isCargo() { return entityData.get(DATA_IS_CARGO); }
    public void setCargo(boolean cargo) { entityData.set(DATA_IS_CARGO, cargo); }

    public boolean isLooted() { return entityData.get(DATA_LOOTED); }
    public void setLooted(boolean looted) { entityData.set(DATA_LOOTED, looted); }

    public float getTargetY() { return entityData.get(DATA_TARGET_Y); }
    public void setTargetY(float targetY) { entityData.set(DATA_TARGET_Y, targetY); }

    public void setSupplyRole(int supplyRole) { this.supplyRole = supplyRole; }

    public void configureDrop(String variant, PodMode mode, boolean cargo, float startY, float targetY, int descentTicks) {
        setVariant(variant);
        setPodMode(mode);
        setCargo(cargo);
        setLooted(false);
        setPodState(PodState.FALLING);
        this.startY = startY;
        setTargetY(targetY);
        this.descentDurationTicks = Math.max(20, descentTicks);
        this.elapsedFallTicks = 0;
        this.impactTimer = 0;
        this.openedTimer = 0;
        this.squadSpawned = false;
        this.setPos(getX(), startY, getZ());
    }

    @Override
    public void tick() {
        super.tick();
        if (this.startY == 0.0F) {
            this.startY = (float) getY();
        }
        if (level().isClientSide) {
            tickClientParticles();
            return;
        }
        if (!(level() instanceof ServerLevel sl)) return;

        switch (getPodState()) {
            case FALLING -> tickFalling(sl);
            case IMPACT -> tickImpact(sl);
            case OPENED -> tickOpened(sl);
        }
    }

    private void tickFalling(ServerLevel sl) {
        elapsedFallTicks++;
        float targetY = getTargetY();
        float progress = Mth.clamp((float) elapsedFallTicks / Math.max(1, descentDurationTicks), 0.0F, 1.0F);
        // Smooth ease-in drop that accelerates dramatically into impact
        float eased = (getPodMode() == PodMode.SITE02_SHAFT)
                ? (0.28F * progress + 0.72F * progress * progress)
                : (progress * progress);
        double nextY = Mth.lerp(eased, startY, targetY);
        double dy = nextY - getY();

        setDeltaMovement(0.0D, Math.min(0.0D, dy), 0.0D);
        setPos(getX(), Math.max(targetY, nextY), getZ());
        this.hasImpulse = true;

        for (Entity passenger : getPassengers()) {
            passenger.fallDistance = 0.0F;
        }

        if (elapsedFallTicks % 2 == 0) {
            sl.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                    getX(), getY() + 2.4D, getZ(), 2, 0.25D, 0.35D, 0.25D, 0.02D);
            sl.sendParticles(ParticleTypes.FLAME,
                    getX(), getY() + 0.1D, getZ(), 3, 0.35D, 0.2D, 0.35D, 0.015D);
        }
        if (elapsedFallTicks == 1 || elapsedFallTicks % 25 == 0) {
            sl.playSound(null, blockPosition(), SoundEvents.ELYTRA_FLYING, SoundSource.AMBIENT, 1.1F, 0.55F);
        }

        if (progress >= 1.0F || getY() <= targetY + 0.05D) {
            triggerImpact(sl, targetY);
        }
    }

    private void triggerImpact(ServerLevel sl, float targetY) {
        setPos(getX(), targetY, getZ());
        setDeltaMovement(Vec3.ZERO);
        setPodState(PodState.IMPACT);
        this.impactTimer = IMPACT_DURATION_TICKS;

        BlockPos landPos = blockPosition();
        BlockState ground = sl.getBlockState(landPos.below());
        if (ground.isAir()) ground = Blocks.DEEPSLATE.defaultBlockState();

        // ZERO level.explode()! Pure VFX + sound + rock debris burst.
        sl.playSound(null, landPos, DROP_POD_SLAM_SFX, SoundSource.BLOCKS, 2.6F, 1.0F);
        sl.playSound(null, landPos, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.BLOCKS, 0.45F, 0.55F);

        sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                getX(), getY() + 0.3D, getZ(), 42, 1.2D, 0.4D, 1.2D, 0.22D);
        sl.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                getX(), getY() + 0.7D, getZ(), 18, 1.4D, 0.4D, 1.4D, 0.06D);
        sl.sendParticles(ParticleTypes.CLOUD,
                getX(), getY() + 0.4D, getZ(), 26, 1.8D, 0.35D, 1.8D, 0.09D);
        sl.sendParticles(ParticleTypes.FLAME,
                getX(), getY() + 0.3D, getZ(), 12, 0.9D, 0.3D, 0.9D, 0.08D);

        // Eject rider safely to a verified collision-free spot with brief damage/fall immunity
        List<Entity> riders = new ArrayList<>(getPassengers());
        ejectPassengers();
        for (Entity rider : riders) {
            rider.fallDistance = 0.0F;
            Vec3 safe = findSafeEjectionPos(sl, targetY);
            if (rider instanceof ServerPlayer sp) {
                sp.teleportTo(sl, safe.x, safe.y, safe.z, sp.getYRot(), sp.getXRot());
                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.landed"), true);
            } else {
                rider.setPos(safe.x, safe.y, safe.z);
            }
        }

        // Support squad pods deploy 2 Aegis tactical guards each (2 pods -> 4 guards total!)
        if (!squadSpawned && getPodMode() == PodMode.SUPPORT_SQUAD && !isCargo() && VARIANT_AEGIS.equals(getVariant())) {
            squadSpawned = true;
            EasyNpcCompat.spawnDropPodSquad(sl, landPos, 2);
        }
    }

    private void tickImpact(ServerLevel sl) {
        impactTimer--;
        if (impactTimer % 3 == 0) {
            sl.sendParticles(ParticleTypes.CLOUD,
                    getX(), getY() + 0.4D, getZ(), 6, 1.2D, 0.25D, 1.2D, 0.03D);
        }
        if (impactTimer <= 0) {
            setPodState(PodState.OPENED);
            openedTimer = 0;
            sl.playSound(null, blockPosition(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.2F, 0.9F);
            sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 0.78F);
            sl.playSound(null, blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 0.85F);
        }
    }

    private void tickOpened(ServerLevel sl) {
        openedTimer++;
        // Tall drifting beacon smoke plume while cargo/loot pod remains unopened
        if (isCargo() && !isLooted() && openedTimer % 20 == 0) {
            double cx = getX();
            double cy = getY() + 2.6D;
            double cz = getZ();
            for (ServerPlayer sp : sl.players()) {
                if (sp.distanceToSqr(this) > 128.0D * 128.0D) continue;
                sl.sendParticles(sp, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true,
                        cx, cy, cz, 2, 0.2D, 0.4D, 0.2D, 0.045D);
                sl.sendParticles(sp, ParticleTypes.END_ROD, true,
                        cx, cy + 4.0D, cz, 1, 0.08D, 2.0D, 0.08D, 0.005D);
            }
        }
        if (isCargo()) {
            if (isLooted() && openedTimer >= POST_LOOT_DESPAWN_TICKS) {
                discard();
            }
        } else if (openedTimer >= NON_CARGO_DESPAWN_TICKS) {
            discard();
        }
    }

    private void tickClientParticles() {
        if (getPodState() == PodState.FALLING && tickCount % 2 == 0) {
            level().addParticle(ParticleTypes.SMOKE, getX(), getY() + 2.3D, getZ(), 0.0D, 0.08D, 0.0D);
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(level() instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.CONSUME;
        }
        if (getPodState() != PodState.OPENED || !isCargo()) {
            return InteractionResult.PASS;
        }
        if (isLooted()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.empty"), true);
            return InteractionResult.CONSUME;
        }

        setLooted(true);
        openedTimer = 0;
        List<ItemStack> loot = buildPodLoot(sl, sp);
        for (ItemStack stack : loot) {
            if (stack.isEmpty()) continue;
            if (!sp.getInventory().add(stack)) {
                ItemEntity ie = new ItemEntity(sl, getX(), getY() + 1.2D, getZ(), stack);
                sl.addFreshEntity(ie);
            }
        }
        sp.inventoryMenu.broadcastChanges();
        sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 0.9F);
        sl.playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.85F, 1.4F);
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 1.3D, getZ(), 14, 0.5D, 0.5D, 0.5D, 0.04D);
        sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.looted"), true);
        return InteractionResult.CONSUME;
    }

    private List<ItemStack> buildPodLoot(ServerLevel sl, ServerPlayer sp) {
        List<ItemStack> out = new ArrayList<>();
        if (getPodMode() == PodMode.SUPPORT_SQUAD) {
            if (supplyRole == 0) {
                out.add(new ItemStack(BaseNexusMod.CORE_REPAIR_KIT.get()));
                out.add(new ItemStack(Items.GOLDEN_CARROT, 4));
                out.add(new ItemStack(Items.GOLDEN_APPLE, 2));
                addOptionalItem(out, "tacz:ammo_box", 2);
            } else {
                out.add(new ItemStack(BaseNexusMod.EMERGENCY_SPARK_CAPACITOR.get()));
                out.add(new ItemStack(BaseNexusMod.CRYO_CHARGE.get(), 2));
                out.add(new ItemStack(BaseNexusMod.NEXUS_CAPACITOR_ITEM.get()));
                out.add(new ItemStack(BaseNexusMod.BIO_FILTER_MASK.get()));
            }
            return out;
        }

        // LOOT_POD dedicated orbital salvage table (ZERO Site-01 dogtag leakage!)
        LootTable table = sl.getServer().reloadableRegistries().getLootTable(ORBITAL_SALVAGE_LOOT);
        LootParams params = new LootParams.Builder(sl)
                .withParameter(LootContextParams.ORIGIN, position())
                .withParameter(LootContextParams.THIS_ENTITY, sp)
                .create(LootContextParamSets.CHEST);
        out.addAll(table.getRandomItems(params));
        addOptionalItem(out, "tacz:ammo_box", 1);
        return out;
    }

    private static void addOptionalItem(List<ItemStack> out, String id, int count) {
        Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(id)).orElse(Items.AIR);
        if (item != Items.AIR) {
            out.add(new ItemStack(item, count));
        }
    }

    private Vec3 findSafeEjectionPos(ServerLevel sl, float targetY) {
        double[] radii = {1.65D, 2.45D};
        float baseYaw = getYRot() * Mth.DEG_TO_RAD;
        for (double r : radii) {
            for (int step = 0; step < 8; step++) {
                double angle = baseYaw + step * (Math.PI * 0.25D);
                double ex = getX() - Math.sin(angle) * r;
                double ez = getZ() + Math.cos(angle) * r;
                BlockPos bp = BlockPos.containing(ex, targetY + 0.1D, ez);
                if (!sl.isLoaded(bp)) continue;
                boolean headClear = sl.getBlockState(bp).getCollisionShape(sl, bp).isEmpty()
                        && sl.getBlockState(bp.above()).getCollisionShape(sl, bp.above()).isEmpty();
                boolean floorSolid = !sl.getBlockState(bp.below()).getCollisionShape(sl, bp.below()).isEmpty();
                if (!headClear || !floorSolid) continue;
                net.minecraft.world.phys.AABB probe = new net.minecraft.world.phys.AABB(
                        ex - 0.35D, targetY + 0.1D, ez - 0.35D, ex + 0.35D, targetY + 1.8D, ez + 0.35D);
                boolean hitsPod = !sl.getEntitiesOfClass(DropPodEntity.class, probe, p -> p != this).isEmpty();
                if (!hitsPod) {
                    return new Vec3(ex, targetY + 0.05D, ez);
                }
            }
        }
        // Safe vertical fallback above pod roof
        return new Vec3(getX(), targetY + 2.95D, getZ());
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide && getPodState() == PodState.FALLING) {
            passenger.fallDistance = 0.0F;
            if (passenger instanceof net.minecraft.world.entity.LivingEntity le) {
                le.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160, 0, false, true));
                le.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 4, false, false));
            }
        }
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        callback.accept(passenger, getX(), getY() + 0.90D, getZ());
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && getPodState() == PodState.FALLING;
    }

    @Override
    public boolean dismountsUnderwater() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setVariant(tag.getString("Variant"));
        setPodState(PodState.byOrdinal(tag.getInt("PodState")));
        setPodMode(PodMode.byOrdinal(tag.getInt("PodMode")));
        setCargo(tag.getBoolean("IsCargo"));
        setLooted(tag.getBoolean("Looted"));
        setTargetY(tag.getFloat("TargetY"));
        this.startY = tag.contains("StartY") ? tag.getFloat("StartY") : (float) getY();
        this.descentDurationTicks = Math.max(20, tag.getInt("DescentDuration"));
        this.elapsedFallTicks = tag.getInt("ElapsedFallTicks");
        this.impactTimer = tag.getInt("ImpactTimer");
        this.openedTimer = tag.getInt("OpenedTimer");
        this.supplyRole = tag.getInt("SupplyRole");
        this.squadSpawned = tag.getBoolean("SquadSpawned");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Variant", getVariant());
        tag.putInt("PodState", getPodState().ordinal());
        tag.putInt("PodMode", getPodMode().ordinal());
        tag.putBoolean("IsCargo", isCargo());
        tag.putBoolean("Looted", isLooted());
        tag.putFloat("TargetY", getTargetY());
        tag.putFloat("StartY", startY);
        tag.putInt("DescentDuration", descentDurationTicks);
        tag.putInt("ElapsedFallTicks", elapsedFallTicks);
        tag.putInt("ImpactTimer", impactTimer);
        tag.putInt("OpenedTimer", openedTimer);
        tag.putInt("SupplyRole", supplyRole);
        tag.putBoolean("SquadSpawned", squadSpawned);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "pod_controller", 2, state -> switch (getPodState()) {
            case FALLING -> state.setAndContinue(DESCENT_ANIM);
            case IMPACT -> state.setAndContinue(IMPACT_ANIM);
            case OPENED -> state.setAndContinue(OPEN_HOLD_ANIM);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
