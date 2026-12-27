package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Safely clears a multiblock upgrade footprint without destroying BaseNexus, Create,
 * or BlockEntity-backed blocks. Indestructible blocks and foreign cores/dummies block
 * the upgrade immediately; relocatable blocks are moved to the nearest free cell
 * within radius 1..4 (preferring the same Y level).
 */
public final class MultiblockRelocator {
    public static final String MSG_INDESTRUCTIBLE_BLOCKER =
            "Нельзя выполнить улучшение: мешают неразрушаемые блоки, которые система не даёт разрушить";

    private static final int MAX_RELOCATE_RADIUS = 4;
    private static final int[] Y_PRIORITY_OFFSETS = {0, 1, -1, 2, -2};

    private MultiblockRelocator() {}

    public record RelocationResult(
            boolean success,
            @Nullable BlockPos blockerPos,
            @Nullable Component errorMessage,
            int relocatedCount,
            int clearedCount
    ) {
        public static RelocationResult ok(int relocatedCount, int clearedCount) {
            return new RelocationResult(true, null, null, relocatedCount, clearedCount);
        }

        public static RelocationResult fail(BlockPos blockerPos, Component message) {
            return new RelocationResult(false, blockerPos.immutable(), message, 0, 0);
        }
    }

    public static RelocationResult clearZoneForMultiblock(
            ServerLevel sl,
            Set<BlockPos> targetFootprint,
            Set<BlockPos> ignoreSelf,
            @Nullable BlockPos corePos,
            boolean dryRun
    ) {
        List<BlockPos> toRelocate = new ArrayList<>();
        List<BlockPos> toDestroy = new ArrayList<>();

        for (BlockPos rawPos : targetFootprint) {
            BlockPos pos = rawPos.immutable();
            if (ignoreSelf.contains(pos)) continue;
            if (!sl.isLoaded(pos) || sl.isOutsideBuildHeight(pos)) {
                return RelocationResult.fail(pos, Component.literal(
                        "§c" + MSG_INDESTRUCTIBLE_BLOCKER + " §7(" + pos.toShortString() + ")"));
            }

            BlockState bs = sl.getBlockState(pos);
            if (bs.isAir() || bs.canBeReplaced()) continue;

            // Foreign core / dummy / indestructible blocks are strictly forbidden to move or break
            if (bs.getDestroySpeed(sl, pos) < 0.0F || bs.getBlock() instanceof BaseCoreBlock) {
                return RelocationResult.fail(pos, Component.literal(
                        "§c" + MSG_INDESTRUCTIBLE_BLOCKER + " §7(" + pos.toShortString() + ")"));
            }

            if (bs.getBlock() instanceof NexusDummyBlock) {
                boolean isOwnDummy = false;
                if (sl.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    isOwnDummy = ignoreSelf.contains(mp) || (corePos != null && corePos.equals(mp));
                }
                if (!isOwnDummy) {
                    return RelocationResult.fail(pos, Component.literal(
                            "§c" + MSG_INDESTRUCTIBLE_BLOCKER + " §7(" + pos.toShortString() + ")"));
                }
                continue;
            }

            if (shouldRelocateBlock(sl, pos, bs)) {
                toRelocate.add(pos);
            } else {
                toDestroy.add(pos);
            }
        }

        // Plan destinations for every relocatable block first (atomic check)
        Set<BlockPos> reservedDestinations = new HashSet<>();
        Map<BlockPos, BlockPos> relocationPlan = new LinkedHashMap<>();
        for (BlockPos src : toRelocate) {
            BlockPos dest = findNearestFreeCell(sl, src, targetFootprint, ignoreSelf, reservedDestinations);
            if (dest == null) {
                return RelocationResult.fail(src, Component.literal(
                        "§cНельзя выполнить улучшение: нет свободного места (радиус 1–4) для переноса блока на §e"
                                + src.toShortString()));
            }
            reservedDestinations.add(dest);
            relocationPlan.put(src, dest);
        }

        if (dryRun) {
            return RelocationResult.ok(relocationPlan.size(), toDestroy.size());
        }

        // Execute safe relocations without triggering onRemove() item drops
        int relocated = 0;
        for (Map.Entry<BlockPos, BlockPos> entry : relocationPlan.entrySet()) {
            if (relocateSingleBlock(sl, entry.getKey(), entry.getValue(), corePos)) {
                relocated++;
            }
        }

        // Clear ordinary terrain/non-mod blocks (dropping items naturally)
        int cleared = 0;
        for (BlockPos pos : toDestroy) {
            BlockState bs = sl.getBlockState(pos);
            if (!bs.isAir() && !bs.canBeReplaced() && bs.getDestroySpeed(sl, pos) >= 0.0F) {
                sl.destroyBlock(pos, true);
                cleared++;
            }
        }

        return RelocationResult.ok(relocated, cleared);
    }

    private static boolean shouldRelocateBlock(ServerLevel sl, BlockPos pos, BlockState bs) {
        if (sl.getBlockEntity(pos) != null) return true;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
        if (id == null) return false;
        String ns = id.getNamespace();
        return "basenexus".equals(ns) || "create".equals(ns);
    }

