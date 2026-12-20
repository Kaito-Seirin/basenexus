package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.capabilities.Capabilities;

import java.util.*;

/**
 * Умный автоматический прокладчик физических энерголиний для дронов-строителей:
 * - Находит неподключённые постройки вокруг Ядра (в т.ч. после обновления мода).
 * - Выбирает режим (наземный кабель / подземный кабель / опоры ЛЭП LV/MV/HV)
 *   по расстоянию, препятствиям (включая блоки Create) и ресурсам в SupplyDepot (бесплатно в креативе).
 */
public final class AutoCableRouter {
    public static final int ROUTE_NONE = 0;
    public static final int ROUTE_UNDERGROUND = 1;
    public static final int ROUTE_OVERHEAD_POLES = 2;
    public static final int ROUTE_SURFACE_CABLE = 3;

    private AutoCableRouter() {}

    private static boolean isProtectedObstacle(ServerLevel sl, BlockPos p) {
        if (!sl.isLoaded(p)) return true;
        if (sl.getBlockEntity(p) != null) return true; // Never overwrite Create shafts/machines/chests/cores!
        BlockState st = sl.getBlockState(p);
        return st.is(Blocks.BEDROCK) || st.is(Blocks.OBSIDIAN)
                || st.getBlock() instanceof BaseCoreBlock || st.getBlock() instanceof NexusDummyBlock;
    }

    private static boolean isNonSolidFoliage(ServerLevel sl, BlockPos p, BlockState st) {
        if (st.isAir() || st.canBeReplaced()) return true;
        if (st.is(BlockTags.FLOWERS)
                || st.is(BlockTags.SMALL_FLOWERS)
                || st.is(BlockTags.TALL_FLOWERS)
                || st.is(BlockTags.WOOL_CARPETS)
                || st.is(Blocks.SNOW)) {
            return true;
        }
        return st.getCollisionShape(sl, p).isEmpty();
    }

