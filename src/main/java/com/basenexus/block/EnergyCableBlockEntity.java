package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.BooleanSupplier;

public class EnergyCableBlockEntity extends BlockEntity {
    public static final int CAPACITY = 32_000;
    public static final int TRANSFER_RATE = 32_000;
    private static final int MAX_BFS_NODES = 192;

    private static final class CableEnergyStorage extends EnergyStorage {
        private final Runnable onChanged;
        private final BooleanSupplier canConduct;

        CableEnergyStorage(Runnable onChanged, BooleanSupplier canConduct) {
            super(CAPACITY, TRANSFER_RATE, TRANSFER_RATE);
            this.onChanged = onChanged;
            this.canConduct = canConduct;
        }

        @Override
        public boolean canReceive() {
            return canConduct.getAsBoolean() && super.canReceive();
        }

        @Override
        public boolean canExtract() {
            return canConduct.getAsBoolean() && super.canExtract();
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            if (!canConduct.getAsBoolean()) return 0;
            int res = super.receiveEnergy(toReceive, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            if (!canConduct.getAsBoolean()) return 0;
            int res = super.extractEnergy(toExtract, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        int extractInternal(int toExtract) {
            int extracted = Math.min(this.energy, Math.max(0, toExtract));
            if (extracted > 0) {
                this.energy -= extracted;
                onChanged.run();
            }
            return extracted;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final CableEnergyStorage storage = new CableEnergyStorage(this::setChanged, () -> !this.manuallyDeenergized);
    private int bfsCooldown = 0;
    private int shapeSyncCooldown = 0;
    private int spreadCheckCooldown = 0;
    private int drainCooldown = 0;
    private boolean myceliumInfected = false;
    private boolean manuallyDeenergized = false;
    private boolean hasConsumersInNetwork = false;
    private boolean hasCoresInNetwork = false;
    private final Set<BlockPos> pulledFromThisCycle = new HashSet<>();

    public EnergyCableBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_CABLE_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public boolean isMyceliumInfected() {
        return myceliumInfected;
    }

    public void setMyceliumInfected(boolean infected) {
        if (this.myceliumInfected != infected) {
            this.myceliumInfected = infected;
            markAndSync();
        }
    }

    public boolean isManuallyDeenergized() {
        return manuallyDeenergized;
    }

    public void setManuallyDeenergized(boolean deenergized) {
        if (this.manuallyDeenergized != deenergized) {
            this.manuallyDeenergized = deenergized;
            markAndSync();
        }
    }

    public boolean isBranchDeenergized(ServerLevel sl) {
        if (manuallyDeenergized) return true;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 96.0D);
        if (core != null && (!core.isCircuitEnabled(PowerCircuit.INDUSTRY) || core.isBlackoutActive())) {
            return true;
        }
        return storage.getEnergyStored() <= 0;
    }

    private void markAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyCableBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;

        // Self-heal visual cable arms / riser state for cables placed programmatically or in older worlds!
        if (be.shapeSyncCooldown <= 0) {
            be.shapeSyncCooldown = 40;
            if (state.getBlock() instanceof EnergyCableBlock) {
                BlockState expected = EnergyCableBlock.computeConnectedState(sl, pos, state);
                if (expected != state) {
                    sl.setBlock(pos, expected, Block.UPDATE_CLIENTS);
                }
            } else if (state.getBlock() instanceof UndergroundCableBlock) {
                boolean expectedRiser = UndergroundCableBlock.shouldBeRiser(sl, pos);
                if (state.getValue(UndergroundCableBlock.RISER) != expectedRiser) {
                    sl.setBlock(pos, state.setValue(UndergroundCableBlock.RISER, expectedRiser), Block.UPDATE_CLIENTS);
                }
            }
        } else {
            be.shapeSyncCooldown--;
        }

        // Mycelium infection drain (20% FE drain every 1s) & slow spread (every 10s)
        if (be.myceliumInfected) {
            if (++be.drainCooldown >= 20) {
                be.drainCooldown = 0;
                int stored = be.storage.getEnergyStored();
                if (stored > 0) {
                    int drain = Math.max(1, stored / 5);
                    be.storage.extractInternal(drain);
                }
            }
        }

        if (++be.spreadCheckCooldown >= 200) {
            be.spreadCheckCooldown = 0;
            tickMyceliumSpread(sl, pos, be);
        }

        if (be.manuallyDeenergized) {
            be.pulledFromThisCycle.clear();
            return;
        }

        // 1. Pull from adjacent producers; also pull from Relays/Capacitors if network has cores or consumers,
        // and from BaseCore if network has external consumers
        for (Direction dir : Direction.values()) {
            BlockPos adj = pos.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            BlockEntity adjBe = sl.getBlockEntity(adj);
            if (adjBe instanceof EnergyCableBlockEntity) continue;

            boolean isCore = adjBe instanceof BaseCoreBlockEntity;
            boolean isRelayOrCap = adjBe instanceof NexusCapacitorBlockEntity
                    || adjBe instanceof PowerRelayPoleBlockEntity
                    || adjBe instanceof PowerPylonBlockEntity;
            if (adjBe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null && sl.isLoaded(dummy.getMasterPos())) {
                BlockEntity mbe = sl.getBlockEntity(dummy.getMasterPos());
                if (mbe instanceof BaseCoreBlockEntity) {
                    isCore = true;
                } else if (mbe instanceof PowerRelayPoleBlockEntity || mbe instanceof PowerPylonBlockEntity) {
                    isRelayOrCap = true;
                }
            }

            if (isCore && !be.hasConsumersInNetwork) {
                continue;
            }
            if (isRelayOrCap && !be.hasConsumersInNetwork && !be.hasCoresInNetwork) {
                continue;
            }

            IEnergyStorage ext = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
            if (ext != null && ext.canExtract()) {
                int space = CAPACITY - be.storage.getEnergyStored();
                if (space > 0) {
                    int pulled = ext.extractEnergy(Math.min(space, TRANSFER_RATE), false);
                    if (pulled > 0) {
                        be.storage.receiveEnergy(pulled, false);
                        if (isCore || isRelayOrCap) {
                            be.pulledFromThisCycle.add(adj.immutable());
                            if (adjBe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                                be.pulledFromThisCycle.add(dummy.getMasterPos().immutable());
                            }
                        }
                    }
                }
            }
        }

        // 1b. Balance/push FE to adjacent EnergyCableBlockEntities with less stored energy
        // so FE physically flows through long cable chains (even beyond MAX_BFS_NODES)
        int myStored = be.storage.getEnergyStored();
        if (myStored > 1) {
            int cableMaxTransfer = be.myceliumInfected ? TRANSFER_RATE / 2 : TRANSFER_RATE;
            for (Direction dir : Direction.values()) {
                BlockPos adj = pos.relative(dir);
                if (!sl.isLoaded(adj)) continue;
                if (sl.getBlockEntity(adj) instanceof EnergyCableBlockEntity adjCable
                        && !adjCable.isRemoved()
                        && !adjCable.isManuallyDeenergized()) {
                    int adjStored = adjCable.storage.getEnergyStored();
                    int diff = myStored - adjStored;
                    if (diff > 1) {
                        int toPush = Math.min(cableMaxTransfer, diff / 2);
                        int accepted = adjCable.storage.receiveEnergy(toPush, false);
                        if (accepted > 0) {
                            be.storage.extractEnergy(accepted, false);
                            myStored = be.storage.getEnergyStored();
                            if (myStored <= 1) break;
                        }
                    }
                }
            }
        }

        if (be.bfsCooldown > 0) {
            be.bfsCooldown--;
            return;
        }
        be.bfsCooldown = 4;

        // 2. Discover connected cable/pole network via BFS
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(pos);
        queue.add(pos);

        List<BaseCoreBlockEntity> cores = new ArrayList<>();
        List<PowerPylonBlockEntity> pylons = new ArrayList<>();
        List<PowerRelayPoleBlockEntity> relayPoles = new ArrayList<>();
        List<NexusCapacitorBlockEntity> capacitors = new ArrayList<>();
        List<IEnergyStorage> externalTargets = new ArrayList<>();

        while (!queue.isEmpty() && visited.size() < MAX_BFS_NODES) {
            BlockPos cur = queue.poll();
            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                if (!visited.add(next) || !sl.isLoaded(next)) continue;

                BlockEntity nbe = sl.getBlockEntity(next);
                if (nbe instanceof EnergyCableBlockEntity cable && !cable.isRemoved() && !cable.isManuallyDeenergized()) {
                    queue.add(next);
                } else if (nbe instanceof PowerRelayPoleBlockEntity pole && !pole.isRemoved()) {
                    if (!be.pulledFromThisCycle.contains(next)) {
                        relayPoles.add(pole);
                    }
                    queue.add(next);
                } else if (nbe instanceof PowerPylonBlockEntity pylon && !pylon.isRemoved()) {
                    if (!be.pulledFromThisCycle.contains(next)) {
                        pylons.add(pylon);
                    }
                    queue.add(next);
                } else if (nbe instanceof NexusCapacitorBlockEntity cap && !cap.isRemoved()) {
                    if (!be.pulledFromThisCycle.contains(next)) {
                        capacitors.add(cap);
                    }
                } else if (nbe instanceof BaseCoreBlockEntity core && !core.isRemoved()) {
                    if (!be.pulledFromThisCycle.contains(next)) {
                        cores.add(core);
                    }
                } else if (nbe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    if (sl.isLoaded(mp)) {
                        BlockEntity mbe = sl.getBlockEntity(mp);
                        if (mbe instanceof BaseCoreBlockEntity core) {
                            if (!core.isRemoved() && !be.pulledFromThisCycle.contains(mp) && !cores.contains(core)) {
                                cores.add(core);
                            }
                        } else if (mbe instanceof PowerRelayPoleBlockEntity pole) {
                            if (!pole.isRemoved()) {
                                if (!be.pulledFromThisCycle.contains(mp) && !relayPoles.contains(pole)) {
                                    relayPoles.add(pole);
                                }
                                queue.add(next);
                            }
                        } else if (mbe instanceof PowerPylonBlockEntity pylon) {
                            if (!pylon.isRemoved() && !be.pulledFromThisCycle.contains(mp) && !pylons.contains(pylon)) {
                                pylons.add(pylon);
                            }
                        } else if (mbe != null && !(mbe instanceof RelicGeneratorBlockEntity)) {
                            IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, next, dir.getOpposite());
                            if (target != null && target.canReceive() && !externalTargets.contains(target)) {
                                externalTargets.add(target);
                            }
                        }
                    }
                } else {
                    IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, next, dir.getOpposite());
                    if (target != null && target.canReceive()) {
                        externalTargets.add(target);
                    }
                }
            }
        }