    @Nullable
    private static BlockPos findNearestFreeCell(
            ServerLevel sl,
            BlockPos origin,
            Set<BlockPos> targetFootprint,
            Set<BlockPos> ignoreSelf,
            Set<BlockPos> reserved
    ) {
        for (int dy : Y_PRIORITY_OFFSETS) {
            int y = origin.getY() + dy;
            if (y < sl.getMinBuildHeight() || y >= sl.getMaxBuildHeight()) continue;

            List<BlockPos> candidates = new ArrayList<>();
            for (int dx = -MAX_RELOCATE_RADIUS; dx <= MAX_RELOCATE_RADIUS; dx++) {
                for (int dz = -MAX_RELOCATE_RADIUS; dz <= MAX_RELOCATE_RADIUS; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int horizChebyshev = Math.max(Math.abs(dx), Math.abs(dz));
                    if (horizChebyshev == 0 && dy == 0) continue;
                    if (horizChebyshev > MAX_RELOCATE_RADIUS) continue;
                    candidates.add(new BlockPos(origin.getX() + dx, y, origin.getZ() + dz));
                }
            }
            candidates.sort(Comparator.comparingDouble(p -> p.distSqr(origin)));

            for (BlockPos cand : candidates) {
                if (targetFootprint.contains(cand) || ignoreSelf.contains(cand) || reserved.contains(cand)) {
                    continue;
                }
                if (!sl.isLoaded(cand)) continue;
                BlockState cs = sl.getBlockState(cand);
                if (cs.isAir() || cs.canBeReplaced()) {
                    return cand.immutable();
                }
            }
        }
        return null;
    }

    private static boolean relocateSingleBlock(ServerLevel sl, BlockPos src, BlockPos dest, @Nullable BlockPos corePos) {
        BlockState state = sl.getBlockState(src);
        if (state.isAir() || state.canBeReplaced()) return false;

        BlockEntity oldBe = sl.getBlockEntity(src);
        CompoundTag beTag = oldBe != null ? oldBe.saveWithoutMetadata(sl.registryAccess()) : null;

        // Disassemble old multiblock dummies cleanly before moving master
        if (oldBe != null) {
            invokeNoArgIfPresent(oldBe, "disassembleMultiblock");
            if (oldBe instanceof EnergyCableBlockEntity) {
                // Keep state as-is; neighbors will recalculate connections below
            }
        }

        // Remove BlockEntity FIRST so setBlock/onRemove does not drop inventory or trigger break logic
        if (oldBe != null) {
            sl.removeBlockEntity(src);
        }

        int moveFlags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        sl.setBlock(src, Blocks.AIR.defaultBlockState(), moveFlags);
        sl.setBlock(dest, state, moveFlags);

        BlockEntity newBe = sl.getBlockEntity(dest);
        if (newBe != null && beTag != null) {
            newBe.loadWithComponents(beTag, sl.registryAccess());
            // Update known references if the relocated BE links to a Core or owns dummies
            if (newBe instanceof CoreCoolingUnitBlockEntity cooling) {
                if (corePos != null && cooling.getCorePos() == null) {
                    cooling.setCorePos(corePos);
                }
                cooling.assembleMultiblock();
                cooling.markDirtyAndSync();
            } else if (newBe instanceof PowerRelayPoleBlockEntity pole) {
                pole.assembleMultiblock();
                pole.setChanged();
                sl.sendBlockUpdated(dest, state, state, Block.UPDATE_CLIENTS);
            } else if (newBe instanceof PowerPylonBlockEntity pylon) {
                pylon.assembleMultiblock();
                pylon.setChanged();
                sl.sendBlockUpdated(dest, state, state, Block.UPDATE_CLIENTS);
            } else {
                // Handles CreateKineticInputBlockEntity and any other multiblock masters safely without Create imports
                if (corePos != null) {
                    invokeUpdateCorePosIfPresent(newBe, corePos);
                }
                invokeNoArgIfPresent(newBe, "assembleMultiblock");
                newBe.setChanged();
                sl.sendBlockUpdated(dest, state, state, Block.UPDATE_CLIENTS);
            }
        }

        // Refresh capabilities and neighbors at both old and new positions
        sl.invalidateCapabilities(src);
        sl.invalidateCapabilities(dest);
        sl.updateNeighborsAt(src, Blocks.AIR);
        sl.updateNeighborsAt(dest, state.getBlock());
        refreshAdjacentCableShapes(sl, src);
        refreshAdjacentCableShapes(sl, dest);

        if (state.getBlock() instanceof EnergyCableBlock) {
            BlockState updated = state;
            for (Direction dir : Direction.values()) {
                updated = updated.setValue(EnergyCableBlock.propFor(dir), EnergyCableBlock.canConnectTo(sl, dest, dir));
            }
            if (updated != state) {
                sl.setBlock(dest, updated, Block.UPDATE_CLIENTS);
            }
        }

        return true;
    }

    private static void refreshAdjacentCableShapes(ServerLevel sl, BlockPos center) {
        for (Direction dir : Direction.values()) {
            BlockPos adj = center.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            BlockState as = sl.getBlockState(adj);
            if (as.getBlock() instanceof EnergyCableBlock) {
                Direction back = dir.getOpposite();
                boolean connect = EnergyCableBlock.canConnectTo(sl, adj, back);
                if (as.getValue(EnergyCableBlock.propFor(back)) != connect) {
                    sl.setBlock(adj, as.setValue(EnergyCableBlock.propFor(back), connect), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static void invokeNoArgIfPresent(Object target, String methodName) {
        try {
            Method m = target.getClass().getMethod(methodName);
            m.invoke(target);
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable ignored) {
        }
    }

    private static void invokeUpdateCorePosIfPresent(Object target, BlockPos corePos) {
        try {
            Method m = target.getClass().getMethod("updateCorePosIfUnset", BlockPos.class);
            m.invoke(target, corePos);
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable ignored) {
        }
    }
}
