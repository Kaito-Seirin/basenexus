package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.menu.RadarMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class SensorRadarBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider, IMultiblockMaster {
    private static final RawAnimation ANIM_SCAN = RawAnimation.begin().thenLoop("animation.sensor_radar.scan");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    private int hostileCount = 0;
    private int intruderPlayers = 0;
    private int allyCount = 0;
    private int scanRadius = 88;
    private int waveDirIndex = -1; // 0..7 compass octant, -1 = none
    private int sporeCount = 0;
    private int filterMode = 0; // 0 = All, 1 = Players, 2 = Hostiles
    private boolean sirenEnabled = true;
    private boolean coreLinked = false;
    private int poiType = 0; // 0 = None, 1 = Blueprint Cache, 2 = Rare Parts
    private int poiX = 0;
    private int poiZ = 0;
    private int nearestHostileDist = 0;
    private int waveEtaSec = 0;
    private long lastPingTick = -200L;

    private long lastAlarmTick = -200L;
    private long lastAlertBroadcastTick = -400L;
    private long lastDroneDeployTick = -900L;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int idx) {
            return switch (idx) {
                case 0 -> hostileCount;
                case 1 -> intruderPlayers;
                case 2 -> allyCount;
                case 3 -> scanRadius;
                case 4 -> waveDirIndex;
                case 5 -> sporeCount;
                case 6 -> filterMode;
                case 7 -> sirenEnabled ? 1 : 0;
                case 8 -> coreLinked ? 1 : 0;
                case 9 -> poiType;
                case 10 -> poiX;
                case 11 -> poiZ;
                case 12 -> nearestHostileDist;
                case 13 -> waveEtaSec;
                default -> 0;
            };
        }

        @Override
        public void set(int idx, int val) {}

        @Override
        public int getCount() { return 14; }
    };

    public SensorRadarBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SENSOR_RADAR_BE.get(), pos, state);
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 1, 0, 0, 1);
        for (int dy = 1; dy <= 3; dy++) {
            BlockPos dp = worldPosition.above(dy);
            BlockState bs = sl.getBlockState(dp);
            if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
                sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                    dummy.setMasterPos(worldPosition);
                }
                dummyPositions.add(dp.immutable());
            }
        }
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
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            sp.openMenu(this, worldPosition);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static final VoxelShape BASE_RIM_SHAPE = Block.box(0, 0, 0, 16, 7, 16);
    private static final VoxelShape MAST_SHAPE = Block.box(3, 0, 3, 13, 16, 13);
    private static final VoxelShape HEAD_SHAPE = Block.box(1, 0, 1, 15, 16, 15);
    private static final VoxelShape TOP_SHAPE = Block.box(2, 0, 2, 14, 6, 14);

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        int dy = dummyPos.getY() - worldPosition.getY();
        if (dy == 0) return BASE_RIM_SHAPE;
        if (dy == 1) return MAST_SHAPE;
        if (dy == 2) return HEAD_SHAPE;
        return TOP_SHAPE;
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
    public BaseCoreBlockEntity findLinkedCore() {
        if (level == null) return null;
        return PowerPylonBlockEntity.findReachableCore(level, worldPosition);
    }

    public void handleRadarAction(ServerPlayer player, int actionId) {
        if (!(level instanceof ServerLevel sl)) return;
        switch (actionId) {
            case 1 -> {
                filterMode = (filterMode + 1) % 3;
                setChanged();
            }
            case 2 -> {
                sirenEnabled = !sirenEnabled;
                setChanged();
            }
            case 3 -> {
                BaseCoreBlockEntity core = findLinkedCore();
                int cost = 500;
                if (!player.isCreative()) {
                    if (core == null || core.getEnergyStored() < cost) {
                        player.displayClientMessage(Component.literal("§c[Радар] Недостаточно энергии в Ядре (нужно 500 FE)!"), true);
                        return;
                    }
                    core.drawEnergy(cost);
                }
                AABB area = new AABB(worldPosition).inflate(Math.max(32, scanRadius));
                int marked = 0;
                for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, area)) {
                    if (!le.isAlive()) continue;
                    boolean isThreatPlayer = (le instanceof Player p) && (core == null || !core.isOwnerOrAlly(p.getUUID()));
                    boolean isEnemy = le instanceof Enemy;
                    if (filterMode == 1 && !isThreatPlayer) continue;
                    if (filterMode == 2 && !isEnemy) continue;
                    if (filterMode == 0 && !isThreatPlayer && !isEnemy) continue;
                    le.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
                    marked++;
                }
                sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.9F, 1.4F);
                player.displayClientMessage(Component.literal("§b[Радар] §aПодсветка целей: §e" + marked), true);
            }
            case 4 -> {
                BaseCoreBlockEntity core = findLinkedCore();
                int cost = 300;
                if (!player.isCreative()) {
                    if (core == null || core.getEnergyStored() < cost) {
                        player.displayClientMessage(Component.literal("§c[Радар] Нужно 300 FE для поиска сигнала!"), true);
                        return;
                    }
                    core.drawEnergy(cost);
                }
                generatePoiSignal(sl, player);
            }
        }
    }

    private void generatePoiSignal(ServerLevel sl, @Nullable ServerPlayer requester) {
        double angle = sl.random.nextDouble() * Math.PI * 2.0D;
        int dist = 500 + sl.random.nextInt(1001);
        poiX = worldPosition.getX() + (int) Math.round(Math.cos(angle) * dist);
        poiZ = worldPosition.getZ() + (int) Math.round(Math.sin(angle) * dist);
        poiType = sl.random.nextBoolean() ? 1 : 2;
        setChanged();

        String label = poiType == 1 ? "Схрон с чертежами" : "Редкие детали";
        sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 1.0F, 1.3F);
        if (requester != null) {
            requester.displayClientMessage(Component.literal("§b[Радар] §aОбнаружен сигнал: §e" + label + " §f[" + poiX + ", " + poiZ + "]"), true);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "radar_ctrl", 5, s -> s.setAndContinue(ANIM_SCAN)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, SensorRadarBlockEntity be) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 20L != 0L) return;

        BaseCoreBlockEntity core = be.findLinkedCore();
        be.coreLinked = core != null;
        int r = (core != null ? core.getShieldRadius() : 16) + 72;
        be.scanRadius = r;

        AABB area = new AABB(pos).inflate(r);
        int hostiles = 0;
        int spores = 0;
        int intruders = 0;
        int allies = 0;
        double sumDx = 0;
        double sumDz = 0;
        Player nearestIntruder = null;
        double nearestDistSq = Double.MAX_VALUE;
        double nearestHostileSq = Double.MAX_VALUE;

        for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, area)) {
            if (!le.isAlive()) continue;
            if (le instanceof Player p) {
                if (core != null && core.isOwnerOrAlly(p.getUUID())) {
                    allies++;
                    // Auto-summon evac/combat drones on critical player HP (<30%)
                    if (p.getHealth() <= p.getMaxHealth() * 0.30F && sl.getGameTime() - be.lastDroneDeployTick >= 900L) {
                        be.deployEmergencyDrones(sl, p, core);
                    }
                } else {
                    intruders++;
                    double dSq = p.blockPosition().distSqr(pos);
                    if (dSq < nearestDistSq) {
                        nearestDistSq = dSq;
                        nearestIntruder = p;
                    }
                }
            } else if (le instanceof Enemy || ModIntegrations.isSporeEntity(le)) {
                hostiles++;
                if (ModIntegrations.isSporeEntity(le)) spores++;
                sumDx += le.getX() - (pos.getX() + 0.5D);
                sumDz += le.getZ() - (pos.getZ() + 0.5D);
                double hSq = le.blockPosition().distSqr(pos);
                if (hSq < nearestHostileSq) nearestHostileSq = hSq;
            }
        }

        be.hostileCount = hostiles;
        be.sporeCount = spores;
        be.intruderPlayers = intruders;
        be.allyCount = allies;
        if (nearestHostileSq < Double.MAX_VALUE) {
            be.nearestHostileDist = (int) Math.round(Math.sqrt(nearestHostileSq));
            be.waveEtaSec = Math.max(1, Math.round(be.nearestHostileDist / 4.2F));
            if (sl.getGameTime() - be.lastPingTick >= 200L) {
                be.lastPingTick = sl.getGameTime();
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.75F, 1.6F);
            }
        } else {
            be.nearestHostileDist = 0;
            be.waveEtaSec = 0;
        }
        if (hostiles > 0 && (Math.abs(sumDx) > 0.1 || Math.abs(sumDz) > 0.1)) {
            double deg = Math.toDegrees(Math.atan2(sumDz, sumDx)); // 0=E, 90=S, -90=N, 180=W
            // Map to 0=N, 1=NE, 2=E, 3=SE, 4=S, 5=SW, 6=W, 7=NW
            int oct = (int) Math.round((deg + 90.0D) / 45.0D);
            be.waveDirIndex = Math.floorMod(oct, 8);
        } else {
            be.waveDirIndex = -1;
        }

        if (be.poiType == 0 && sl.getGameTime() % 1200L == 0L) {
            be.generatePoiSignal(sl, null);
        }

        if (be.sirenEnabled && intruders > 0 && sl.getGameTime() - be.lastAlarmTick >= 140L) {
            be.lastAlarmTick = sl.getGameTime();
            sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.1F, 1.0F);
        }

        if (be.sirenEnabled && nearestIntruder != null && core != null && sl.getGameTime() - be.lastAlertBroadcastTick >= 300L) {
            be.lastAlertBroadcastTick = sl.getGameTime();
            int dist = (int) Math.round(Math.sqrt(nearestDistSq));
            Component alert = Component.literal("§c[Радар] Нарушитель §e" + nearestIntruder.getScoreboardName()
                    + " §cв секторе [" + nearestIntruder.getBlockX() + ", " + nearestIntruder.getBlockY() + ", " + nearestIntruder.getBlockZ()
                    + "] §7(" + dist + "м)");
            for (ServerPlayer sp : sl.players()) {
                if (core.isOwnerOrAlly(sp.getUUID())) {
                    sp.sendSystemMessage(alert);
                }
            }
        }
    }

    private void deployEmergencyDrones(ServerLevel sl, Player p, @Nullable BaseCoreBlockEntity core) {
        if (core != null && core.getEnergyStored() >= 400) {
            core.drawEnergy(400);
        }
        lastDroneDeployTick = sl.getGameTime();
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 160, 1));
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 200, 1));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 0));

        // Spawn 2 Nexus Support/Combat Drones
        for (int i = 0; i < 2; i++) {
            Allay drone = EntityType.ALLAY.create(sl);
            if (drone != null) {
                drone.moveTo(p.getX() + (i == 0 ? -1.2 : 1.2), p.getY() + 1.8, p.getZ(), 0, 0);
                drone.setCustomName(Component.literal("§bДрон Нексуса"));
                drone.setCustomNameVisible(true);
                drone.addEffect(new MobEffectInstance(MobEffects.GLOWING, 300, 0, false, false));
                sl.addFreshEntity(drone);
            }
        }

        // Strike up to 3 nearby hostiles around the injured player
        int struck = 0;
        for (LivingEntity enemy : sl.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(8.0D))) {
            if ((enemy instanceof Enemy || ModIntegrations.isSporeEntity(enemy)) && enemy.isAlive()) {
                enemy.hurt(sl.damageSources().magic(), 6.0F);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, enemy.getX(), enemy.getY() + 1.0, enemy.getZ(), 10, 0.3, 0.4, 0.3, 0.05);
                if (++struck >= 3) break;
            }
        }
        sl.playSound(null, p.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.3F);
        if (p instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.literal("§b[Радар] §aКритический HP! Вызваны боевые/эвакуационные дроны Нексуса!"), true);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putInt("FilterMode", filterMode);
        tag.putBoolean("SirenEnabled", sirenEnabled);
        tag.putInt("PoiType", poiType);
        tag.putInt("PoiX", poiX);
        tag.putInt("PoiZ", poiZ);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
        filterMode = tag.getInt("FilterMode");
        if (tag.contains("SirenEnabled")) sirenEnabled = tag.getBoolean("SirenEnabled");
        poiType = tag.getInt("PoiType");
        poiX = tag.getInt("PoiX");
        poiZ = tag.getInt("PoiZ");
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.basenexus.sensor_radar");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new RadarMenu(id, inv, this);
    }
}