        be.hasConsumersInNetwork = !externalTargets.isEmpty();
        be.hasCoresInNetwork = !cores.isEmpty();

        if (be.storage.getEnergyStored() <= 0) {
            be.pulledFromThisCycle.clear();
            return;
        }

        int maxTransfer = be.myceliumInfected ? TRANSFER_RATE / 2 : TRANSFER_RATE;
        int available = Math.min(be.storage.getEnergyStored(), maxTransfer);
        if (be.myceliumInfected && available > 0) {
            int myceliumLoss = Math.max(1, available / 5);
            be.storage.extractInternal(myceliumLoss);
            available = Math.max(0, available - myceliumLoss);
        }

        // Priority 1: Consumers (Hangar, Radar, Depot, FloorPlate, Telemetry, Gates, Turrets, External machines)
        for (IEnergyStorage target : externalTargets) {
            if (available <= 0) break;
            int accepted = target.receiveEnergy(available, false);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }

        // Priority 2: Base Cores
        for (BaseCoreBlockEntity core : cores) {
            if (available <= 0) break;
            int accepted = core.receiveEnergy(available);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }

        // Priority 3: Overhead Poles (LV/MV/HV) & Pylons
        for (PowerRelayPoleBlockEntity pole : relayPoles) {
            if (available <= 0) break;
            int accepted = pole.getEnergyStorage().receiveEnergy(available, false);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }
        for (PowerPylonBlockEntity pylon : pylons) {
            if (available <= 0) break;
            int accepted = pylon.getEnergyStorage().receiveEnergy(available, false);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }

