package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.capabilities.Capabilities;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Умный автоматический прокладчик физических энерголиний для дронов-строителей:
 * - Режим по умолчанию AUTO (0): выбирает подземный внутри базы / ЛЭП по рельефу / гибридный маршрут.
 * - Сначала сканирует СУЩЕСТВУЮЩИЕ опоры ЛЭП, пилоны и кабели, чтобы строить только недостающий сегмент-мост.
 * - Предоставляет чистый previewRoute(...) API для RtsBuilderScreen (безопасен и на клиенте, и на сервере).
 */
public final class AutoCableRouter {
    public static final int ROUTE_NONE = 0;
    public static final int ROUTE_AUTO = 0;
    public static final int ROUTE_UNDERGROUND = 1;
    public static final int ROUTE_OVERHEAD_POLES = 2;
    public static final int ROUTE_SURFACE_CABLE = 3;
    public static final int ROUTE_HYBRID = 4;

    private static final int FE_LOSS_PER_CABLE_BLOCK = 2;
    private static final int FE_LOSS_PER_POLE_SPAN = 4;
    private static final long ROUTE_RETRY_COOLDOWN_TICKS = 600L; // 30s cooldown prevents spam-stacking retries
    private static final int MAX_SURFACE_CLIMB_PER_STEP = 4;
    private static final Map<Level, Map<BlockPos, Long>> ROUTE_COOLDOWNS = new WeakHashMap<>();

    /**
     * Read-only preview result returned to RtsBuilderScreen / server diagnostics.
     */
    public record RoutePreview(
            int chosenMode,
            BlockPos startNode,
            BlockPos endpoint,
            List<BlockPos> cablePositions,
            List<BlockPos> polePositions,
            int estimatedFeDeltaPerTick,
            int existingNodesReused,
            boolean alreadyConnected,
            String summaryKey
    ) {
        public int totalBlocks() {
            return cablePositions.size() + polePositions.size();
        }

        public boolean isEmpty() {
            return cablePositions.isEmpty() && polePositions.isEmpty();
        }
    }

    private AutoCableRouter() {}

    private static boolean isProtectedObstacle(Level level, BlockPos p) {
        if (!level.isLoaded(p)) return true;
        if (level.getBlockEntity(p) != null) return true; // Never overwrite Create shafts/machines/chests/cores!
        BlockState st = level.getBlockState(p);
        return st.is(Blocks.BEDROCK) || st.is(Blocks.OBSIDIAN)
                || st.getBlock() instanceof BaseCoreBlock || st.getBlock() instanceof NexusDummyBlock;
    }

    private static boolean isNonSolidFoliage(Level level, BlockPos p, BlockState st) {
        if (st.isAir() || st.canBeReplaced()) return true;
        if (st.is(BlockTags.FLOWERS)
                || st.is(BlockTags.SMALL_FLOWERS)
                || st.is(BlockTags.TALL_FLOWERS)
                || st.is(BlockTags.WOOL_CARPETS)
                || st.is(Blocks.SNOW)) {
            return true;
        }
        return st.getCollisionShape(level, p).isEmpty();
    }

    private static boolean isConductorBe(@Nullable BlockEntity be) {
        return be instanceof EnergyCableBlockEntity
                || be instanceof PowerRelayPoleBlockEntity
                || be instanceof PowerPylonBlockEntity;
    }

    private static boolean isConductorBlockOrBe(Level level, BlockPos p) {
        if (!level.isLoaded(p)) return false;
        BlockState st = level.getBlockState(p);
        Block b = st.getBlock();
        if (b instanceof EnergyCableBlock
                || b instanceof UndergroundCableBlock
                || b instanceof PowerRelayPoleBlock
                || b instanceof PowerPylonBlock) {
            return true;
        }
        return isConductorBe(level.getBlockEntity(p));
    }

    private static boolean isSurfaceCableOrPole(Level level, BlockPos p) {
        if (!level.isLoaded(p)) return false;
        Block b = level.getBlockState(p).getBlock();
        return b instanceof EnergyCableBlock
                || b instanceof PowerRelayPoleBlock
                || b instanceof PowerPylonBlock;
    }

