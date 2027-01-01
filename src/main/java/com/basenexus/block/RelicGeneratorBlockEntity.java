package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ColdSweatCompat;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.item.BaseModuleItem.ModuleType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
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
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.*;

public class RelicGeneratorBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    private static final Map<Level, Set<BlockPos>> ACTIVE_RELICS = Collections.synchronizedMap(new WeakHashMap<>());
    public static final double CORE_TETHER_RANGE = 6.5D;
    public static final int CAPACITY = 50_000;
    public static final int MAX_EXTRACT = 10_000;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    private int lastFePerTick = 0;
    private Component statusText = Component.translatable("message.basenexus.relic.init");
    @Nullable
    private BlockPos tetherCorePos = null;

    private final class RelicEnergyStorage extends EnergyStorage {
        RelicEnergyStorage() {
            super(CAPACITY, 0, MAX_EXTRACT);
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) setChanged();
            return ext;
        }

        void addGenerated(int amount) {
            if (amount <= 0) return;
            int prev = this.energy;
            this.energy = Math.min(this.capacity, this.energy + amount);
            if (this.energy != prev) setChanged();
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final RelicEnergyStorage storage = new RelicEnergyStorage();

    public RelicGeneratorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.RELIC_GENERATOR_BE.get(), pos, state);
    }

    public RelicGeneratorBlock.RelicType getRelicType() {
        if (getBlockState().getBlock() instanceof RelicGeneratorBlock rgb) {
            return rgb.getRelicType();
        }
        return RelicGeneratorBlock.RelicType.RTG_CORE;
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public int getLastFePerTick() {
        return lastFePerTick;
    }

    public Component getStatusText() {
        return statusText;
    }

    @Nullable
    public BlockPos getTetherCorePos() {
        return tetherCorePos;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            ACTIVE_RELICS.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            Set<BlockPos> set = ACTIVE_RELICS.get(level);
            if (set != null) set.remove(worldPosition);
        }
        super.setRemoved();
    }

    public static List<BlockPos> getAllRelics(Level level) {
        Set<BlockPos> set = ACTIVE_RELICS.get(level);
        if (set == null || set.isEmpty()) return List.of();
        synchronized (set) {
            return new ArrayList<>(set);
        }
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        MultiblockHelper.disassembleBox(sl, dummyPositions);
        switch (getRelicType()) {
            case SOLAR_ARRAY -> MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 1, 0, 1, 1);
            case RTG_CORE -> MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 0, 0, 1, 0);
            case QUANTUM_TAP -> {
                // 2x2x3 multiblock: dx in [0..1], dy in [0..2], dz in [0..1]
                for (int dx = 0; dx <= 1; dx++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        for (int dz = 0; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            BlockPos dp = worldPosition.offset(dx, dy, dz);
                            BlockState bs = sl.getBlockState(dp);
                            if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
                                sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                                if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                                    dummy.setMasterPos(worldPosition);
                                }
                                dummyPositions.add(dp.immutable());
                            }
                        }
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
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    private static final VoxelShape SOLAR_PANEL_SHAPE = Block.box(0, 11, 0, 16, 14, 16);
    private static final VoxelShape SOLAR_CENTER_TOP_SHAPE = Shapes.or(
            Block.box(2, 0, 2, 14, 11, 14),
            SOLAR_PANEL_SHAPE
    );
    private static final VoxelShape RTG_SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        int dx = dummyPos.getX() - worldPosition.getX();
        int dy = dummyPos.getY() - worldPosition.getY();
        int dz = dummyPos.getZ() - worldPosition.getZ();
        return switch (getRelicType()) {
            case SOLAR_ARRAY -> {
                if (dy >= 1) {
                    yield (dx == 0 && dz == 0) ? SOLAR_CENTER_TOP_SHAPE : SOLAR_PANEL_SHAPE;
                }
                yield Shapes.block();
            }
            case RTG_CORE -> RTG_SHAPE;
            case QUANTUM_TAP -> Shapes.block();
        };
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level != null && !level.isClientSide) {
            sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level != null && level.isClientSide);
    }

    public void sendStatusMessage(Player player) {
        Component tetherInfo = Component.translatable(tetherCorePos != null ? "message.basenexus.relic.tether" : "message.basenexus.relic.need_cable");
        player.displayClientMessage(Component.translatable("message.basenexus.relic.status",
                Component.translatable(getRelicType().displayName), lastFePerTick,
                storage.getEnergyStored(), CAPACITY, statusText, tetherInfo), true);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, RelicGeneratorBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;
        if (!(state.getBlock() instanceof RelicGeneratorBlock rgb)) return;

        RelicGeneratorBlock.RelicType type = rgb.getRelicType();
        double mult = BaseNexusConfig.ENERGY_MULT.get() * BaseNexusConfig.RELIC_GEN_MULTIPLIER.get();
        int generated = 0;

        switch (type) {
            case SOLAR_ARRAY -> {
                boolean sky = sl.canSeeSky(pos.above(2));
                if (!sky) {
                    be.statusText = Component.translatable("message.basenexus.relic.no_sky");
                } else if (!sl.isDay()) {
                    generated = 0;
                    be.statusText = Component.translatable("message.basenexus.relic.night");
                } else {
                    int base = sl.isThundering() ? 45 : (sl.isRaining() ? 70 : 130);
                    generated = (int) Math.max(1, Math.round(base * mult));
                    be.statusText = Component.translatable(sl.isRaining() ? "message.basenexus.relic.cloudy" : "message.basenexus.relic.full_sun");
                }
            }
            case RTG_CORE -> {
                generated = (int) Math.max(1, Math.round(320.0D * mult));
                be.statusText = Component.translatable("message.basenexus.relic.rtg_active");
                if (sl.getGameTime() % 20L == 0L) {
                    AABB heatBox = new AABB(pos).inflate(6.0D);
                    for (Player p : sl.getEntitiesOfClass(Player.class, heatBox)) {
                        ColdSweatCompat.applyOverheatWave(p, 0.24F);
                    }
                    sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 2.05, pos.getZ() + 0.5, 1, 0.15, 0.05, 0.15, 0.01);
                }
            }
            case QUANTUM_TAP -> {
                BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, pos, 8.5D);
                if (core == null || core.isInoperable()) {
                    be.statusText = Component.translatable("message.basenexus.relic.need_t4_5");
                } else if (core.getTier() < 4) {
                    be.statusText = Component.translatable("message.basenexus.relic.need_t4", core.getTier());
                } else if (!core.hasModule(ModuleType.CRYO)) {
                    be.statusText = Component.translatable("message.basenexus.relic.need_cryo");
                } else {
                    int base = core.getTier() >= 5 ? 1350 : 950;
                    generated = (int) Math.max(1, Math.round(base * mult));
                    be.statusText = Component.translatable("message.basenexus.relic.quantum_ok", core.getTier());
                    if (sl.getGameTime() % 10L == 0L) {
                        sl.sendParticles(ParticleTypes.PORTAL, pos.getX() + 1.0, pos.getY() + 1.5, pos.getZ() + 1.0, 3, 0.3, 0.3, 0.3, 0.04);
                    }
                }
            }
        }

        be.lastFePerTick = generated;
        if (generated > 0) {
            be.storage.addGenerated(generated);
        }

        // Check free visual tether to Core within 6 blocks
        BaseCoreBlockEntity nearCore = BaseCoreRegistry.findNearestCore(sl, pos, CORE_TETHER_RANGE);
        BlockPos newTether = (nearCore != null && !nearCore.isInoperable()) ? nearCore.getBlockPos().immutable() : null;
        if (!Objects.equals(be.tetherCorePos, newTether)) {
            be.tetherCorePos = newTether;
            be.setChanged();
            sl.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }

        if (be.storage.getEnergyStored() <= 0) return;

        // 1. If tethered to Core (<= 6 blocks), push FE along visual tether directly to Core
        if (nearCore != null && !nearCore.isInoperable()) {
            int toPush = Math.min(MAX_EXTRACT, be.storage.getEnergyStored());
            int acc = nearCore.receiveEnergy(toPush);
            if (acc > 0) {
                be.storage.extractEnergy(acc, false);
            }
        }

        // 2. Physical cable/grid output from master & dummy faces
        if (be.storage.getEnergyStored() > 0) {
            be.pushToAdjacentTargets(sl, pos);
            for (BlockPos dp : be.dummyPositions) {
                if (be.storage.getEnergyStored() <= 0) break;
                if (sl.isLoaded(dp)) {
                    be.pushToAdjacentTargets(sl, dp);
                }
            }
        }
    }

    private void pushToAdjacentTargets(ServerLevel sl, BlockPos origin) {
        for (Direction dir : Direction.values()) {
            if (storage.getEnergyStored() <= 0) break;
            BlockPos adj = origin.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            BlockEntity adjBe = sl.getBlockEntity(adj);
            if (adjBe instanceof RelicGeneratorBlockEntity) continue;
            if (adjBe instanceof NexusDummyBlockEntity dummy && worldPosition.equals(dummy.getMasterPos())) continue;
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
            if (es != null && es.canReceive()) {
                int toSend = Math.min(MAX_EXTRACT, storage.getEnergyStored());
                int acc = es.receiveEnergy(toSend, false);
                if (acc > 0) storage.extractEnergy(acc, false);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", storage.getEnergyStored());
        MultiblockHelper.saveDummies(tag, dummyPositions);
        if (tetherCorePos != null) {
            tag.putInt("TetherX", tetherCorePos.getX());
            tag.putInt("TetherY", tetherCorePos.getY());
            tag.putInt("TetherZ", tetherCorePos.getZ());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Energy")) {
            storage.setStoredEnergy(tag.getInt("Energy"));
        }
        MultiblockHelper.loadDummies(tag, dummyPositions);
        if (tag.contains("TetherX")) {
            tetherCorePos = new BlockPos(tag.getInt("TetherX"), tag.getInt("TetherY"), tag.getInt("TetherZ"));
        } else {
            tetherCorePos = null;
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
        controllers.add(new AnimationController<>(this, "relic_ctrl", 5, state -> {
            String animName = "animation." + getRelicType().id + ".idle";
            return state.setAndContinue(RawAnimation.begin().thenLoop(animName));
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