    /**
     * Scans around the Core for unconnected powered structures and enqueues a smart power line for the first one found.
     */
    public static int scanAndRouteUnconnected(ServerLevel sl, BaseCoreBlockEntity core, boolean creativeNearby) {
        BlockPos corePos = core.getBlockPos();
        int scanR = Math.min(64, Math.max(32, core.getShieldRadius() + 12));
        DroneBuildQueue queue = core.getDroneBuildQueue();
        List<BlockPos> queued = queue.getQueuedPositions();

        BlockPos min = corePos.offset(-scanR, -12, -scanR);
        BlockPos max = corePos.offset(scanR, 16, scanR);

        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (!sl.isLoaded(bp)) continue;
            BlockEntity be = sl.getBlockEntity(bp);
            if (!isTargetStructure(sl, bp, be, corePos)) continue;

            BlockPos targetPos = bp.immutable();
            // Skip if already queued near target or any of its horizontal adjacent port positions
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

            if (isConnectedToCore(sl, corePos, targetPos)) continue;

            BlockPos startNode = findNearestConnectedNode(sl, corePos, targetPos);
            int chosenMode = chooseSmartMode(sl, startNode, corePos, targetPos, creativeNearby);
            if (chosenMode == ROUTE_NONE) continue;
            int added = routePowerLineFrom(sl, core, startNode, targetPos, chosenMode, creativeNearby);
            if (added > 0) return added;
        }
        return 0;
    }

    private static boolean isTargetStructure(ServerLevel sl, BlockPos pos, BlockEntity be, BlockPos corePos) {
        if (pos.equals(corePos)) return false;
        if (be instanceof RelicGeneratorBlockEntity) {
            // Within 6 blocks, relics use free visual tether — no cable needed!
            return pos.distSqr(corePos) > RelicGeneratorBlockEntity.CORE_TETHER_RANGE * RelicGeneratorBlockEntity.CORE_TETHER_RANGE;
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

    private static boolean isTargetOrHorizontalPort(BlockPos pos, BlockPos targetPos) {
        if (pos.equals(targetPos)) return true;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (pos.equals(targetPos.relative(dir))) return true;
        }
        return false;
    }

    private static BlockPos findOpenHorizontalPort(ServerLevel sl, BlockPos start, BlockPos targetPos) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos port = targetPos.relative(dir);
            if (!sl.isLoaded(port)) continue;
            BlockEntity be = sl.getBlockEntity(port);
            boolean usable = (be instanceof EnergyCableBlockEntity)
                    || (!isProtectedObstacle(sl, port) && isNonSolidFoliage(sl, port, sl.getBlockState(port)));
            if (!usable) continue;
            double dSq = port.distSqr(start);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = port.immutable();
            }
        }
        return best;
    }

    public static boolean isConnectedToCore(ServerLevel sl, BlockPos corePos, BlockPos targetPos) {
        // Quick direct touch check
        if (corePos.distSqr(targetPos) <= 9.0D) return true;

        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(corePos);
        queue.add(corePos);

        // Seed with core's immediate neighbors and dummies
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos np = corePos.offset(dx, dy, dz);
                    if (!sl.isLoaded(np)) continue;
                    BlockEntity nbe = sl.getBlockEntity(np);
                    if (nbe instanceof EnergyCableBlockEntity || nbe instanceof PowerRelayPoleBlockEntity
                            || nbe instanceof PowerPylonBlockEntity) {
                        if (visited.add(np)) queue.add(np);
                    }
                }
            }
        }

        int steps = 0;
        while (!queue.isEmpty() && steps++ < 512) {
            BlockPos cur = queue.poll();
            if (isTargetOrHorizontalPort(cur, targetPos) || cur.distSqr(targetPos) <= 4.0D) return true;

            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                if (!sl.isLoaded(next)) continue;
                if (isTargetOrHorizontalPort(next, targetPos)) return true;
                if (!visited.add(next)) continue;
                BlockEntity nbe = sl.getBlockEntity(next);
                if (nbe instanceof EnergyCableBlockEntity || nbe instanceof PowerRelayPoleBlockEntity
                        || nbe instanceof PowerPylonBlockEntity) {
                    queue.add(next);
                } else if (nbe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    if (isTargetOrHorizontalPort(mp, targetPos)) return true;
                    if (sl.isLoaded(mp) && sl.getBlockEntity(mp) instanceof PowerRelayPoleBlockEntity && visited.add(mp)) {
                        queue.add(mp);
                    }
                }
            }

            BlockEntity curBe = sl.getBlockEntity(cur);
            if (curBe instanceof PowerRelayPoleBlockEntity pole) {
                for (BlockPos linked : pole.getLinkedPoles()) {
                    if (visited.add(linked)) queue.add(linked);
                }
                for (BlockPos drop : pole.getCachedDropTargets()) {
                    if (isTargetOrHorizontalPort(drop, targetPos) || drop.distSqr(targetPos) <= 2.5D) return true;
                    if (sl.isLoaded(drop) && sl.getBlockEntity(drop) instanceof EnergyCableBlockEntity && visited.add(drop)) {
                        queue.add(drop);
                    }
                }
            }
        }
        return false;
    }

    public static BlockPos findNearestConnectedNode(ServerLevel sl, BlockPos corePos, BlockPos targetPos) {
        BlockPos best = corePos;
        double bestDistSq = corePos.distSqr(targetPos);

        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(corePos);
        queue.add(corePos);

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos np = corePos.offset(dx, dy, dz);
                    if (!sl.isLoaded(np)) continue;
                    BlockEntity nbe = sl.getBlockEntity(np);
                    if (nbe instanceof EnergyCableBlockEntity || nbe instanceof PowerRelayPoleBlockEntity
                            || nbe instanceof PowerPylonBlockEntity) {
                        if (visited.add(np)) queue.add(np);
                    }
                }
            }
        }

        int steps = 0;
        while (!queue.isEmpty() && steps++ < 256) {
            BlockPos cur = queue.poll();
            double dSq = cur.distSqr(targetPos);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = cur.immutable();
            }

            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                if (!sl.isLoaded(next) || !visited.add(next)) continue;
                BlockEntity nbe = sl.getBlockEntity(next);
                if (nbe instanceof EnergyCableBlockEntity || nbe instanceof PowerRelayPoleBlockEntity
                        || nbe instanceof PowerPylonBlockEntity) {
                    queue.add(next);
                } else if (nbe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    if (sl.isLoaded(mp) && sl.getBlockEntity(mp) instanceof PowerRelayPoleBlockEntity && visited.add(mp)) {
                        queue.add(mp);
                    }
                }
            }

            BlockEntity curBe = sl.getBlockEntity(cur);
            if (curBe instanceof PowerRelayPoleBlockEntity pole) {
                for (BlockPos linked : pole.getLinkedPoles()) {
                    if (visited.add(linked)) queue.add(linked);
                }
                for (BlockPos drop : pole.getCachedDropTargets()) {
                    if (sl.isLoaded(drop) && sl.getBlockEntity(drop) instanceof EnergyCableBlockEntity && visited.add(drop)) {
                        queue.add(drop);
                    }
                }
            }
        }
        return best;
    }

    public static int chooseSmartMode(ServerLevel sl, BlockPos start, BlockPos corePos, BlockPos targetPos, boolean creative) {
        int dx = targetPos.getX() - start.getX();
        int dz = targetPos.getZ() - start.getZ();
        int dist = Math.max(Math.abs(dx), Math.abs(dz));
        if (dist <= 1 || dist > 96) return ROUTE_NONE;

        boolean underground = isUndergroundCore(sl, corePos);
        int obstacles = countSurfaceObstacles(sl, start, targetPos, underground);
        if (creative) {
            if (dist <= 16 && obstacles == 0) return ROUTE_SURFACE_CABLE;
            if (obstacles > 0 && dist <= 40) return ROUTE_UNDERGROUND;
            if (dist > 16) return ROUTE_OVERHEAD_POLES;
            return ROUTE_SURFACE_CABLE;
        }

        double depotRange = 64.0D;
        int surfaceCables = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.ENERGY_CABLE_ITEM.get());
        int ugCables = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.UNDERGROUND_CABLE_ITEM.get());
        int poles = SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_POLE_WOODEN_ITEM.get())
                + SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.POWER_RELAY_POLE_ITEM.get())
                + SupplyDepotBlockEntity.countItemAcrossDepots(sl, corePos, depotRange, BaseNexusMod.HV_TRANSMISSION_TOWER_ITEM.get());

        if (dist <= 14 && obstacles == 0 && surfaceCables >= dist) {
            return ROUTE_SURFACE_CABLE;
        }
        if (obstacles > 0 && ugCables >= Math.max(4, dist / 2)) {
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

    private static boolean isUndergroundCore(ServerLevel sl, BlockPos corePos) {
        int surfaceY = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, corePos.getX(), corePos.getZ());
        return corePos.getY() < surfaceY - 3;
    }

    private static int findLocalFloorY(ServerLevel sl, int x, int z, int refY) {
        int[] offsets = {0, 1, -1, 2, -2, 3, -3, 4, -4};
        for (int dy : offsets) {
            int y = refY + dy;
            BlockPos pos = new BlockPos(x, y, z);
            if (!sl.isLoaded(pos)) continue;
            BlockState st = sl.getBlockState(pos);
            BlockPos below = pos.below();
            BlockState belowSt = sl.getBlockState(below);
            if (!isProtectedObstacle(sl, pos) && isNonSolidFoliage(sl, pos, st)
                    && !belowSt.getCollisionShape(sl, below).isEmpty()) {
                return y;
            }
        }
        return refY;
    }

    private static int countSurfaceObstacles(ServerLevel sl, BlockPos start, BlockPos target, boolean underground) {
        int dx = target.getX() - start.getX();
        int dz = target.getZ() - start.getZ();
        int steps = Math.max(Math.abs(dx), Math.abs(dz));
        int count = 0;
        int curY = start.getY();
        for (int i = 2; i < steps - 1; i++) {
            double f = i / (double) steps;
            int x = (int) Math.round(start.getX() + dx * f);
            int z = (int) Math.round(start.getZ() + dz * f);
            int y = underground ? findLocalFloorY(sl, x, z, curY)
                    : sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            curY = y;
            BlockPos surfacePos = new BlockPos(x, y, z);
            if (!sl.isLoaded(surfacePos) || sl.getBlockEntity(surfacePos) != null
                    || !isNonSolidFoliage(sl, surfacePos, sl.getBlockState(surfacePos))) {
                count++;
                continue;
            }
            BlockPos belowPos = surfacePos.below();
            BlockState belowSt = sl.getBlockState(belowPos);
            if (sl.getBlockEntity(belowPos) != null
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

    private static Block chooseBestPoleBlock(ServerLevel sl, BlockPos corePos, int dist, boolean creative) {
        if (creative) {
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

    public static int routePowerLine(ServerLevel sl, BaseCoreBlockEntity core, BlockPos targetPos, int routeMode) {
        return routePowerLine(sl, core, targetPos, routeMode, false);
    }

    /**
     * Generates a physical surface cable, underground cable, or overhead pole chain from corePos to targetPos,
     * enqueuing every step into core's DroneBuildQueue so drones physically build it!
     */
    public static int routePowerLine(ServerLevel sl, BaseCoreBlockEntity core, BlockPos targetPos, int routeMode, boolean creative) {
        if (routeMode == ROUTE_NONE) return 0;
        BlockPos start = findNearestConnectedNode(sl, core.getBlockPos(), targetPos);
        return routePowerLineFrom(sl, core, start, targetPos, routeMode, creative);
    }

    public static int routePowerLineFrom(ServerLevel sl, BaseCoreBlockEntity core, BlockPos start, BlockPos targetPos, int routeMode, boolean creative) {
        if (routeMode == ROUTE_NONE) return 0;
        BlockPos endpoint = findOpenHorizontalPort(sl, start, targetPos);
        if (endpoint == null) return 0;

        boolean isCore = start.equals(core.getBlockPos());
        int dxTotal = endpoint.getX() - start.getX();
        int dzTotal = endpoint.getZ() - start.getZ();
        int dist = Math.max(Math.abs(dxTotal), Math.abs(dzTotal));
        if (dist <= (isCore ? 2 : 0) || dist > 96) return 0;

        List<BlockPos> placedTasks = new ArrayList<>();
        DroneBuildQueue queue = core.getDroneBuildQueue();
        Block surfaceCable = BaseNexusMod.ENERGY_CABLE_BLOCK.get();
        boolean underground = isUndergroundCore(sl, core.getBlockPos());
        BlockPos forbiddenTop = targetPos.above();

        if (routeMode == ROUTE_OVERHEAD_POLES) {
            Block pole = chooseBestPoleBlock(sl, core.getBlockPos(), dist, creative);
            double poleSpan = (pole instanceof PowerRelayPoleBlock prb) ? Math.max(10.0D, prb.getTier().wireRange - 2.0D) : 14.0D;
            int steps = Math.max(2, (int) Math.ceil(dist / poleSpan));
            int startStep = (!isCore && sl.getBlockEntity(start) instanceof PowerRelayPoleBlockEntity) ? 1 : 0;
            for (int i = startStep; i <= steps; i++) {
                double f = i / (double) steps;
                int x = (int) Math.round(start.getX() + dxTotal * f);
                int z = (int) Math.round(start.getZ() + dzTotal * f);
                if (i == 0) {
                    int off = isCore ? 2 : 1;
                    x = start.getX() + Integer.compare(dxTotal, 0) * off;
                    z = start.getZ() + Integer.compare(dzTotal, 0) * off;
                }
                int y = underground ? findLocalFloorY(sl, x, z, start.getY())
                        : sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos polePos = new BlockPos(x, y, z);
                if (polePos.equals(targetPos) || polePos.equals(forbiddenTop)
                        || isProtectedObstacle(sl, polePos) || !isNonSolidFoliage(sl, polePos, sl.getBlockState(polePos))) {
                    polePos = polePos.east();
                }
                if (!polePos.equals(targetPos) && !polePos.equals(forbiddenTop)
                        && !isProtectedObstacle(sl, polePos) && isNonSolidFoliage(sl, polePos, sl.getBlockState(polePos))) {
                    if (queue.enqueue(polePos, pole.defaultBlockState(), DroneBuildQueue.DEFAULT_BUILD_TICKS, false)) {
                        placedTasks.add(polePos);
                    }
                    if (i == 0) {
                        BlockPos link = polePos.below();
                        if (!link.equals(targetPos) && !link.equals(forbiddenTop) && !isProtectedObstacle(sl, link)) {
                            queue.enqueue(link, surfaceCable.defaultBlockState(), 10, true);
                        }
                    }
                }
            }
            return placedTasks.size();
        }

        if (routeMode == ROUTE_SURFACE_CABLE) {
            int cx = start.getX() + (isCore ? Integer.compare(dxTotal, 0) * 2 : 0);
            int cz = start.getZ() + (isCore ? (Integer.compare(dxTotal, 0) == 0 ? Integer.compare(dzTotal, 0) * 2 : 0) : 0);
            int tx = endpoint.getX();
            int tz = endpoint.getZ();
            int prevX = cx;
            int prevZ = cz;
            int prevY = underground ? findLocalFloorY(sl, cx, cz, start.getY())
                    : sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
            while (cx != tx) {
                cx += Integer.compare(tx, cx);
                boolean atEndpoint = (cx == tx && cz == tz);
                int y = atEndpoint ? endpoint.getY()
                        : (underground ? findLocalFloorY(sl, cx, cz, prevY)
                        : sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz));
                enqueueSurfaceStep(sl, queue, placedTasks, surfaceCable, prevX, prevY, prevZ, cx, y, cz, targetPos, forbiddenTop);
                prevX = cx;
                prevZ = cz;
                prevY = y;
            }
            while (cz != tz) {
                cz += Integer.compare(tz, cz);
                boolean atEndpoint = (cx == tx && cz == tz);
                int y = atEndpoint ? endpoint.getY()
                        : (underground ? findLocalFloorY(sl, cx, cz, prevY)
                        : sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz));
                enqueueSurfaceStep(sl, queue, placedTasks, surfaceCable, prevX, prevY, prevZ, cx, y, cz, targetPos, forbiddenTop);
                prevX = cx;
                prevZ = cz;
                prevY = y;
            }
            return placedTasks.size();
        }

        // ROUTE_UNDERGROUND: normal cable -> underground segment under buildings (riser=true at transitions) -> normal cable at side port
        Block ugCable = BaseNexusMod.UNDERGROUND_CABLE_BLOCK.get();
        int trenchY = Math.min(start.getY() - 2, endpoint.getY() - 2);

        int stepX = Integer.compare(dxTotal, 0);
        int stepZ = Integer.compare(dzTotal, 0);
        int off = isCore ? 2 : 1;
        int cx = start.getX() + (stepX != 0 ? stepX * off : 0);
        int cz = start.getZ() + (stepZ != 0 ? stepZ * off : (stepX == 0 ? off : 0));

        // 1. Surface starter cable touching core plinth -> underground riser drop
        BlockPos startSurface = new BlockPos(cx, start.getY(), cz);
        if (!startSurface.equals(targetPos) && !startSurface.equals(forbiddenTop)
                && !isProtectedObstacle(sl, startSurface) && sl.getBlockState(startSurface).canBeReplaced()) {
            if (queue.enqueue(startSurface, surfaceCable.defaultBlockState(), 8, false)) placedTasks.add(startSurface);
        }
        for (int y = start.getY() - 1; y >= trenchY; y--) {
            BlockPos p = new BlockPos(cx, y, cz);
            if (!p.equals(targetPos) && !p.equals(forbiddenTop) && !isProtectedObstacle(sl, p)) {
                boolean isRiser = (y == start.getY() - 1);
                BlockState ugState = ugCable.defaultBlockState().setValue(UndergroundCableBlock.RISER, isRiser);
                if (queue.enqueue(p, ugState, 10, true)) placedTasks.add(p);
            }
        }

        // 2. Horizontal L-route along X then Z at trenchY, dipping Y-1 under any Create machine/obstacle!
        int tx = endpoint.getX();
        int tz = endpoint.getZ();
        int prevX = cx;
        int prevZ = cz;
        int prevY = trenchY;
        while (cx != tx) {
            cx += Integer.compare(tx, cx);
            prevY = enqueueUndergroundStep(sl, queue, placedTasks, ugCable, prevX, prevY, prevZ, cx, cz, trenchY);
            prevX = cx;
            prevZ = cz;
        }
        while (cz != tz) {
            cz += Integer.compare(tz, cz);
            prevY = enqueueUndergroundStep(sl, queue, placedTasks, ugCable, prevX, prevY, prevZ, cx, cz, trenchY);
            prevX = cx;
            prevZ = cz;
        }

        // 3. Vertical riser up to horizontal side port at endpoint (never on top of targetPos)
        for (int y = trenchY + 1; y < endpoint.getY(); y++) {
            BlockPos p = new BlockPos(tx, y, tz);
            if (!p.equals(targetPos) && !p.equals(forbiddenTop) && !isProtectedObstacle(sl, p)) {
                boolean isRiser = (y == endpoint.getY() - 1);
                BlockState ugState = ugCable.defaultBlockState().setValue(UndergroundCableBlock.RISER, isRiser);
                if (queue.enqueue(p, ugState, 10, true)) placedTasks.add(p);
            }
        }
        if (!isProtectedObstacle(sl, endpoint) && isNonSolidFoliage(sl, endpoint, sl.getBlockState(endpoint))) {
            if (queue.enqueue(endpoint, surfaceCable.defaultBlockState(), 8, false)) placedTasks.add(endpoint);
        }

        return placedTasks.size();
    }

    private static void enqueueSurfaceStep(ServerLevel sl, DroneBuildQueue queue, List<BlockPos> placedTasks,
                                           Block surfaceCable, int prevX, int prevY, int prevZ, int cx, int y, int cz,
                                           BlockPos targetPos, BlockPos forbiddenTop) {
        if (y > prevY) {
            for (int vy = prevY + 1; vy <= y; vy++) {
                BlockPos vp = new BlockPos(prevX, vy, prevZ);
                if (!vp.equals(targetPos) && !vp.equals(forbiddenTop)
                        && !isProtectedObstacle(sl, vp) && isNonSolidFoliage(sl, vp, sl.getBlockState(vp))) {
                    if (queue.enqueue(vp, surfaceCable.defaultBlockState(), 8, false)) placedTasks.add(vp);
                }
            }
        } else if (y < prevY) {
            for (int vy = prevY; vy >= y + 1; vy--) {
                BlockPos vp = new BlockPos(cx, vy, cz);
                if (!vp.equals(targetPos) && !vp.equals(forbiddenTop)
                        && !isProtectedObstacle(sl, vp) && isNonSolidFoliage(sl, vp, sl.getBlockState(vp))) {
                    if (queue.enqueue(vp, surfaceCable.defaultBlockState(), 8, false)) placedTasks.add(vp);
                }
            }
        }
        BlockPos p = new BlockPos(cx, y, cz);
        if (!p.equals(targetPos) && !p.equals(forbiddenTop)
                && !isProtectedObstacle(sl, p) && isNonSolidFoliage(sl, p, sl.getBlockState(p))) {
            if (queue.enqueue(p, surfaceCable.defaultBlockState(), 8, false)) placedTasks.add(p);
        }
    }

    private static int enqueueUndergroundStep(ServerLevel sl, DroneBuildQueue queue, List<BlockPos> placedTasks,
                                              Block ugCable, int prevX, int prevY, int prevZ, int cx, int cz, int trenchY) {
        BlockPos p = new BlockPos(cx, trenchY, cz);
        if (isProtectedObstacle(sl, p)) p = p.below();
        int y = p.getY();
        if (y < prevY) {
            for (int vy = prevY - 1; vy >= y; vy--) {
                BlockPos vp = new BlockPos(prevX, vy, prevZ);
                if (!isProtectedObstacle(sl, vp)) {
                    if (queue.enqueue(vp, ugCable.defaultBlockState(), 8, true)) placedTasks.add(vp);
                }
            }
        } else if (y > prevY) {
            for (int vy = prevY; vy < y; vy++) {
                BlockPos vp = new BlockPos(cx, vy, cz);
                if (!isProtectedObstacle(sl, vp)) {
                    if (queue.enqueue(vp, ugCable.defaultBlockState(), 8, true)) placedTasks.add(vp);
                }
            }
        }
        if (!isProtectedObstacle(sl, p)) {
            if (queue.enqueue(p, ugCable.defaultBlockState(), 8, true)) placedTasks.add(p);
        }
        return y;
    }
}