    /**
     * Walks DOWN from the motion-blocking heightmap past any placed cables, poles,
     * scaffolds, and foliage so routes NEVER stack vertically onto prior cables!
     */
    private static int findTerrainSurfaceY(Level level, int x, int z, int refY) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (Math.abs(y - refY) > 12) {
            y = refY;
        }
        for (int i = 0; i < 24 && y > level.getMinBuildHeight() + 1; i++) {
            BlockPos below = new BlockPos(x, y - 1, z);
            if (!level.isLoaded(below)) break;
            BlockState bst = level.getBlockState(below);
            Block bb = bst.getBlock();
            boolean passThrough = bst.isAir()
                    || bst.canBeReplaced()
                    || bb instanceof EnergyCableBlock
                    || bb instanceof PowerRelayPoleBlock
                    || bb instanceof PowerPylonBlock
                    || bb instanceof ConstructionScaffoldBlock
                    || isNonSolidFoliage(level, below, bst);
            if (passThrough) {
                y--;
                continue;
            }
            break;
        }
        return y;
    }

    /**
     * Exact cardinal block directly OUTSIDE a BaseCore's outer port_fe_n/s/e/w socket face
     * (T5 5x5 -> ±3 at dy=-1; T3-T4 3x3 -> ±2 at dy=-1; T0-T2 1x1 -> ±1 at dy=0).
     */
    private static BlockPos findCoreOuterPortStart(Level level, BlockPos corePos, BlockPos targetPos) {
        int halfSpan = 0;
        int portY = corePos.getY();
        if (level.isLoaded(corePos) && level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            int tier = core.getTier();
            if (tier >= 5) {
                halfSpan = 2;
                portY = corePos.getY() - 1;
            } else if (tier >= 3) {
                halfSpan = 1;
                portY = corePos.getY() - 1;
            }
        }
        int dx = targetPos.getX() - corePos.getX();
        int dz = targetPos.getZ() - corePos.getZ();
        int stepX = 0;
        int stepZ = 0;
        if (Math.abs(dx) >= Math.abs(dz)) {
            stepX = dx >= 0 ? 1 : -1;
        } else {
            stepZ = dz >= 0 ? 1 : -1;
        }
        int distOut = halfSpan + 1;
        BlockPos candidate = new BlockPos(corePos.getX() + stepX * distOut, portY, corePos.getZ() + stepZ * distOut);
        if (level.isLoaded(candidate) && isProtectedObstacle(level, candidate)) {
            BlockPos above = candidate.above();
            if (level.isLoaded(above) && !isProtectedObstacle(level, above)) {
                return above;
            }
        }
        return candidate;
    }

    private static boolean hasVerticalStackInColumn(Level level, BlockPos pos) {
        for (int dy = -2; dy <= 2; dy++) {
            if (dy == 0) continue;
            if (isSurfaceCableOrPole(level, pos.offset(0, dy, 0))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scans around the Core for unconnected powered structures and enqueues a smart power line for the first one found.
     * Note: throttled by DroneBuildQueue (every 100 ticks) — iterates loaded-chunk BlockEntities only.
     */
    public static int scanAndRouteUnconnected(ServerLevel sl, BaseCoreBlockEntity core, boolean creativeNearby) {
        BlockPos corePos = core.getBlockPos();
        int scanR = Math.min(64, Math.max(32, core.getShieldRadius() + 12));
        DroneBuildQueue queue = core.getDroneBuildQueue();
        List<BlockPos> queued = queue.getQueuedPositions();

        long now = sl.getGameTime();
        Map<BlockPos, Long> cooldowns = ROUTE_COOLDOWNS.computeIfAbsent(sl, k -> new HashMap<>());
        cooldowns.entrySet().removeIf(e -> e.getValue() <= now);

        int minCx = (corePos.getX() - scanR) >> 4;
        int maxCx = (corePos.getX() + scanR) >> 4;
        int minCz = (corePos.getZ() - scanR) >> 4;
        int maxCz = (corePos.getZ() + scanR) >> 4;
        int minY = corePos.getY() - 12;
        int maxY = corePos.getY() + 16;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = sl.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos bp = entry.getKey();
                    if (Math.abs(bp.getX() - corePos.getX()) > scanR
                            || Math.abs(bp.getZ() - corePos.getZ()) > scanR
                            || bp.getY() < minY || bp.getY() > maxY) {
                        continue;
                    }
                    BlockEntity be = entry.getValue();
                    if (be == null || be.isRemoved() || !isTargetStructure(sl, bp, be, corePos)) continue;

                    BlockPos targetPos = bp.immutable();
                    Long cdUntil = cooldowns.get(targetPos);
                    if (cdUntil != null && cdUntil > now) continue;

                    boolean alreadyQueued = false;
                    for (BlockPos qp : queued) {
                        if (qp.distSqr(targetPos) <= 9.0D) {
                            alreadyQueued = true;
                            break;
                        }
                        for (Direction dir : Direction.Plane.HORIZONTAL) {
                            if (qp.distSqr(targetPos.relative(dir)) <= 9.0D) {
                                alreadyQueued = true;
                                break;
                            }
                        }
                        if (alreadyQueued) break;
                    }
                    if (alreadyQueued) continue;

                    if (isConnectedToCore(sl, corePos, targetPos)) {
                        cooldowns.remove(targetPos);
                        continue;
                    }

                    BlockPos startNode = findNearestConnectedNode(sl, corePos, targetPos);
                    int chosenMode = chooseSmartMode(sl, startNode, corePos, targetPos, creativeNearby, core.getShieldRadius());
                    if (chosenMode == ROUTE_NONE) {
                        cooldowns.put(targetPos, now + ROUTE_RETRY_COOLDOWN_TICKS);
                        continue;
                    }
                    int added = routePowerLineFrom(sl, core, startNode, targetPos, chosenMode, creativeNearby);
                    cooldowns.put(targetPos, now + ROUTE_RETRY_COOLDOWN_TICKS);
                    if (added > 0) return added;
                }
            }
        }
        return 0;
    }

    private static boolean isTargetStructure(ServerLevel sl, BlockPos pos, BlockEntity be, BlockPos corePos) {
        if (pos.equals(corePos)) return false;
        if (be instanceof RelicGeneratorBlockEntity) {
            return pos.distSqr(corePos) > RelicGeneratorBlockEntity.CORE_TETHER_RANGE * RelicGeneratorBlockEntity.CORE_TETHER_RANGE;
        }
        if (be instanceof IEnergyPortMaster) {
            return true;
        }
        if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null && sl.isLoaded(dummy.getMasterPos())) {
            BlockEntity mbe = sl.getBlockEntity(dummy.getMasterPos());
            if (mbe instanceof IEnergyPortMaster portMaster && portMaster.isEnergyPortDummy(pos)) {
                return true;
            }
        }
        if (be instanceof DroneHangarBlockEntity
                || be instanceof SensorRadarBlockEntity
                || be instanceof SupplyDepotBlockEntity
                || be instanceof EnergyFloorPlateBlockEntity
                || be instanceof TelemetryMonitorBlockEntity
                || be instanceof ShieldGateBlockEntity
                || be instanceof HoloTacticalTableBlockEntity
                || be instanceof EnergyCollectorBlockEntity) {
            return true;
        }
        if (sl.getBlockState(pos).getBlock() instanceof TurretPedestalBlock) {
            return true;
        }
        if (be != null && !(be instanceof BaseCoreBlockEntity) && !(be instanceof NexusDummyBlockEntity)
                && !(be instanceof EnergyCableBlockEntity) && !(be instanceof PowerRelayPoleBlockEntity)
                && !(be instanceof PowerPylonBlockEntity) && !(be instanceof NexusCapacitorBlockEntity)) {
            return sl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, Direction.UP) != null;
        }
        return false;
    }

    private static boolean isTargetOrPort(BlockPos pos, BlockPos targetPos) {
        if (pos.equals(targetPos)) return true;
        for (Direction dir : Direction.values()) {
            if (pos.equals(targetPos.relative(dir))) return true;
        }
        return false;
    }

    private static boolean isEnergyPortAt(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof IEnergyPortMaster) return true;
        if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null && level.isLoaded(dummy.getMasterPos())) {
            BlockEntity mbe = level.getBlockEntity(dummy.getMasterPos());
            return mbe instanceof IEnergyPortMaster portMaster && portMaster.isEnergyPortDummy(pos);
        }
        return false;
    }

    @Nullable
    private static BlockPos findOpenPort(Level level, BlockPos start, BlockPos targetPos) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        boolean allowVertical = isEnergyPortAt(level, targetPos);
        Direction[] dirs = allowVertical ? Direction.values() : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction dir : dirs) {
            BlockPos port = targetPos.relative(dir);
            if (!level.isLoaded(port)) continue;
            BlockEntity be = level.getBlockEntity(port);
            boolean usable = (be instanceof EnergyCableBlockEntity)
                    || (!isProtectedObstacle(level, port) && isNonSolidFoliage(level, port, level.getBlockState(port)));
            if (!usable) continue;
            double dSq = port.distSqr(start);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = port.immutable();
            }
        }
        return best;
    }

    private record NetworkScanResult(boolean connected, BlockPos nearestNode, int nodesVisited) {}

    private static NetworkScanResult scanExistingNetwork(Level level, BlockPos corePos, BlockPos targetPos, int maxSteps) {
        if (corePos.distSqr(targetPos) <= 9.0D) {
            return new NetworkScanResult(true, corePos.immutable(), 1);
        }

        BlockPos best = corePos.immutable();
        double bestDistSq = corePos.distSqr(targetPos);

        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(corePos.immutable());
        queue.add(corePos.immutable());

        // Seed with core's immediate neighbors and nearby conductors (covers T5 5x5 outer ports at ±3!)
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos np = corePos.offset(dx, dy, dz);
                    if (!level.isLoaded(np)) continue;
                    BlockEntity nbe = level.getBlockEntity(np);
                    if (isConductorBe(nbe)) {
                        BlockPos imm = np.immutable();
                        if (visited.add(imm)) queue.add(imm);
                    }
                }
            }
        }

        // Also seed registered pylons/poles within quick reach of the core network so sparse grids are reused!
        for (PowerPylonBlockEntity pylon : BaseCoreRegistry.getPylons(level)) {
            BlockPos pp = pylon.getBlockPos();
            if (pp.distSqr(corePos) <= 18.0D * 18.0D && visited.add(pp)) {
                queue.add(pp);
            }
        }

        int steps = 0;
        while (!queue.isEmpty() && steps++ < maxSteps) {
            BlockPos cur = queue.poll();
            if (isTargetOrPort(cur, targetPos) || cur.distSqr(targetPos) <= 4.0D) {
                return new NetworkScanResult(true, cur.immutable(), visited.size());
            }
            double dSq = cur.distSqr(targetPos);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = cur.immutable();
            }

            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                if (!level.isLoaded(next)) continue;
                if (isTargetOrPort(next, targetPos)) {
                    return new NetworkScanResult(true, cur.immutable(), visited.size());
                }
                if (!visited.add(next.immutable())) continue;
                BlockEntity nbe = level.getBlockEntity(next);
                if (isConductorBe(nbe)) {
                    queue.add(next.immutable());
                } else if (nbe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    if (isTargetOrPort(mp, targetPos)) {
                        return new NetworkScanResult(true, cur.immutable(), visited.size());
                    }
                    if (level.isLoaded(mp) && level.getBlockEntity(mp) instanceof PowerRelayPoleBlockEntity && visited.add(mp)) {
                        queue.add(mp);
                    }
                }
            }

            BlockEntity curBe = level.getBlockEntity(cur);
            if (curBe instanceof PowerRelayPoleBlockEntity pole) {
                for (BlockPos linked : pole.getLinkedPoles()) {
                    if (visited.add(linked)) queue.add(linked);
                }
                for (BlockPos drop : pole.getCachedDropTargets()) {
                    if (isTargetOrPort(drop, targetPos) || drop.distSqr(targetPos) <= 2.5D) {
                        return new NetworkScanResult(true, cur.immutable(), visited.size());
                    }
                    if (level.isLoaded(drop) && level.getBlockEntity(drop) instanceof EnergyCableBlockEntity && visited.add(drop)) {
                        queue.add(drop);
                    }
                }
            }
        }

        // Check if an existing unlinked pole already stands close to the path between best and target — bridge from it!
        BlockPos localPole = findNearestLoadedPoleAlong(level, best, targetPos);
        if (localPole != null && localPole.distSqr(targetPos) < bestDistSq && localPole.distSqr(best) <= 40.0D * 40.0D) {
            // Only reuse if it's already part of the core graph or directly adjacent to visited nodes
            if (visited.contains(localPole)) {
                best = localPole;
            }
        }
        return new NetworkScanResult(false, best, visited.size());
    }

    @Nullable
    private static BlockPos findNearestLoadedPoleAlong(Level level, BlockPos start, BlockPos target) {
        BlockPos best = null;
        double bestSq = target.distSqr(start);
        for (BlockPos p : PowerRelayPoleBlockEntity.getAllPoles(level)) {
            if (!level.isLoaded(p)) continue;
            double d = p.distSqr(target);
            if (d < bestSq) {
                bestSq = d;
                best = p.immutable();
            }
        }
        return best;
    }

    public static boolean isConnectedToCore(ServerLevel sl, BlockPos corePos, BlockPos targetPos) {
        return scanExistingNetwork(sl, corePos, targetPos, 256).connected();
    }

    public static boolean isConnectedToCore(Level level, BlockPos corePos, BlockPos targetPos) {
        return scanExistingNetwork(level, corePos, targetPos, 256).connected();
    }

    public static BlockPos findNearestConnectedNode(ServerLevel sl, BlockPos corePos, BlockPos targetPos) {
        return scanExistingNetwork(sl, corePos, targetPos, 256).nearestNode();
    }

    public static BlockPos findNearestConnectedNode(Level level, BlockPos corePos, BlockPos targetPos) {
        return scanExistingNetwork(level, corePos, targetPos, 256).nearestNode();
    }

    public static int chooseSmartMode(ServerLevel sl, BlockPos start, BlockPos corePos, BlockPos targetPos, boolean creative) {
        int shieldR = 24;
        if (sl.isLoaded(corePos) && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            shieldR = core.getShieldRadius();
        }
        return chooseSmartMode(sl, start, corePos, targetPos, creative, shieldR);
    }

    public static int chooseSmartMode(Level level, BlockPos start, BlockPos corePos, BlockPos targetPos,
                                      boolean creative, int shieldRadius) {
        int dx = targetPos.getX() - start.getX();
        int dz = targetPos.getZ() - start.getZ();
        int dist = Math.max(Math.abs(dx), Math.abs(dz));
        if (dist <= 1 || dist > 96) return ROUTE_NONE;

        boolean underground = isUndergroundCore(level, corePos);
        boolean startInsideBase = start.distSqr(corePos) <= (double) shieldRadius * shieldRadius;
        boolean targetInsideBase = targetPos.distSqr(corePos) <= (double) shieldRadius * shieldRadius;
        int obstacles = countSurfaceObstacles(level, start, targetPos, underground);

        if (creative) {
            // Hybrid when crossing from inside a base dome out to distant terrain
            if (startInsideBase && !targetInsideBase && dist > 20) {
                return ROUTE_HYBRID;
            }
            if ((startInsideBase && targetInsideBase) || (obstacles > 0 && dist <= 40)) {
                return dist <= 12 && obstacles == 0 ? ROUTE_SURFACE_CABLE : ROUTE_UNDERGROUND;
            }
            if (dist > 16) return ROUTE_OVERHEAD_POLES;
            return ROUTE_SURFACE_CABLE;
        }

        // On client or when depot inventory isn't queried (non-ServerLevel), pick purely by topology
        if (!(level instanceof ServerLevel sl)) {
            if (startInsideBase && !targetInsideBase && dist > 20) return ROUTE_HYBRID;
            if ((startInsideBase && targetInsideBase) || (obstacles > 0 && dist <= 40)) {
                return dist <= 12 && obstacles == 0 ? ROUTE_SURFACE_CABLE : ROUTE_UNDERGROUND;
            }
            if (dist > 16) return ROUTE_OVERHEAD_POLES;
            return ROUTE_SURFACE_CABLE;
        }

        double depotRange = 64.0D;
        int surfaceCables = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.ENERGY_CABLE_ITEM.get());
        int ugCables = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.UNDERGROUND_CABLE_ITEM.get());
        int poles = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_POLE_WOODEN_ITEM.get())
                + SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_RELAY_POLE_ITEM.get())
                + SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.HV_TRANSMISSION_TOWER_ITEM.get());

        if (startInsideBase && !targetInsideBase && dist > 20 && ugCables >= 6 && poles >= 2) {
            return ROUTE_HYBRID;
        }
        if (dist <= 14 && obstacles == 0 && surfaceCables >= dist) {
            return ROUTE_SURFACE_CABLE;
        }
        if ((obstacles > 0 || (startInsideBase && targetInsideBase)) && ugCables >= Math.max(4, dist / 2)) {
            return ROUTE_UNDERGROUND;
        }
        if (dist <= 16 && obstacles == 0 && surfaceCables >= dist) {
            return ROUTE_SURFACE_CABLE;
        }
        if (dist > 16 && poles >= 2) {
            return ROUTE_OVERHEAD_POLES;
        }
        if (ugCables >= dist) {
            return ROUTE_UNDERGROUND;
        }
        if (surfaceCables >= dist) {
            return ROUTE_SURFACE_CABLE;
        }
        if (poles >= 2) {
            return ROUTE_OVERHEAD_POLES;
        }
        return ROUTE_NONE;
    }

    private static boolean isUndergroundCore(Level level, BlockPos corePos) {
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, corePos.getX(), corePos.getZ());
        return corePos.getY() < surfaceY - 3;
    }

    private static int findLocalFloorY(Level level, int x, int z, int refY) {
        int[] offsets = {0, 1, -1, 2, -2, 3, -3, 4, -4};
        for (int dy : offsets) {
            int y = refY + dy;
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.isLoaded(pos)) continue;
            BlockState st = level.getBlockState(pos);
            BlockPos below = pos.below();
            BlockState belowSt = level.getBlockState(below);
            if (!isProtectedObstacle(level, pos) && isNonSolidFoliage(level, pos, st)
                    && !belowSt.getCollisionShape(level, below).isEmpty()) {
                return y;
            }
        }
        return refY;
    }

    private static int countSurfaceObstacles(Level level, BlockPos start, BlockPos target, boolean underground) {
        int dx = target.getX() - start.getX();
        int dz = target.getZ() - start.getZ();
        int steps = Math.max(Math.abs(dx), Math.abs(dz));
        int count = 0;
        int curY = start.getY();
        for (int i = 2; i < steps - 1; i++) {
            double f = i / (double) steps;
            int x = (int) Math.round(start.getX() + dx * f);
            int z = (int) Math.round(start.getZ() + dz * f);
            int y = underground ? findLocalFloorY(level, x, z, curY)
                    : findTerrainSurfaceY(level, x, z, curY);
            curY = y;
            BlockPos surfacePos = new BlockPos(x, y, z);
            if (!level.isLoaded(surfacePos) || level.getBlockEntity(surfacePos) != null
                    || !isNonSolidFoliage(level, surfacePos, level.getBlockState(surfacePos))) {
                count++;
                continue;
            }
            BlockPos belowPos = surfacePos.below();
            BlockState belowSt = level.getBlockState(belowPos);
            if (level.getBlockEntity(belowPos) != null
                    || belowSt.getBlock() instanceof BaseCoreBlock
                    || belowSt.getBlock() instanceof NexusDummyBlock) {
                count++;
                continue;
            }
            if (Math.abs(y - start.getY()) > 4) {
                count++;
            }
        }
        return count;
    }

    private static Block chooseBestPoleBlock(Level level, BlockPos corePos, int dist, boolean creative) {
        if (creative || !(level instanceof ServerLevel sl)) {
            if (dist > 32) return BaseNexusMod.HV_TRANSMISSION_TOWER_BLOCK.get();
            if (dist > 16) return BaseNexusMod.POWER_RELAY_POLE_BLOCK.get();
            return BaseNexusMod.POWER_POLE_WOODEN_BLOCK.get();
        }
        double depotRange = 64.0D;
        if (dist > 32 && SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.HV_TRANSMISSION_TOWER_ITEM.get()) >= 2) {
            return BaseNexusMod.HV_TRANSMISSION_TOWER_BLOCK.get();
        }
        if (dist > 16 && SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_RELAY_POLE_ITEM.get()) >= 2) {
            return BaseNexusMod.POWER_RELAY_POLE_BLOCK.get();
        }
        if (SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_POLE_WOODEN_ITEM.get()) >= 2) {
            return BaseNexusMod.POWER_POLE_WOODEN_BLOCK.get();
        }
        return BaseNexusMod.POWER_RELAY_POLE_BLOCK.get();
    }

    // === Public Preview API for RtsBuilderScreen (safe on ClientLevel & ServerLevel) ===

    public static RoutePreview previewRoute(Level level, BlockPos corePos, BlockPos targetPos, int requestedMode) {
        int shieldR = 24;
        if (level.isLoaded(corePos) && level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            shieldR = core.getShieldRadius();
        }
        return previewRoute(level, corePos, targetPos, requestedMode, true, shieldR, 0);
    }

    public static RoutePreview previewRoute(Level level, BlockPos corePos, BlockPos targetPos,
                                            int requestedMode, boolean creative, int estimatedDrawFePerTick) {
        int shieldR = 24;
        if (level.isLoaded(corePos) && level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            shieldR = core.getShieldRadius();
        }
        return previewRoute(level, corePos, targetPos, requestedMode, creative, shieldR, estimatedDrawFePerTick);
    }

    public static RoutePreview previewRoute(Level level, BlockPos corePos, BlockPos targetPos,
                                            int requestedMode, boolean creative, int shieldRadius,
                                            int estimatedDrawFePerTick) {
        NetworkScanResult scan = scanExistingNetwork(level, corePos, targetPos, 256);
        if (scan.connected()) {
            return new RoutePreview(ROUTE_NONE, scan.nearestNode(), targetPos.immutable(),
                    List.of(), List.of(), -Math.max(0, estimatedDrawFePerTick),
                    scan.nodesVisited(), true, "basenexus.rts.cable_preview.connected");
        }

        BlockPos start = scan.nearestNode();
        int mode = requestedMode == ROUTE_AUTO
                ? chooseSmartMode(level, start, corePos, targetPos, creative, shieldRadius)
                : requestedMode;
        if (mode == ROUTE_NONE) {
            return new RoutePreview(ROUTE_NONE, start, targetPos.immutable(),
                    List.of(), List.of(), -Math.max(0, estimatedDrawFePerTick),
                    scan.nodesVisited(), false, "basenexus.rts.cable_preview.none");
        }

        BlockPos endpoint = findOpenPort(level, start, targetPos);
        if (endpoint == null) {
            return new RoutePreview(mode, start, targetPos.immutable(),
                    List.of(), List.of(), -Math.max(0, estimatedDrawFePerTick),
                    scan.nodesVisited(), false, "basenexus.rts.cable_preview.blocked");
        }

        List<BlockPos> cables = new ArrayList<>();
        List<BlockPos> poles = new ArrayList<>();
        planRouteSteps(level, corePos, start, targetPos, endpoint, mode, creative, shieldRadius, (pos, state, replace) -> {
            if (state.getBlock() instanceof PowerRelayPoleBlock || state.getBlock() instanceof PowerPylonBlock) {
                poles.add(pos.immutable());
            } else {
                cables.add(pos.immutable());
            }
        });

        int lineLoss = cables.size() * FE_LOSS_PER_CABLE_BLOCK + poles.size() * FE_LOSS_PER_POLE_SPAN;
        int feDelta = -(Math.max(0, estimatedDrawFePerTick) + lineLoss);
        String summaryKey = switch (mode) {
            case ROUTE_UNDERGROUND -> "basenexus.rts.cable_preview.underground";
            case ROUTE_OVERHEAD_POLES -> "basenexus.rts.cable_preview.poles";
            case ROUTE_SURFACE_CABLE -> "basenexus.rts.cable_preview.surface";
            case ROUTE_HYBRID -> "basenexus.rts.cable_preview.hybrid";
            default -> "basenexus.rts.cable_preview.none";
        };
        return new RoutePreview(mode, start, endpoint, cables, poles, feDelta, scan.nodesVisited(), false, summaryKey);
    }

    // === Enqueue / Build Methods ===

    public static int routePowerLine(ServerLevel sl, BaseCoreBlockEntity core, BlockPos targetPos, int routeMode) {
        return routePowerLine(sl, core, targetPos, routeMode, false);
    }

    /**
     * Generates a physical surface cable, underground cable, overhead pole chain, or hybrid route from
     * the nearest existing connected node to targetPos, enqueuing every missing bridge segment into DroneBuildQueue.
     */
    public static int routePowerLine(ServerLevel sl, BaseCoreBlockEntity core, BlockPos targetPos, int routeMode, boolean creative) {
        BlockPos start = findNearestConnectedNode(sl, core.getBlockPos(), targetPos);
        int mode = routeMode == ROUTE_AUTO
                ? chooseSmartMode(sl, start, core.getBlockPos(), targetPos, creative, core.getShieldRadius())
                : routeMode;
        if (mode == ROUTE_NONE) return 0;
        return routePowerLineFrom(sl, core, start, targetPos, mode, creative);
    }

    public static int routePowerLineFrom(ServerLevel sl, BaseCoreBlockEntity core, BlockPos start, BlockPos targetPos, int routeMode, boolean creative) {
        if (routeMode == ROUTE_NONE) return 0;
        BlockPos endpoint = findOpenPort(sl, start, targetPos);
        if (endpoint == null) return 0;

        DroneBuildQueue queue = core.getDroneBuildQueue();
        UUID jobId = DroneBuildQueue.newJobId();
        Set<BlockPos> seen = new HashSet<>();
        int[] added = {0};
        planRouteSteps(sl, core.getBlockPos(), start, targetPos, endpoint, routeMode, creative, core.getShieldRadius(),
                (pos, state, replace) -> {
                    BlockPos imm = pos.immutable();
                    if (!seen.add(imm)) return;
                    // Never enqueue over an already-placed conductor so we only build the missing bridge segment!
                    if (sl.isLoaded(imm) && isConductorBlockOrBe(sl, imm)) {
                        return;
                    }
                    // Anti-lattice guard: NEVER stack a surface cable or pole vertically onto an existing cable/pole column!
                    boolean isSurfacePlace = state.getBlock() instanceof EnergyCableBlock
                            || state.getBlock() instanceof PowerRelayPoleBlock
                            || state.getBlock() instanceof PowerPylonBlock;
                    if (isSurfacePlace && !imm.equals(endpoint) && sl.isLoaded(imm) && hasVerticalStackInColumn(sl, imm)) {
                        return;
                    }
                    if (queue.enqueue(imm, state, replace ? 8 : DroneBuildQueue.DEFAULT_BUILD_TICKS, replace, jobId, null)) {
                        added[0]++;
                    }
                });
        return added[0];
    }

    @FunctionalInterface
    private interface StepSink {
        void emit(BlockPos pos, BlockState state, boolean replace);
    }

    private static void planRouteSteps(Level level, BlockPos corePos, BlockPos start, BlockPos targetPos,
                                       BlockPos endpoint, int routeMode, boolean creative, int shieldRadius,
                                       StepSink sink) {
        boolean isCore = start.equals(corePos);
        int dxTotal = endpoint.getX() - start.getX();
        int dzTotal = endpoint.getZ() - start.getZ();
        int dist = Math.max(Math.abs(dxTotal), Math.abs(dzTotal));
        if (dist <= (isCore ? 2 : 0) || dist > 96) return;

        Block surfaceCable = BaseNexusMod.ENERGY_CABLE_BLOCK.get();
        Block ugCable = BaseNexusMod.UNDERGROUND_CABLE_BLOCK.get();
        boolean underground = isUndergroundCore(level, corePos);
        BlockPos forbiddenTop = targetPos.above();

        if (routeMode == ROUTE_HYBRID) {
            // Underground riser out to the edge of the base shield, then overhead poles to distant target
            double frac = Math.min(0.6D, Math.max(0.25D, (double) Math.max(8, shieldRadius - 2) / Math.max(1.0D, dist)));
            int midX = (int) Math.round(start.getX() + dxTotal * frac);
            int midZ = (int) Math.round(start.getZ() + dzTotal * frac);
            int midY = underground ? findLocalFloorY(level, midX, midZ, start.getY())
                    : findTerrainSurfaceY(level, midX, midZ, start.getY());
            BlockPos midPort = new BlockPos(midX, midY, midZ);
            planUndergroundSegment(level, start, targetPos, midPort, isCore, forbiddenTop, surfaceCable, ugCable, sink);
            planOverheadSegment(level, corePos, midPort, targetPos, endpoint, false, underground, creative, forbiddenTop, surfaceCable, sink);
            return;
        }

        if (routeMode == ROUTE_OVERHEAD_POLES) {
            planOverheadSegment(level, corePos, start, targetPos, endpoint, isCore, underground, creative, forbiddenTop, surfaceCable, sink);
            return;
        }

        if (routeMode == ROUTE_SURFACE_CABLE) {
            BlockPos startEdge = isCore ? findCoreOuterPortStart(level, corePos, endpoint) : start;
            int cx = startEdge.getX();
            int cz = startEdge.getZ();
            int tx = endpoint.getX();
            int tz = endpoint.getZ();
            int prevX = cx;
            int prevZ = cz;
            int prevY = isCore ? startEdge.getY()
                    : (underground ? findLocalFloorY(level, cx, cz, start.getY())
                    : findTerrainSurfaceY(level, cx, cz, start.getY()));
            if (isCore) {
                emitSurfaceStep(level, sink, surfaceCable, prevX, prevY, prevZ, cx, prevY, cz, targetPos, forbiddenTop);
            }
            while (cx != tx) {
                cx += Integer.compare(tx, cx);
                boolean atEndpoint = (cx == tx && cz == tz);
                int y = atEndpoint ? endpoint.getY()
                        : (underground ? findLocalFloorY(level, cx, cz, prevY)
                        : findTerrainSurfaceY(level, cx, cz, prevY));
                emitSurfaceStep(level, sink, surfaceCable, prevX, prevY, prevZ, cx, y, cz, targetPos, forbiddenTop);
                prevX = cx;
                prevZ = cz;
                prevY = y;
            }
            while (cz != tz) {
                cz += Integer.compare(tz, cz);
                boolean atEndpoint = (cx == tx && cz == tz);
                int y = atEndpoint ? endpoint.getY()
                        : (underground ? findLocalFloorY(level, cx, cz, prevY)
                        : findTerrainSurfaceY(level, cx, cz, prevY));
                emitSurfaceStep(level, sink, surfaceCable, prevX, prevY, prevZ, cx, y, cz, targetPos, forbiddenTop);
                prevX = cx;
                prevZ = cz;
                prevY = y;
            }
            return;
        }

        planUndergroundSegment(level, start, targetPos, endpoint, isCore, forbiddenTop, surfaceCable, ugCable, sink);
    }

    private static void planOverheadSegment(Level level, BlockPos corePos, BlockPos start, BlockPos targetPos,
                                            BlockPos endpoint, boolean isCore, boolean underground, boolean creative,
                                            BlockPos forbiddenTop, Block surfaceCable, StepSink sink) {
        int dxTotal = endpoint.getX() - start.getX();
        int dzTotal = endpoint.getZ() - start.getZ();
        int dist = Math.max(Math.abs(dxTotal), Math.abs(dzTotal));
        if (dist <= 0) return;

        Block pole = chooseBestPoleBlock(level, corePos, dist, creative);
        double poleSpan = (pole instanceof PowerRelayPoleBlock prb) ? Math.max(10.0D, prb.getTier().wireRange - 2.0D) : 14.0D;
        int steps = Math.max(2, (int) Math.ceil(dist / poleSpan));
        int startStep = (!isCore && level.isLoaded(start) && level.getBlockEntity(start) instanceof PowerRelayPoleBlockEntity) ? 1 : 0;
        for (int i = startStep; i <= steps; i++) {
            double f = i / (double) steps;
            int x = (int) Math.round(start.getX() + dxTotal * f);
            int z = (int) Math.round(start.getZ() + dzTotal * f);
            if (i == 0) {
                int off = isCore ? 2 : 1;
                x = start.getX() + Integer.compare(dxTotal, 0) * off;
                z = start.getZ() + Integer.compare(dzTotal, 0) * off;
            }
            int y = underground ? findLocalFloorY(level, x, z, start.getY())
                    : findTerrainSurfaceY(level, x, z, start.getY());
            BlockPos polePos = new BlockPos(x, y, z);
            if (polePos.equals(targetPos) || polePos.equals(forbiddenTop)
                    || isProtectedObstacle(level, polePos)
                    || isSurfaceCableOrPole(level, polePos.below())
                    || hasVerticalStackInColumn(level, polePos)
                    || !isNonSolidFoliage(level, polePos, level.getBlockState(polePos))) {
                polePos = polePos.east();
            }
            if (!polePos.equals(targetPos) && !polePos.equals(forbiddenTop)
                    && !isProtectedObstacle(level, polePos)
                    && !isSurfaceCableOrPole(level, polePos.below())
                    && !hasVerticalStackInColumn(level, polePos)
                    && isNonSolidFoliage(level, polePos, level.getBlockState(polePos))) {
                sink.emit(polePos, pole.defaultBlockState(), false);
                if (i == 0) {
                    BlockPos link = polePos.below();
                    if (!link.equals(targetPos) && !link.equals(forbiddenTop) && !isProtectedObstacle(level, link)
                            && !isConductorBlockOrBe(level, link)) {
                        sink.emit(link, surfaceCable.defaultBlockState(), true);
                    }
                }
            }
        }
    }

    private static void planUndergroundSegment(Level level, BlockPos start, BlockPos targetPos, BlockPos endpoint,
                                               boolean isCore, BlockPos forbiddenTop, Block surfaceCable,
                                               Block ugCable, StepSink sink) {
        int dxTotal = endpoint.getX() - start.getX();
        int dzTotal = endpoint.getZ() - start.getZ();
        int trenchY = Math.min(start.getY() - 2, endpoint.getY() - 2);

        BlockPos startEdge = isCore ? findCoreOuterPortStart(level, start, endpoint) : start;
        int cx = startEdge.getX();
        int cz = startEdge.getZ();

        BlockPos startSurface = new BlockPos(cx, startEdge.getY(), cz);
        if (!startSurface.equals(targetPos) && !startSurface.equals(forbiddenTop)
                && !isProtectedObstacle(level, startSurface)
                && !isSurfaceCableOrPole(level, startSurface.below())
                && level.getBlockState(startSurface).canBeReplaced()) {
            sink.emit(startSurface, surfaceCable.defaultBlockState(), false);
        }
        for (int y = startEdge.getY() - 1; y >= trenchY; y--) {
            BlockPos p = new BlockPos(cx, y, cz);
            if (!p.equals(targetPos) && !p.equals(forbiddenTop) && !isProtectedObstacle(level, p)) {
                boolean isRiser = (y == start.getY() - 1);
                sink.emit(p, ugCable.defaultBlockState().setValue(UndergroundCableBlock.RISER, isRiser), true);
            }
        }

        int tx = endpoint.getX();
        int tz = endpoint.getZ();
        int prevX = cx;
        int prevZ = cz;
        int prevY = trenchY;
        while (cx != tx) {
            cx += Integer.compare(tx, cx);
            prevY = emitUndergroundStep(level, sink, ugCable, prevX, prevY, prevZ, cx, cz, trenchY);
            prevX = cx;
            prevZ = cz;
        }
        while (cz != tz) {
            cz += Integer.compare(tz, cz);
            prevY = emitUndergroundStep(level, sink, ugCable, prevX, prevY, prevZ, cx, cz, trenchY);
            prevX = cx;
            prevZ = cz;
        }

        for (int y = trenchY + 1; y < endpoint.getY(); y++) {
            BlockPos p = new BlockPos(tx, y, tz);
            if (!p.equals(targetPos) && !p.equals(forbiddenTop) && !isProtectedObstacle(level, p)) {
                boolean isRiser = (y == endpoint.getY() - 1);
                sink.emit(p, ugCable.defaultBlockState().setValue(UndergroundCableBlock.RISER, isRiser), true);
            }
        }
        if (!isProtectedObstacle(level, endpoint) && isNonSolidFoliage(level, endpoint, level.getBlockState(endpoint))) {
            sink.emit(endpoint, surfaceCable.defaultBlockState(), false);
        }
    }

    private static void emitSurfaceStep(Level level, StepSink sink, Block surfaceCable,
                                        int prevX, int prevY, int prevZ, int cx, int y, int cz,
                                        BlockPos targetPos, BlockPos forbiddenTop) {
        int dy = y - prevY;
        // Clamp extreme vertical jumps so cables never climb walls/prior lines into glowing ladders!
        if (Math.abs(dy) > MAX_SURFACE_CLIMB_PER_STEP) {
            y = prevY + Integer.compare(dy, 0) * Math.min(2, MAX_SURFACE_CLIMB_PER_STEP);
        }
        if (y > prevY) {
            for (int vy = prevY + 1; vy <= y; vy++) {
                BlockPos vp = new BlockPos(prevX, vy, prevZ);
                if (!vp.equals(targetPos) && !vp.equals(forbiddenTop)
                        && !isProtectedObstacle(level, vp)
                        && !isSurfaceCableOrPole(level, vp)
                        && isNonSolidFoliage(level, vp, level.getBlockState(vp))) {
                    sink.emit(vp, surfaceCable.defaultBlockState(), false);
                }
            }
        } else if (y < prevY) {
            for (int vy = prevY - 1; vy >= y; vy--) {
                BlockPos vp = new BlockPos(cx, vy, cz);
                if (!vp.equals(targetPos) && !vp.equals(forbiddenTop)
                        && !isProtectedObstacle(level, vp)
                        && !isSurfaceCableOrPole(level, vp)
                        && isNonSolidFoliage(level, vp, level.getBlockState(vp))) {
                    sink.emit(vp, surfaceCable.defaultBlockState(), false);
                }
            }
        }
        BlockPos p = new BlockPos(cx, y, cz);
        if (!p.equals(targetPos) && !p.equals(forbiddenTop)
                && !isProtectedObstacle(level, p)
                && !isSurfaceCableOrPole(level, p)
                && !hasVerticalStackInColumn(level, p)
                && isNonSolidFoliage(level, p, level.getBlockState(p))) {
            sink.emit(p, surfaceCable.defaultBlockState(), false);
        }
    }

    private static int emitUndergroundStep(Level level, StepSink sink, Block ugCable,
                                           int prevX, int prevY, int prevZ, int cx, int cz, int trenchY) {
        BlockPos p = new BlockPos(cx, trenchY, cz);
        if (isProtectedObstacle(level, p)) p = p.below();
        int y = p.getY();
        if (y < prevY) {
            for (int vy = prevY - 1; vy >= y; vy--) {
                BlockPos vp = new BlockPos(prevX, vy, prevZ);
                if (!isProtectedObstacle(level, vp)) {
                    sink.emit(vp, ugCable.defaultBlockState(), true);
                }
            }
        } else if (y > prevY) {
            for (int vy = prevY; vy < y; vy++) {
                BlockPos vp = new BlockPos(cx, vy, cz);
                if (!isProtectedObstacle(level, vp)) {
                    sink.emit(vp, ugCable.defaultBlockState(), true);
                }
            }
        }
        if (!isProtectedObstacle(level, p)) {
            sink.emit(p, ugCable.defaultBlockState(), true);
        }
        return y;
    }
}