        // Priority 4: Capacitors
        for (NexusCapacitorBlockEntity cap : capacitors) {
            if (available <= 0) break;
            int accepted = cap.receiveClusterEnergy(available);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }

        be.pulledFromThisCycle.clear();
    }

    private static void tickMyceliumSpread(ServerLevel sl, BlockPos pos, EnergyCableBlockEntity be) {
        if (be.myceliumInfected) {
            if (sl.random.nextFloat() < 0.15F) {
                Direction dir = Direction.values()[sl.random.nextInt(Direction.values().length)];
                BlockPos adj = pos.relative(dir);
                if (sl.isLoaded(adj) && sl.getBlockEntity(adj) instanceof EnergyCableBlockEntity adjCable && !adjCable.isMyceliumInfected()) {
                    adjCable.setMyceliumInfected(true);
                }
            }
            return;
        }

        // Uninfected cable: check for nearby Spore/mycelium blocks or active Spore entities
        boolean sporeHazard = false;
        for (BlockPos check : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 2, 2))) {
            if (!sl.isLoaded(check)) continue;
            if (isMyceliumOrSporeBlock(sl.getBlockState(check))) {
                sporeHazard = true;
                break;
            }
        }
        if (!sporeHazard && ModIntegrations.hasSpore()) {
            List<LivingEntity> spores = sl.getEntitiesOfClass(LivingEntity.class, new AABB(pos).inflate(8.0D), ModIntegrations::isSporeEntity);
            if (!spores.isEmpty()) {
                sporeHazard = true;
            }
        }
        if (sporeHazard && sl.random.nextFloat() < 0.12F) {
            be.setMyceliumInfected(true);
            broadcastMyceliumCableWarning(sl, pos);
        }
    }

    private static final java.util.Map<net.minecraft.resources.ResourceKey<Level>, Long> LAST_MYCELIUM_VOICE_TICK =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long MYCELIUM_VOICE_COOLDOWN_TICKS = 2400L; // 2 minutes per dimension

    private static void broadcastMyceliumCableWarning(ServerLevel sl, BlockPos pos) {
        if (com.basenexus.prologue.PrologueSavedData.isPrologueActive(sl)) {
            return;
        }
        long now = sl.getGameTime();
        Long last = LAST_MYCELIUM_VOICE_TICK.get(sl.dimension());
        if (last != null && now - last < MYCELIUM_VOICE_COOLDOWN_TICKS && now >= last) {
            return;
        }
        LAST_MYCELIUM_VOICE_TICK.put(sl.dimension(), now);
        SelfDestructSequence.broadcastVoice(sl, pos, 48.0D, "basenexus.sd.voice.err_mycelium_cable");
    }

    private static boolean isMyceliumOrSporeBlock(BlockState bs) {
        if (bs.isAir()) return false;
        if (bs.is(Blocks.MYCELIUM)) return true;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
        if (id == null) return false;
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase();
        return (ns.equals("spore") || ns.equals("sporewithin"))
                && (path.contains("mycelium") || path.contains("biomass") || path.contains("fung") || path.contains("spore") || path.contains("growth") || path.contains("vein"));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", storage.getEnergyStored());
        tag.putBoolean("MyceliumInfected", myceliumInfected);
        tag.putBoolean("ManuallyDeenergized", manuallyDeenergized);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Energy")) {
            storage.setStoredEnergy(tag.getInt("Energy"));
        }
        myceliumInfected = tag.getBoolean("MyceliumInfected");
        manuallyDeenergized = tag.getBoolean("ManuallyDeenergized");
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
}
