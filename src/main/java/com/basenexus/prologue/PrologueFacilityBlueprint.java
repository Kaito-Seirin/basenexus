package com.basenexus.prologue;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.AriaServerRackBlock;
import com.basenexus.block.CryoManifoldConsoleBlock;
import com.basenexus.block.CryoPodBlock;
import com.basenexus.block.CryoPodBlockEntity;
import com.basenexus.block.DecontaminationChamberBlock;
import com.basenexus.block.DroneBlackBoxBlock;
import com.basenexus.block.PrologueBulkheadDoorBlock;
import com.basenexus.block.SeedZeroPedestalBlock;
import com.basenexus.block.TacticalLockerBlock;
import com.basenexus.block.TacticalLockerBlock.LockerRole;
import com.basenexus.block.VirexSpecimenTankBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

/**
 * V17 Aegis-Nexus Site-01 Blueprint — 128x128 (8x8 chunks), 3 levels, 14 logical furnished zones:
 *
 * Lower Level B2 (ugY = surfaceY - 16):
 *   1. Cryo Bay (12 pods: 2 live + 10 DECEASED) — placed synchronously for instant safe spawns!
 *   2. Med / Armory (3 TacticalLockers + medical beds + supply trim)
 *   3. Virex Bio-Lab (containment glass tanks + spore_vivarium + specimen desks)
 *   4. A.R.I.A. Server Room (dark obsidian racks + telemetry_monitor consoles)
 *   5. Substation / Cooling (core_cooling_unit + nexus_capacitor + packed-ice coolant pipes)
 *   6. Seed-Zero Vault (armored real SeedZeroPedestalBlock, HAS_CASE=true!)
 *
 * Mid Level B1 (midY = surfaceY - 8):
 *   7. Security Checkpoint Alpha (barricades + active TaCZ firefight lane!)
 *   8. Reactor Gallery Overlook (glass skylight viewing Surface Courtyard T5 warzone)
 *   9. Decon Airlock (decon_chamber_controller FLUSH at dy=1 + 2 weld bolts + backup barrel + ShieldGate)
 *  10. Cargo Lift (sealed shaft warping up to East Garrison Surface Exit!)
 *
 * Surface Level (surfaceY):
 *  11. Surface Courtyard T5 (outdoors facilityLocked=true Base Core T5 + dome pylons)
 *  12. West Breach (torn wall, smoldering watchtower, snapped cables, mycelium/flesh, Spore spawns)
 *  13. East Garrison + Helipad + ShieldGate (intact fortress wall, H helipad, 2 watchtowers, TaCZ guards)
 *  14. North Power Plant (RelicSolarArray, RelicRtgCore, DieselATS, NexusCapacitor, HV cable trunk)
 */
public final class PrologueFacilityBlueprint {
    public static final int COMPLEX_SIZE = 128; // 8x8 chunks
    public static final int BUILD_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private PrologueFacilityBlueprint() {}

    public static void populateBlueprint(ServerLevel sl, PrologueSavedData data, int bx, int surfaceY, int bz) {
        int ugY = surfaceY - 16;
        int midY = surfaceY - 8;
        BlockPos o = new BlockPos(bx, surfaceY, bz);
        BlockPos ug = new BlockPos(bx, ugY, bz);
        BlockPos mid = new BlockPos(bx, midY, bz);

        data.setOrigin(o);
        data.setSurfaceY(surfaceY);
        data.setUgOrigin(ug);
        data.setSectorBounds(new AABB(
                bx - 12, ugY - 4, bz - 12,
                bx + COMPLEX_SIZE + 12, surfaceY + 24, bz + COMPLEX_SIZE + 12));

        // Anchors across all 3 levels
        BlockPos corePos = o.offset(64, 1, 64);                 // Zone 11: Central Courtyard T5
        BlockPos craterCenter = o.offset(52, 0, 64);
        BlockPos craterVaultPos = o.offset(64, -7, 94);         // Buried Black Box Vault
        BlockPos lockerRoomPos = ug.offset(64, 1, 86);          // Zone 2: Med/Armory
        BlockPos seedPedestalPos = ug.offset(64, 1, 58);        // Zone 6: Seed-Zero Vault pedestal!
        BlockPos galleryGatePos = mid.offset(64, 1, 51);        // Zone 8: Gallery bulkhead flush inside south wall!
        BlockPos deconCtrlPos = mid.offset(86, 1, 60);          // Zone 9: Decon Controller FLUSH at dy=1!
        BlockPos deconGatePos = mid.offset(94, 1, 60);          // Zone 9: Decon bulkhead flush inside east wall!
        BlockPos liftBottom = mid.offset(101, 1, 60);           // Zone 10: Cargo Lift
        BlockPos liftBarrier = mid.offset(95, 1, 60);
        BlockPos liftHatch = mid.offset(101, 5, 60);
        BlockPos liftTop = o.offset(101, 1, 60);                // Zone 13: East Surface Exit Bunker
        BlockPos surfaceGate = o.offset(127, 1, 60);            // Zone 13: East fortress bulkhead flush in wall!
        BlockPos surfaceExit = o.offset(131, 1, 60);

        data.setCoreT5Pos(corePos);
        data.setDecoyBeaconPos(o.offset(24, 1, 64));
        data.setCraterCenter(craterCenter);
        data.setCraterVaultPos(craterVaultPos);
        data.setLockerRoomPos(lockerRoomPos);
        data.setSeedZeroPedestalPos(seedPedestalPos);
        data.setGalleryGatePos(galleryGatePos);
        data.setDeconControllerPos(deconCtrlPos);
        data.setDeconGatePos(deconGatePos);
        data.setLiftBottomAnchor(liftBottom);
        data.setLiftEntryBarrierAnchor(liftBarrier);
        data.setLiftHatchPos(liftHatch);
        data.setLiftTopAnchor(liftTop);
        data.setSurfaceGatePos(surfaceGate);
        data.setSurfaceSpawn(o.offset(106, 1, 60));
        data.setSurfaceExitPos(surfaceExit);

        data.setCheckpointPos(PrologueSavedData.Checkpoint.CRYO, ug.offset(64, 1, 108));
        data.setCheckpointPos(PrologueSavedData.Checkpoint.GALLERY, mid.offset(64, 1, 46));
        data.setCheckpointPos(PrologueSavedData.Checkpoint.DECON, mid.offset(83, 1, 60));
        data.setCheckpointPos(PrologueSavedData.Checkpoint.LIFT, mid.offset(99, 1, 60));
        data.setCheckpointPos(PrologueSavedData.Checkpoint.SURFACE, o.offset(104, 1, 60));

        // West Breach Spore spawns positioned OUTSIDE the R=68m dome so raiders march IN through the West Breach!
        for (int z : new int[]{48, 56, 64, 72, 80}) {
            data.getWestSporeSpawnPoints().add(o.offset(-8, 1, z));
        }
        int[][] surfGuards = new int[][]{
                {112, 40}, {112, 52}, {112, 68}, {112, 80},
                {88, 42},  {88, 86},  {76, 40},  {76, 88},
                {64, 40},  {64, 88},  {52, 44},  {52, 84},
                {96, 56},  {96, 72}
        };
        for (int[] sg : surfGuards) {
            data.getEastGuardSpawnPoints().add(o.offset(sg[0], 1, sg[1]));
        }
        // Checkpoint Alpha active TaCZ firefight guards on B1 (spaced 12m apart!)
        data.getEastGuardSpawnPoints().add(mid.offset(58, 1, 60));
        data.getEastGuardSpawnPoints().add(mid.offset(70, 1, 60));
        data.getGuardMarkerPositions().addAll(data.getEastGuardSpawnPoints());

        // Zone 1 (Immediate Synchronous): Cryo Bay w/ 12 CryoPods (2 live + 10 DECEASED)
        placeCryoBayImmediate(sl, data, ug);

        // Zones 2-6 (Lower Level B2)
        queueLowerB2(data, ug, mid);

        // Zones 7-10 (Mid Level B1)
        queueMidB1(data, o, mid);

        // Zones 11-14 (Surface 128x128 Megacomplex)
        queueSurfaceMegacomplex(data, o);

        // V25: Carve BOTH walkable 3x4 stairwells + floor guide chevrons LAST so NO carveRoom can overwrite ceilings!
        carveWalkableStairwellsAndGuides(data, ug, mid, o);
    }

    // -------------------------------------------------------------------------
    // Zone 1: Cryo Bay (12 pods: 2 live + 10 DECEASED) — Synchronous!
    // -------------------------------------------------------------------------

    private static void placeCryoBayImmediate(ServerLevel sl, PrologueSavedData data, BlockPos ug) {
        BlockState wall = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState trim = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState floor = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState cyanGlass = Blocks.CYAN_STAINED_GLASS.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int lx = 48; lx <= 80; lx++) {
            for (int lz = 96; lz <= 116; lz++) {
                // Solid concrete foundation & ceiling caps to seal any aquifer/cave clips
                sl.setBlock(ug.offset(lx, -1, lz), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), BUILD_FLAGS);
                sl.setBlock(ug.offset(lx, 6, lz), Blocks.DEEPSLATE_BRICKS.defaultBlockState(), BUILD_FLAGS);
                for (int dy = 0; dy <= 5; dy++) {
                    BlockPos p = ug.offset(lx, dy, lz);
                    if (dy == 0) {
                        // Sleek industrial cyan-lit glass grating corridor (replaces PACKED_ICE strip!)
                        boolean centerCorridor = Math.abs(lx - 64) <= 1 && lz >= 97 && lz <= 114;
                        if (centerCorridor && lx == 64) {
                            sl.setBlock(ug.offset(lx, -1, lz), light, BUILD_FLAGS);
                            sl.setBlock(p, cyanGlass, BUILD_FLAGS);
                        } else if (centerCorridor) {
                            sl.setBlock(p, Blocks.POLISHED_DEEPSLATE.defaultBlockState(), BUILD_FLAGS);
                        } else {
                            sl.setBlock(p, floor, BUILD_FLAGS);
                        }
                    } else if (dy == 5) {
                        // Straight aligned recessed ceiling light strips (zero zig-zag/floating lamps!)
                        boolean lamp = (lx == 56 || lx == 64 || lx == 72) && lz >= 98 && lz <= 114 && (lz % 2 == 0);
                        sl.setBlock(p, lamp ? light : trim, BUILD_FLAGS);
                    } else if (lx == 48 || lx == 80 || lz == 116) {
                        sl.setBlock(p, dy == 1 ? trim : wall, BUILD_FLAGS);
                    } else if (lz == 96) {
                        boolean door = Math.abs(lx - 64) <= 2 && dy <= 3;
                        sl.setBlock(p, door ? air : (dy == 1 ? trim : wall), BUILD_FLAGS);
                    } else {
                        sl.setBlock(p, air, BUILD_FLAGS);
                    }
                }
            }
        }
        // Cryo Bay telemetry consoles (strictly Cryo Bay + Bio-Lab!) & A.R.I.A. stasis control racks
        placeConsoleNow(sl, ug.offset(60, 1, 98), Direction.SOUTH);
        placeConsoleNow(sl, ug.offset(68, 1, 98), Direction.SOUTH);
        placeConsoleNow(sl, ug.offset(60, 1, 112), Direction.NORTH);
        placeConsoleNow(sl, ug.offset(68, 1, 112), Direction.NORTH);
        placeServerRackNow(sl, ug.offset(56, 1, 97), Direction.SOUTH, false);
        placeServerRackNow(sl, ug.offset(72, 1, 97), Direction.SOUTH, false);

        // 2 LIVE facing CryoPods at front center (players spawn between them!)
        placeCryoPodNow(sl, data, ug.offset(60, 1, 108), Direction.EAST, 1, false);
        placeCryoPodNow(sl, data, ug.offset(68, 1, 108), Direction.WEST, 2, false);

        // 10 DECEASED CryoPods lining West & East stasis bays (sealed, red 0 BPM monitor, dead_occupant!)
        int idx = 3;
        for (int lz : new int[]{99, 103, 107, 111, 114}) {
            placeCryoPodNow(sl, data, ug.offset(51, 1, lz), Direction.EAST, idx++, true);
            placeCryoPodNow(sl, data, ug.offset(77, 1, lz), Direction.WEST, idx++, true);
        }

        // Flush ceiling strobe anchors at dy=5 (never floating at dy=4!)
        for (int lx : new int[]{50, 78}) {
            BlockPos sp = ug.offset(lx, 5, 98);
            data.getStrobePositions().add(sp);
            sl.setBlock(sp, light, BUILD_FLAGS);
        }
    }

    private static void placeCryoPodNow(ServerLevel sl, PrologueSavedData data,
                                        BlockPos lowerPos, Direction facing, int index, boolean deceased) {
        BlockState lower = BaseNexusMod.CRYO_POD_BLOCK.get().defaultBlockState()
                .setValue(CryoPodBlock.FACING, facing)
                .setValue(CryoPodBlock.OPEN, false)
                .setValue(CryoPodBlock.DECEASED, deceased)
                .setValue(CryoPodBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState upper = lower.setValue(CryoPodBlock.HALF, DoubleBlockHalf.UPPER);
        sl.setBlock(lowerPos, lower, BUILD_FLAGS);
        sl.setBlock(lowerPos.above(), upper, BUILD_FLAGS);
        if (sl.getBlockEntity(lowerPos) instanceof CryoPodBlockEntity be) {
            be.setPodIndex(index);
            be.setDeceased(deceased);
        }
        if (!deceased) {
            data.getCryoPodPositions().add(lowerPos.immutable());
        }
    }

    // -------------------------------------------------------------------------
    // Zones 2-6: Lower Level B2
    // -------------------------------------------------------------------------

    private static void queueLowerB2(PrologueSavedData data, BlockPos ug, BlockPos mid) {
        BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState gray = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState slate = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState tile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState obs = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        BlockState cyan = Blocks.CYAN_STAINED_GLASS.defaultBlockState();
        BlockState lime = Blocks.LIME_STAINED_GLASS.defaultBlockState();

        // Zone 2: Med / Armory [48..80, 74..95]
        carveRoom(data, ug, 48, 80, 74, 95, 5, tile, white, gray, light);
        dressIndustrialRoom(data, ug, 48, 80, 74, 95, 5, 8, Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
        openDoorway(data, ug, 62, 66, 95, 95, 1, 3); // South to Cryo Bay
        openDoorway(data, ug, 62, 66, 74, 74, 1, 3); // North to Seed-Zero Vault
        openDoorway(data, ug, 48, 48, 83, 86, 1, 3); // West to Virex Bio-Lab
        openDoorway(data, ug, 80, 80, 83, 86, 1, 3); // East to A.R.I.A. Server Room

        // 3 TacticalLockers
        queueLocker(data, ug.offset(56, 1, 86), Direction.EAST, LockerRole.RESEARCH_LEAD);
        queueLocker(data, ug.offset(72, 1, 86), Direction.WEST, LockerRole.SITE_SECURITY);
        queueLocker(data, ug.offset(64, 1, 82), Direction.SOUTH, LockerRole.SOLO_OVERRIDE);

        // Medical cots with grounded privacy curbs (zero floating glass panes!)
        for (int lz : new int[]{78, 82, 90}) {
            data.enqueueChunkBuild(ug.offset(49, 1, lz), Blocks.QUARTZ_BLOCK.defaultBlockState());
            data.enqueueChunkBuild(ug.offset(50, 1, lz), Blocks.WHITE_WOOL.defaultBlockState());
            data.enqueueChunkBuild(ug.offset(51, 1, lz), Blocks.WHITE_WOOL.defaultBlockState());
            data.enqueueChunkBuild(ug.offset(79, 1, lz), Blocks.QUARTZ_BLOCK.defaultBlockState());
            data.enqueueChunkBuild(ug.offset(78, 1, lz), Blocks.WHITE_WOOL.defaultBlockState());
            data.enqueueChunkBuild(ug.offset(77, 1, lz), Blocks.WHITE_WOOL.defaultBlockState());
            // Grounded medical partition screen between cots (wall-anchored curb)
            if (lz != 90) {
                data.enqueueChunkBuild(ug.offset(49, 1, lz + 2), white);
                data.enqueueChunkBuild(ug.offset(50, 1, lz + 2), white);
                data.enqueueChunkBuild(ug.offset(49, 2, lz + 2), Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
                data.enqueueChunkBuild(ug.offset(50, 2, lz + 2), Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
            }
        }
        // Armory weapon/tool crate (thermal cutter, hacking device, bio mask) + sample tank & telemetry bench
        data.enqueueChunkBuild(ug.offset(64, 1, 79), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        data.enqueueChunkBuild(ug.offset(63, 1, 79), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(65, 1, 79), Blocks.LODESTONE.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(68, 1, 76), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(69, 1, 76), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        queueSpecimenTank(data, ug.offset(56, 1, 76), Direction.SOUTH, false);
        data.getStrobePositions().add(ug.offset(52, 5, 76));
        data.getStrobePositions().add(ug.offset(76, 5, 76));

        // Zone 3: Virex Bio-Lab [18..47, 74..95]
        carveRoom(data, ug, 18, 47, 74, 95, 5, tile, white, gray, light);
        dressIndustrialRoom(data, ug, 18, 47, 74, 95, 5, 8, Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
        openDoorway(data, ug, 47, 47, 83, 86, 1, 3);
        openDoorway(data, ug, 31, 34, 74, 74, 1, 3); // North to Substation/Cooling
        // V21 real 2-block VirexSpecimenTanks (center breached tank spills mycelium onto floor!)
        queueSpecimenTank(data, ug.offset(24, 1, 80), Direction.SOUTH, false);
        queueSpecimenTank(data, ug.offset(30, 1, 80), Direction.SOUTH, true);
        queueSpecimenTank(data, ug.offset(38, 1, 80), Direction.SOUTH, false);
        queueSpecimenTank(data, ug.offset(24, 1, 91), Direction.NORTH, true);
        queueSpecimenTank(data, ug.offset(38, 1, 91), Direction.NORTH, false);
        for (int dx = -1; dx <= 1; dx++) {
            data.enqueueChunkBuild(ug.offset(30 + dx, 0, 81), Blocks.MYCELIUM.defaultBlockState());
        }
        data.enqueueChunkBuild(ug.offset(30, 0, 80), Blocks.MYCELIUM.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(24, 0, 90), Blocks.MYCELIUM.defaultBlockState());
        // Bio-Lab CryoManifoldConsole monitoring tanks + Vivarium + specimen desks
        queueConsole(data, ug.offset(34, 1, 82), Direction.NORTH);
        data.enqueueChunkBuild(ug.offset(34, 1, 86), BaseNexusMod.SPORE_VIVARIUM_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(21, 1, 86), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(21, 1, 87), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST));

        // Zone 4: A.R.I.A. Server Room [81..108, 74..95]
        carveRoom(data, ug, 81, 108, 74, 95, 5, obs, slate, obs, cyan);
        dressIndustrialRoom(data, ug, 81, 108, 74, 95, 5, 8, Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
        openDoorway(data, ug, 81, 81, 83, 86, 1, 3);
        for (int lx = 86; lx <= 104; lx += 4) {
            boolean damaged = (lx == 86);
            queueServerRack(data, ug.offset(lx, 1, 78), Direction.SOUTH, damaged);
            queueServerRack(data, ug.offset(lx, 1, 88), Direction.NORTH, damaged);
        }
        data.enqueueChunkBuild(ug.offset(94, 1, 84), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(92, 1, 84), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(92, 2, 84), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(96, 1, 84), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(ug.offset(96, 2, 84), Blocks.OBSERVER.defaultBlockState());

        // Zone 5: Substation / Cooling [18..47, 48..73]
        carveRoom(data, ug, 18, 47, 48, 73, 5, slate, slate, gray, light);
        dressIndustrialRoom(data, ug, 18, 47, 48, 73, 5, 8, Blocks.YELLOW_CONCRETE.defaultBlockState());
        openDoorway(data, ug, 31, 34, 73, 73, 1, 3);
        openDoorway(data, ug, 47, 47, 58, 62, 1, 3); // East to Seed-Zero Vault
        data.enqueueChunkBuild(ug.offset(26, 1, 56), BaseNexusMod.CORE_COOLING_UNIT_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(32, 1, 56), BaseNexusMod.NEXUS_CAPACITOR_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(38, 1, 56), BaseNexusMod.NEXUS_CAPACITOR_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(32, 1, 59), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(ug.offset(22, 1, 58), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST));
        // Continuous 1-block-step Energy Cable bus connecting Cooling Unit -> Capacitors cleanly!
        for (int lx = 27; lx <= 31; lx++) {
            data.enqueueChunkBuild(ug.offset(lx, 1, 56), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
        for (int lx = 33; lx <= 37; lx++) {
            data.enqueueChunkBuild(ug.offset(lx, 1, 56), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
        for (int lx = 22; lx <= 44; lx++) {
            data.enqueueChunkBuild(ug.offset(lx, 1, 64), Blocks.PACKED_ICE.defaultBlockState());
        }

        // Zone 6: Seed-Zero Vault [48..80, 48..73] hosting REAL SeedZeroPedestalBlock!
        carveRoom(data, ug, 48, 80, 48, 73, 6, obs, slate, gray, light);
        dressIndustrialRoom(data, ug, 48, 80, 48, 73, 6, 8, Blocks.YELLOW_CONCRETE.defaultBlockState());
        openDoorway(data, ug, 62, 66, 73, 73, 1, 3); // South to Med/Armory
        openDoorway(data, ug, 48, 48, 58, 62, 1, 3); // West to Substation
        BlockPos ped = data.getSeedZeroPedestalPos();
        data.enqueueChunkBuild(ped.below(), Blocks.IRON_BLOCK.defaultBlockState());
        data.enqueueChunkBuild(ped, BaseNexusMod.SEED_ZERO_PEDESTAL_BLOCK.get().defaultBlockState()
                .setValue(SeedZeroPedestalBlock.FACING, Direction.SOUTH)
                .setValue(SeedZeroPedestalBlock.HAS_CASE, true));
        for (int dx : new int[]{-2, 2}) {
            for (int dz : new int[]{-2, 2}) {
                data.enqueueChunkBuild(ped.offset(dx, 0, dz), Blocks.IRON_BARS.defaultBlockState());
                data.enqueueChunkBuild(ped.offset(dx, 1, dz), cyan);
            }
        }
        // (V25: B2->B1 & B1->Surface 3x4 stairwells are carved LAST in carveWalkableStairwellsAndGuides!)
    }

    // -------------------------------------------------------------------------
    // Zones 7-10: Mid Level B1 (Checkpoint Alpha, Gallery, Decon Airlock dy=1, Lift)
    // -------------------------------------------------------------------------

    private static void queueMidB1(PrologueSavedData data, BlockPos o, BlockPos mid) {
        BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState gray = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState slate = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState tile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // Zone 7: Security Checkpoint Alpha [48..80, 52..76] (heavily dressed TaCZ firefight arena!)
        carveRoom(data, mid, 48, 80, 52, 76, 5, tile, slate, gray, light);
        dressIndustrialRoom(data, mid, 48, 80, 52, 76, 5, 8, Blocks.YELLOW_CONCRETE.defaultBlockState());
        openDoorway(data, mid, 63, 65, 52, 52, 1, 3); // North to Reactor Gallery (exact 3-wide bulkhead frame!)
        openDoorway(data, mid, 80, 80, 59, 61, 1, 3); // East to Decon Airlock
        // Keep stairwell entrance floor clear + framed security walls & handrails
        openDoorway(data, mid, 63, 65, 46, 54, 1, 4);
        dressCheckpointAlpha(data, mid);
        data.getStrobePositions().add(mid.offset(50, 5, 60));
        data.getStrobePositions().add(mid.offset(78, 5, 60));

        // Zone 8: Reactor Gallery Overlook [48..80, 26..51] with WATERTIGHT skylight shaft to Surface Courtyard!
        carveRoom(data, mid, 48, 80, 26, 51, 5, tile, slate, gray, light);
        dressIndustrialRoom(data, mid, 48, 80, 26, 51, 5, 8, Blocks.YELLOW_CONCRETE.defaultBlockState());
        openDoorway(data, mid, 63, 65, 51, 52, 1, 3);
        frameBulkheadWallNS(data, data.getGalleryGatePos());
        queueBulkheadDoor3x3(data, data.getGalleryGatePos(), Direction.SOUTH, true, false);
        // Watertight vertical shaft walls around skylight pit [56..72, 30..36] (stops caves & creeper drop-holes!)
        for (int sy = mid.getY() + 5; sy < o.getY(); sy++) {
            for (int lx = 55; lx <= 73; lx++) {
                data.enqueueChunkBuild(new BlockPos(o.getX() + lx, sy, o.getZ() + 29), slate);
                data.enqueueChunkBuild(new BlockPos(o.getX() + lx, sy, o.getZ() + 37), slate);
            }
            for (int lz = 30; lz <= 36; lz++) {
                data.enqueueChunkBuild(new BlockPos(o.getX() + 55, sy, o.getZ() + lz), slate);
                data.enqueueChunkBuild(new BlockPos(o.getX() + 73, sy, o.getZ() + lz), slate);
            }
        }
        for (int lx = 56; lx <= 72; lx++) {
            for (int lz = 30; lz <= 36; lz++) {
                for (int sy = mid.getY() + 5; sy < o.getY(); sy++) {
                    data.enqueueChunkBuild(new BlockPos(o.getX() + lx, sy, o.getZ() + lz), air);
                }
                BlockPos gp = o.offset(lx, 0, lz);
                data.enqueueChunkBuild(gp, Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
                data.getGalleryGlassPositions().add(gp.immutable());
            }
        }
        // Surface skylight iron rim framing the glass pit cleanly
        for (int lx = 55; lx <= 73; lx++) {
            data.enqueueChunkBuild(o.offset(lx, 0, 29), Blocks.IRON_BLOCK.defaultBlockState());
            data.enqueueChunkBuild(o.offset(lx, 0, 37), Blocks.IRON_BLOCK.defaultBlockState());
        }
        for (int lz = 30; lz <= 36; lz++) {
            data.enqueueChunkBuild(o.offset(55, 0, lz), Blocks.IRON_BLOCK.defaultBlockState());
            data.enqueueChunkBuild(o.offset(73, 0, lz), Blocks.IRON_BLOCK.defaultBlockState());
        }
        // Overlook steel railing (anchored to end pillars) + logical telemetry desks (NO CryoManifoldConsole!)
        data.enqueueChunkBuild(mid.offset(54, 1, 37), gray);
        data.enqueueChunkBuild(mid.offset(74, 1, 37), gray);
        for (int lx = 55; lx <= 73; lx++) {
            data.enqueueChunkBuild(mid.offset(lx, 1, 37), Blocks.IRON_BARS.defaultBlockState());
        }
        data.enqueueChunkBuild(mid.offset(58, 1, 39), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(mid.offset(57, 1, 39), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(57, 2, 39), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(70, 1, 39), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(mid.offset(71, 1, 39), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(71, 2, 39), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(52, 1, 44), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST));
        data.enqueueChunkBuild(mid.offset(76, 1, 44), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.WEST));
        queueServerRack(data, mid.offset(51, 1, 30), Direction.EAST, true);
        queueServerRack(data, mid.offset(77, 1, 30), Direction.WEST, false);
        data.getStrobePositions().add(mid.offset(52, 5, 38));
        data.getStrobePositions().add(mid.offset(76, 5, 38));

        // Zone 9: Decon Airlock [81..94, 52..68] — decon_chamber_controller FLUSH at dy=1!
        carveRoom(data, mid, 81, 94, 52, 68, 5, tile, white, gray, light);
        dressIndustrialRoom(data, mid, 81, 94, 52, 68, 5, 6, Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
        openDoorway(data, mid, 81, 81, 59, 61, 1, 3);
        openDoorway(data, mid, 94, 95, 59, 61, 1, 3);
        for (int lx : new int[]{82, 85, 88, 91}) {
            BlockPos lp = mid.offset(lx, 5, 60);
            data.enqueueChunkBuild(lp, light);
            data.getDeconCeilingLampPositions().add(lp.immutable());
            // Flush ceiling-mounted decon nozzle ribs (never floating at dy=4!)
            data.enqueueChunkBuild(mid.offset(lx, 5, 57), Blocks.IRON_BLOCK.defaultBlockState());
            data.enqueueChunkBuild(mid.offset(lx, 5, 63), Blocks.IRON_BLOCK.defaultBlockState());
        }
        // Solid hazard floor threshold leading into Decon bulkhead
        for (int lz = 59; lz <= 61; lz++) {
            data.enqueueChunkBuild(mid.offset(92, 0, lz), Blocks.YELLOW_CONCRETE.defaultBlockState());
            data.enqueueChunkBuild(mid.offset(82, 0, lz), Blocks.YELLOW_CONCRETE.defaultBlockState());
        }
        // Observation window strip on north & south airlock walls
        for (int lx = 84; lx <= 91; lx++) {
            data.enqueueChunkBuild(mid.offset(lx, 2, 52), Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
            data.enqueueChunkBuild(mid.offset(lx, 2, 68), Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState());
        }
        // Solid support beneath controller, controller placed FLUSH at dy=1!
        data.enqueueChunkBuild(data.getDeconControllerPos().below(), tile);
        data.enqueueChunkBuild(data.getDeconControllerPos(),
                BaseNexusMod.DECON_CHAMBER_BLOCK.get().defaultBlockState().setValue(DecontaminationChamberBlock.FACING, Direction.EAST));
        // Flush bulkhead frame inside wall at lx=94 + 2 weld bolts embedded FLUSH in side frame jambs!
        frameBulkheadWallEW(data, data.getDeconGatePos());
        queueBulkheadDoor3x3(data, data.getDeconGatePos(), Direction.EAST, false, true);
        BlockPos boltN = mid.offset(94, 2, 58);
        BlockPos boltS = mid.offset(94, 2, 62);
        data.enqueueChunkBuild(boltN, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.enqueueChunkBuild(boltS, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.getDeconWeldBoltPositions().add(boltN.immutable());
        data.getDeconWeldBoltPositions().add(boltS.immutable());
        data.enqueueChunkBuild(mid.offset(84, 1, 65), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.NORTH));
        data.enqueueChunkBuild(mid.offset(83, 1, 65), Blocks.POLISHED_BASALT.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(83, 1, 54), Blocks.POLISHED_BASALT.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(84, 1, 54), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        data.getStrobePositions().add(mid.offset(86, 5, 54));
        data.getStrobePositions().add(mid.offset(86, 5, 66));

        // Zone 10: Cargo Lift Chamber [95..109, 52..68]
        carveRoom(data, mid, 95, 109, 52, 68, 6, Blocks.IRON_BLOCK.defaultBlockState(), slate, Blocks.IRON_BLOCK.defaultBlockState(), light);
        dressIndustrialRoom(data, mid, 95, 109, 52, 68, 6, 7, Blocks.YELLOW_CONCRETE.defaultBlockState());
        openDoorway(data, mid, 95, 95, 59, 61, 1, 3);
        data.enqueueChunkBuild(data.getLiftHatchPos(), Blocks.IRON_BARS.defaultBlockState());
    }

    // -------------------------------------------------------------------------
    // Zones 11-14: Surface 128x128 (8x8 chunks) Megacomplex
    // -------------------------------------------------------------------------

    private static void queueSurfaceMegacomplex(PrologueSavedData data, BlockPos o) {
        BlockState concrete = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState darkSlab = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState asphalt = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState floor = Blocks.POLISHED_ANDESITE.defaultBlockState();
        BlockState hazard = Blocks.YELLOW_CONCRETE.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState ochre = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
        BlockState mycelium = Blocks.MYCELIUM.defaultBlockState();
        BlockState flesh = Blocks.NETHER_WART_BLOCK.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // Pass 1: Two-pass 128x128 excavation — clear full surface cavity + solid concrete skirt (flags 2|16)
        for (int lx = 0; lx < COMPLEX_SIZE; lx++) {
            for (int lz = 0; lz < COMPLEX_SIZE; lz++) {
                boolean courtyard = lx >= 48 && lx <= 80 && lz >= 48 && lz <= 80;
                boolean helipad = lx >= 96 && lx <= 116 && lz >= 82 && lz <= 102;
                boolean westBreach = lx <= 38;
                boolean road = (lz >= 58 && lz <= 64) || (lx >= 61 && lx <= 67);
                boolean perimeterEdge = lx <= 2 || lx >= 125 || lz <= 2 || lz >= 125;
                int h = Math.abs((lx * 37 + lz * 19) ^ (lx * lz));

                // Foundation skirt sealing hills/caves underneath perimeter & central zones
                if (perimeterEdge || courtyard || helipad || road) {
                    data.enqueueChunkBuild(o.offset(lx, -1, lz), Blocks.STONE_BRICKS.defaultBlockState());
                    data.enqueueChunkBuild(o.offset(lx, -2, lz), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
                }

                BlockState top;
                if (helipad) {
                    boolean border = lx == 96 || lx == 116 || lz == 82 || lz == 102;
                    boolean hLeft = lx == 102 && lz >= 87 && lz <= 97;
                    boolean hRight = lx == 110 && lz >= 87 && lz <= 97;
                    boolean hBar = lz == 92 && lx >= 102 && lx <= 110;
                    top = (border || hLeft || hRight || hBar) ? hazard : asphalt;
                } else if (courtyard) {
                    top = (Math.abs(lx - 64) == 15 || Math.abs(lz - 64) == 15) ? hazard : floor;
                } else if (westBreach) {
                    // Organic clustered breach terrain (zero checkerboard!)
                    double blob = organicNoise(lx, lz);
                    if (blob > 0.78D && lx <= 26) {
                        top = flesh;
                    } else if (blob > 0.48D && lx <= 36 - Math.abs(lz - 64) * 0.12D) {
                        top = mycelium;
                    } else if (blob > 0.25D) {
                        top = Blocks.COARSE_DIRT.defaultBlockState();
                    } else {
                        top = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
                    }
                } else {
                    top = road ? asphalt : concrete;
                }
                data.enqueueChunkBuild(o.offset(lx, 0, lz), top);
                // Clear trees/terrain inside full active footprint (dy = 1..8)
                if (courtyard || helipad || road || perimeterEdge
                        || (lx >= 94 && lx <= 118 && lz >= 14 && lz <= 114)
                        || (lx >= 28 && lx <= 72 && lz >= 10 && lz <= 26)) {
                    for (int dy = 1; dy <= 8; dy++) {
                        data.enqueueChunkBuild(o.offset(lx, dy, lz), air);
                    }
                }
            }
        }

        // Perimeter Fortress Wall + Deep Retaining Skirts (-6..0) so ZERO sliced cliffs hover over courtyard!
        for (int i = 0; i < COMPLEX_SIZE; i++) {
            // Deep retaining foundations along all 4 outer borders
            for (int ry = -6; ry <= -1; ry++) {
                BlockState skirt = (ry <= -3) ? darkSlab : Blocks.STONE_BRICKS.defaultBlockState();
                data.enqueueChunkBuild(o.offset(i, ry, 0), skirt);
                data.enqueueChunkBuild(o.offset(i, ry, 127), skirt);
                data.enqueueChunkBuild(o.offset(0, ry, i), skirt);
                data.enqueueChunkBuild(o.offset(127, ry, i), skirt);
            }
            // Outer retaining collar / terrace curb + clearing overhanging hillside blocks up to dy=10
            for (int dy = 2; dy <= 10; dy++) {
                data.enqueueChunkBuild(o.offset(i, dy, -1), air);
                data.enqueueChunkBuild(o.offset(i, dy, 128), air);
                data.enqueueChunkBuild(o.offset(-1, dy, i), air);
                data.enqueueChunkBuild(o.offset(128, dy, i), air);
            }
            for (int ry = -6; ry <= 0; ry++) {
                data.enqueueChunkBuild(o.offset(i, ry, -1), asphalt);
                data.enqueueChunkBuild(o.offset(i, ry, 128), asphalt);
                data.enqueueChunkBuild(o.offset(-1, ry, i), asphalt);
                data.enqueueChunkBuild(o.offset(128, ry, i), asphalt);
            }
            boolean westOpen = i >= 34 && i <= 92;
            boolean eastGate = i >= 59 && i <= 61;
            data.enqueueChunkBuild(o.offset(i, 1, -1), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());
            data.enqueueChunkBuild(o.offset(i, 1, 128), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());
            if (!westOpen) data.enqueueChunkBuild(o.offset(-1, 1, i), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());
            if (!eastGate) data.enqueueChunkBuild(o.offset(128, 1, i), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());

            for (int dy = 1; dy <= 5; dy++) {
                boolean breachN = i <= 36 && dy > (i % 3 + 1);
                boolean breachS = i <= 36 && dy > ((i + 1) % 3 + 1);
                if (!breachN) data.enqueueChunkBuild(o.offset(i, dy, 0), dy == 5 ? concrete : darkSlab);
                if (!breachS) data.enqueueChunkBuild(o.offset(i, dy, 127), dy == 5 ? concrete : darkSlab);
            }
            if (i < 34 || i > 92) {
                for (int dy = 1; dy <= 4; dy++) {
                    data.enqueueChunkBuild(o.offset(0, dy, i), (i % 7 == 0 && dy == 4) ? flesh : darkSlab);
                }
            } else if (i % 8 == 0) {
                data.enqueueChunkBuild(o.offset(0, 1, i), Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState());
                data.enqueueChunkBuild(o.offset(0, 2, i), flesh);
            }
            for (int dy = 1; dy <= 5; dy++) {
                boolean gate = i >= 59 && i <= 61 && dy <= 3;
                if (!gate) {
                    data.enqueueChunkBuild(o.offset(127, dy, i), dy == 5 ? concrete : darkSlab);
                }
            }
        }

        // Zone 11: Central Courtyard Outdoors Base Core T5 (facilityLocked=true!)
        for (int cx = 60; cx <= 68; cx += 8) {
            for (int cz = 60; cz <= 68; cz += 8) {
                for (int dy = 1; dy <= 6; dy++) {
                    data.enqueueChunkBuild(o.offset(cx, dy, cz), dy == 6 ? light : Blocks.IRON_BLOCK.defaultBlockState());
                }
            }
        }
        data.enqueueChunkBuild(data.getCoreT5Pos(), BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(data.getDecoyBeaconPos(), BaseNexusMod.DECOY_BEACON_BLOCK.get().defaultBlockState());

        // Zone 12: West Breach Watchtower & Smoldering Ruins
        queueWatchtower(data, o.offset(14, 1, 22), true, ochre);
        data.enqueueChunkBuild(o.offset(18, 1, 48), Blocks.CAMPFIRE.defaultBlockState());
        data.enqueueChunkBuild(o.offset(24, 1, 78), Blocks.CAMPFIRE.defaultBlockState());
        data.enqueueChunkBuild(o.offset(10, 1, 66), Blocks.MAGMA_BLOCK.defaultBlockState());

        // Zone 13: East Garrison + Watchtowers + Surface Exit Bunker + Flush PrologueBulkheadDoor
        queueWatchtower(data, o.offset(114, 1, 18), false, ochre);
        queueWatchtower(data, o.offset(114, 1, 108), false, ochre);
        frameBulkheadWallEW(data, data.getSurfaceGatePos());
        queueBulkheadDoor3x3(data, data.getSurfaceGatePos(), Direction.EAST, true, false);
        for (int lx = 97; lx <= 108; lx++) {
            for (int lz = 54; lz <= 66; lz++) {
                for (int dy = 1; dy <= 4; dy++) {
                    boolean shell = dy == 4 || lx == 97 || lz == 54 || lz == 66
                            || (lx == 108 && !(lz >= 58 && lz <= 62 && dy <= 3));
                    data.enqueueChunkBuild(o.offset(lx, dy, lz), shell
                            ? ((dy == 4 && lx == 102 && lz == 60) ? light : concrete)
                            : air);
                }
            }
        }
        // Helipad corner beacons
        for (int hx : new int[]{96, 116}) {
            for (int hz : new int[]{82, 102}) {
                data.enqueueChunkBuild(o.offset(hx, 1, hz), ochre);
            }
        }

        // Zone 14: North Power Plant [28..92, 10..26] — CONTINUOUS 1-block-step cable chains to Core T5!
        BlockPos pw = o.offset(34, 1, 14);
        data.enqueueChunkBuild(pw.offset(0, 0, 0), BaseNexusMod.RELIC_SOLAR_ARRAY_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(pw.offset(8, 0, 0), BaseNexusMod.RELIC_RTG_CORE_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(pw.offset(16, 0, 0), BaseNexusMod.DIESEL_ATS_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(pw.offset(24, 0, 0), BaseNexusMod.NEXUS_CAPACITOR_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(pw.offset(30, 0, 0), BaseNexusMod.POWER_RELAY_POLE_BLOCK.get().defaultBlockState());
        // Vertical feeders from EVERY power plant generator down into trunk lz=18
        for (int gx : new int[]{34, 42, 50, 58, 64}) {
            for (int lz = 15; lz <= 18; lz++) {
                data.enqueueChunkBuild(o.offset(gx, 1, lz), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
            }
        }
        // Continuous horizontal bus (34..64, 1, 18)
        for (int lx = 34; lx <= 64; lx++) {
            data.enqueueChunkBuild(o.offset(lx, 1, 18), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
        // Continuous south trunk (64, 1, 18..63) directly into Core T5 at (64, 1, 64)!
        for (int lz = 18; lz <= 63; lz++) {
            data.enqueueChunkBuild(o.offset(64, 1, lz), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
        // V25: 10m outer terraced retaining apron clearing hillside spill-over onto concrete!
        BlockState terraceStone = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState terraceDirt = Blocks.COARSE_DIRT.defaultBlockState();
        for (int i = -2; i <= COMPLEX_SIZE + 1; i++) {
            for (int d = 2; d <= 10; d++) {
                boolean near = d <= 4;
                boolean midD = d <= 7;
                int floorY = near ? 0 : (midD ? -1 : -2);
                BlockState cap = near ? terraceStone : terraceDirt;
                // Clear overhanging hillside/trees up to dy=10 (sparse outside d=5 to stay queue-lean)
                if (d <= 5 || (i & 1) == 0) {
                    int[] xs = new int[]{i, i, -d, COMPLEX_SIZE - 1 + d};
                    int[] zs = new int[]{-d, COMPLEX_SIZE - 1 + d, i, i};
                    for (int side = 0; side < 4; side++) {
                        int tx = xs[side];
                        int tz = zs[side];
                        if (near) {
                            data.enqueueChunkBuild(o.offset(tx, floorY, tz), cap);
                            data.enqueueChunkBuild(o.offset(tx, floorY - 1, tz), darkSlab);
                        }
                        for (int dy = floorY + 1; dy <= 10; dy++) {
                            data.enqueueChunkBuild(o.offset(tx, dy, tz), air);
                        }
                    }
                }
            }
        }

        // Courtyard perimeter defensive barricades & supply crates
        for (int cz : new int[]{46, 54, 74, 82}) {
            data.enqueueChunkBuild(o.offset(82, 1, cz), Blocks.ANDESITE_WALL.defaultBlockState());
            data.enqueueChunkBuild(o.offset(83, 1, cz), Blocks.GRAY_CONCRETE.defaultBlockState());
        }
        data.enqueueChunkBuild(o.offset(84, 1, 56), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.WEST));
        data.enqueueChunkBuild(o.offset(84, 1, 72), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.WEST));
    }

    private static void carveWalkableStairwellsAndGuides(PrologueSavedData data, BlockPos ug, BlockPos mid, BlockPos o) {
        BlockState stepMat = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState guideMat = Blocks.CYAN_CONCRETE.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState wall = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // 1. Wide 3x4 B2 -> B1 stairwell (Seed-Zero Vault East lane lx=75..77, lz=68..61 -> Checkpoint Alpha facing Decon!)
        // Clear of GalleryGatePos (64, mid+1, 51) and SeedZeroPedestal (64, ug+1, 58) with open ceiling hatch!
        for (int step = 0; step < 8; step++) {
            int lz = 68 - step;
            int stepY = ug.getY() + 1 + step;
            int topClearY = mid.getY() + 4;
            for (int dx = -1; dx <= 1; dx++) {
                int lx = 76 + dx;
                BlockState sBlock = (dx == 0) ? (step % 2 == 0 ? light : guideMat) : stepMat;
                data.enqueueChunkBuild(new BlockPos(ug.getX() + lx, stepY, ug.getZ() + lz), sBlock);
                data.enqueueChunkBuild(new BlockPos(ug.getX() + lx, stepY - 1, ug.getZ() + lz), wall);
                // Clear continuous >= 3-4 block headroom straight up through mid+4 (ZERO ceiling trap!)
                for (int y = stepY + 1; y <= topClearY; y++) {
                    data.enqueueChunkBuild(new BlockPos(ug.getX() + lx, y, ug.getZ() + lz), air);
                }
            }
            // Enclosing stairwell side walls
            for (int y = stepY; y <= Math.min(mid.getY() + 4, stepY + 4); y++) {
                data.enqueueChunkBuild(new BlockPos(ug.getX() + 74, y, ug.getZ() + lz), wall);
                data.enqueueChunkBuild(new BlockPos(ug.getX() + 78, y, ug.getZ() + lz), wall);
            }
        }
        // Ensure top landing at Checkpoint Alpha (lz=60, lx=75..77 facing Decon Airlock!) & Seed-Zero entry (lz=69) are wide open
        for (int lx = 75; lx <= 77; lx++) {
            for (int dy = 1; dy <= 4; dy++) {
                data.enqueueChunkBuild(mid.offset(lx, dy, 60), air);
                data.enqueueChunkBuild(ug.offset(lx, dy, 69), air);
            }
        }
        // Chevron link from Seed-Zero Pedestal (64,69) East to Stair 1 entry (76,69)
        for (int lx = 64; lx <= 76; lx += 2) {
            data.enqueueChunkBuild(ug.offset(lx, 0, 69), guideMat);
        }

        // 2. Wide 3x4 B1 -> Surface emergency ramp/stairwell (Cargo Lift x=98 -> Exit Bunker x=105!)
        for (int step = 0; step < 8; step++) {
            int lx = 98 + step;
            int stepY = mid.getY() + 1 + step;
            int topClearY = o.getY() + 4;
            for (int dz = -1; dz <= 1; dz++) {
                int lz = 56 + dz;
                BlockState sBlock = (dz == 0) ? (step % 2 == 0 ? light : guideMat) : stepMat;
                data.enqueueChunkBuild(new BlockPos(mid.getX() + lx, stepY, mid.getZ() + lz), sBlock);
                data.enqueueChunkBuild(new BlockPos(mid.getX() + lx, stepY - 1, mid.getZ() + lz), wall);
                for (int y = stepY + 1; y <= topClearY; y++) {
                    data.enqueueChunkBuild(new BlockPos(mid.getX() + lx, y, mid.getZ() + lz), air);
                }
            }
            for (int y = stepY; y <= Math.min(o.getY() + 4, stepY + 4); y++) {
                data.enqueueChunkBuild(new BlockPos(mid.getX() + lx, y, mid.getZ() + 54), wall);
                data.enqueueChunkBuild(new BlockPos(mid.getX() + lx, y, mid.getZ() + 58), wall);
            }
        }
        for (int lz = 55; lz <= 57; lz++) {
            for (int dy = 1; dy <= 4; dy++) {
                data.enqueueChunkBuild(o.offset(106, dy, lz), air);
                data.enqueueChunkBuild(mid.offset(97, dy, lz), air);
            }
        }

        // 3. Flush glowing floor chevron guide strips (Escape Wayfinding!)
        for (int lz = 96; lz >= 74; lz -= 2) {
            data.enqueueChunkBuild(ug.offset(64, 0, lz), guideMat);
        }
        for (int lx = 66; lx <= 80; lx += 2) {
            data.enqueueChunkBuild(mid.offset(lx, 0, 60), guideMat);
        }
        for (int lx = 109; lx <= 126; lx += 2) {
            data.enqueueChunkBuild(o.offset(lx, 0, 60), guideMat);
        }
    }

    private static void queueWatchtower(PrologueSavedData data, BlockPos base, boolean ruined, BlockState beacon) {
        BlockState leg = ruined ? Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState() : Blocks.IRON_BLOCK.defaultBlockState();
        BlockState deck = Blocks.GRAY_CONCRETE.defaultBlockState();
        int topH = ruined ? 5 : 9;
        for (int dx = 0; dx <= 5; dx += 5) {
            for (int dz = 0; dz <= 5; dz += 5) {
                int h = ruined && dx == 0 ? 3 : topH;
                for (int dy = 0; dy < h; dy++) {
                    data.enqueueChunkBuild(base.offset(dx, dy, dz), leg);
                }
            }
        }
        for (int dx = 0; dx <= 5; dx++) {
            for (int dz = 0; dz <= 5; dz++) {
                if (ruined && dx == 0 && dz < 3) continue;
                data.enqueueChunkBuild(base.offset(dx, topH, dz), deck);
            }
        }
        if (ruined) {
            data.enqueueChunkBuild(base.offset(2, topH + 1, 2), Blocks.CAMPFIRE.defaultBlockState());
            data.enqueueChunkBuild(base.offset(3, topH + 1, 3), Blocks.NETHER_WART_BLOCK.defaultBlockState());
        } else {
            data.enqueueChunkBuild(base.offset(2, topH + 1, 2), beacon);
            data.enqueueChunkBuild(base.offset(2, topH + 2, 2), Blocks.IRON_BARS.defaultBlockState());
        }
    }

    private static void carveRoom(PrologueSavedData data, BlockPos origin,
                                  int x0, int x1, int z0, int z1, int height,
                                  BlockState floor, BlockState wall, BlockState trim, BlockState light) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState shell = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                // Watertight floor & ceiling outer caps sealing aquifers/caves!
                data.enqueueChunkBuild(origin.offset(lx, -1, lz), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                data.enqueueChunkBuild(origin.offset(lx, height + 1, lz), shell);
                for (int dy = 0; dy <= height; dy++) {
                    BlockPos p = origin.offset(lx, dy, lz);
                    if (dy == 0) {
                        data.enqueueChunkBuild(p, floor);
                    } else if (dy == height) {
                        // Clean straight architectural ceiling light grid (ZERO diagonal zig-zags!)
                        boolean lamp = ((lx - x0) % 6 == 3) && ((lz - z0) % 4 == 2)
                                && lx > x0 + 1 && lx < x1 - 1 && lz > z0 + 1 && lz < z1 - 1;
                        data.enqueueChunkBuild(p, lamp ? light : trim);
                    } else if (lx == x0 || lx == x1 || lz == z0 || lz == z1) {
                        data.enqueueChunkBuild(p, dy == 1 ? trim : wall);
                    } else {
                        data.enqueueChunkBuild(p, air);
                    }
                }
            }
        }
    }

    private static void dressIndustrialRoom(PrologueSavedData data, BlockPos origin,
                                            int x0, int x1, int z0, int z1, int height,
                                            int bayStep, BlockState accentStrip) {
        BlockState pillar = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState beam = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState hazard = Blocks.YELLOW_CONCRETE.defaultBlockState();
        BlockState dark = Blocks.BLACK_CONCRETE.defaultBlockState();

        // 1. Structural corner columns
        int[][] corners = new int[][]{{x0 + 1, z0 + 1}, {x1 - 1, z0 + 1}, {x0 + 1, z1 - 1}, {x1 - 1, z1 - 1}};
        for (int[] c : corners) {
            for (int dy = 1; dy < height; dy++) {
                data.enqueueChunkBuild(origin.offset(c[0], dy, c[1]), dy == 1 || dy == height - 1 ? iron : pillar);
            }
        }

        // 2. Wall bay support ribs, recessed wall light strips & ceiling steel trusses
        int midX = (x0 + x1) / 2;
        int midZ = (z0 + z1) / 2;
        for (int lx = x0 + bayStep; lx <= x1 - bayStep; lx += bayStep) {
            if (Math.abs(lx - midX) <= 3) continue; // keep North/South central doorways wide open
            for (int dy = 1; dy < height; dy++) {
                data.enqueueChunkBuild(origin.offset(lx, dy, z0 + 1), dy == height - 1 ? iron : pillar);
                data.enqueueChunkBuild(origin.offset(lx, dy, z1 - 1), dy == height - 1 ? iron : pillar);
            }
            // Overhead beam spanning across room at ceiling soffit (dy = height - 1)
            if (height >= 5) {
                for (int lz = z0 + 2; lz <= z1 - 2; lz++) {
                    data.enqueueChunkBuild(origin.offset(lx, height - 1, lz),
                            (lz % 6 == 0) ? light : beam);
                }
            }
            // Recessed fluorescent light strips along perimeter walls
            data.enqueueChunkBuild(origin.offset(lx + 2 < x1 - 1 ? lx + 2 : lx - 2, 2, z0), light);
            data.enqueueChunkBuild(origin.offset(lx + 2 < x1 - 1 ? lx + 2 : lx - 2, 2, z0 + 1),
                    accentStrip.is(Blocks.YELLOW_CONCRETE) ? bars : accentStrip);
            data.enqueueChunkBuild(origin.offset(lx + 2 < x1 - 1 ? lx + 2 : lx - 2, 2, z1), light);
            data.enqueueChunkBuild(origin.offset(lx + 2 < x1 - 1 ? lx + 2 : lx - 2, 2, z1 - 1),
                    accentStrip.is(Blocks.YELLOW_CONCRETE) ? bars : accentStrip);
        }
        for (int lz = z0 + bayStep; lz <= z1 - bayStep; lz += bayStep) {
            if (Math.abs(lz - midZ) <= 3) continue; // keep East/West central doorways wide open
            for (int dy = 1; dy < height; dy++) {
                data.enqueueChunkBuild(origin.offset(x0 + 1, dy, lz), dy == height - 1 ? iron : pillar);
                data.enqueueChunkBuild(origin.offset(x1 - 1, dy, lz), dy == height - 1 ? iron : pillar);
            }
        }

        // 3. Alternating floor caution border along inner perimeter
        for (int lx = x0 + 1; lx <= x1 - 1; lx++) {
            BlockState b = (lx % 2 == 0) ? hazard : dark;
            if (Math.abs(lx - midX) > 3) {
                data.enqueueChunkBuild(origin.offset(lx, 0, z0 + 1), b);
                data.enqueueChunkBuild(origin.offset(lx, 0, z1 - 1), b);
            }
        }
    }

    private static void dressCheckpointAlpha(PrologueSavedData data, BlockPos mid) {
        BlockState gray = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState yellow = Blocks.YELLOW_CONCRETE.defaultBlockState();
        BlockState dark = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState pane = Blocks.CYAN_STAINED_GLASS_PANE.defaultBlockState();
        BlockState clearPane = Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState crate = Blocks.POLISHED_BASALT.defaultBlockState();
        BlockState sandbag = Blocks.SANDSTONE_WALL.defaultBlockState();
        BlockState barrier = Blocks.ANDESITE_WALL.defaultBlockState();

        // 1. Glass Security Guard Booth on West Flank [lx=50..56, lz=54..59]
        for (int lx = 50; lx <= 56; lx++) {
            for (int lz = 54; lz <= 59; lz++) {
                data.enqueueChunkBuild(mid.offset(lx, 0, lz), dark);
                boolean edge = lx == 50 || lx == 56 || lz == 54 || lz == 59;
                boolean door = lx == 56 && (lz == 57 || lz == 58);
                data.enqueueChunkBuild(mid.offset(lx, 4, lz), (lx == 53 && lz == 56) ? light : gray);
                if (!edge || door) continue;
                data.enqueueChunkBuild(mid.offset(lx, 1, lz), gray);
                data.enqueueChunkBuild(mid.offset(lx, 2, lz), (lx == 56 || lz == 59) ? clearPane : pane);
                data.enqueueChunkBuild(mid.offset(lx, 3, lz), iron);
            }
        }
        // Booth control desk + telemetry terminal + server rack inside (NO CryoManifoldConsole!)
        queueServerRack(data, mid.offset(51, 1, 55), Direction.SOUTH, true);
        data.enqueueChunkBuild(mid.offset(52, 1, 55), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(52, 2, 55), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(53, 1, 55), BaseNexusMod.TELEMETRY_MONITOR.get().defaultBlockState());
        data.enqueueChunkBuild(mid.offset(54, 1, 55), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));

        // 2. Staggered Tactical Jersey Barriers + Sandbag Cover Lanes (keep central lane lx=63..65 open!)
        for (int lx : new int[]{54, 55, 58, 70, 73, 74}) {
            data.enqueueChunkBuild(mid.offset(lx, 1, 64), barrier);
            data.enqueueChunkBuild(mid.offset(lx, 1, 69), gray);
            if (lx == 55 || lx == 73) {
                data.enqueueChunkBuild(mid.offset(lx, 2, 69), yellow);
            }
        }
        for (int lx : new int[]{56, 57, 71, 72}) {
            data.enqueueChunkBuild(mid.offset(lx, 1, 58), sandbag);
        }

        // 3. Fallen-guard cover + loot barrel (exact pos mid.offset(60, 1, 62) stocked by finalizePlacedBlockEntities!)
        data.enqueueChunkBuild(mid.offset(59, 1, 62), barrier);
        data.enqueueChunkBuild(mid.offset(60, 1, 62), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        data.enqueueChunkBuild(mid.offset(61, 1, 62), Blocks.REDSTONE_BLOCK.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(62, 1, 62), sandbag);

        // 4. Supply Crate Clusters on NE / SW flanks
        for (int dy = 1; dy <= 2; dy++) {
            data.enqueueChunkBuild(mid.offset(75, dy, 55), dy == 1 ? crate : Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.WEST));
            data.enqueueChunkBuild(mid.offset(76, dy, 55), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            data.enqueueChunkBuild(mid.offset(51, dy, 71), dy == 1 ? crate : Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.NORTH));
        }
        data.enqueueChunkBuild(mid.offset(77, 1, 55), crate);
        data.enqueueChunkBuild(mid.offset(76, 1, 56), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        data.enqueueChunkBuild(mid.offset(52, 1, 72), crate);

        // 5. Anchored Security Fence Divider (posts grounded cleanly on ends — zero floating bars!)
        data.enqueueChunkBuild(mid.offset(50, 1, 66), gray);
        data.enqueueChunkBuild(mid.offset(50, 2, 66), gray);
        data.enqueueChunkBuild(mid.offset(56, 1, 66), gray);
        data.enqueueChunkBuild(mid.offset(56, 2, 66), gray);
        data.enqueueChunkBuild(mid.offset(60, 1, 66), gray);
        data.enqueueChunkBuild(mid.offset(60, 2, 66), gray);
        data.enqueueChunkBuild(mid.offset(68, 1, 66), gray);
        data.enqueueChunkBuild(mid.offset(68, 2, 66), gray);
        data.enqueueChunkBuild(mid.offset(78, 1, 66), gray);
        data.enqueueChunkBuild(mid.offset(78, 2, 66), gray);
        for (int lx = 51; lx <= 55; lx++) {
            data.enqueueChunkBuild(mid.offset(lx, 1, 66), bars);
            data.enqueueChunkBuild(mid.offset(lx, 2, 66), bars);
        }
        for (int lx = 69; lx <= 77; lx++) {
            data.enqueueChunkBuild(mid.offset(lx, 1, 66), bars);
            data.enqueueChunkBuild(mid.offset(lx, 2, 66), bars);
        }
        // Keycard consoles flanking North Gallery bulkhead & East Decon bulkhead
        data.enqueueChunkBuild(mid.offset(62, 1, 53), Blocks.LODESTONE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(62, 2, 53), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(66, 1, 53), Blocks.LODESTONE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(79, 1, 58), Blocks.LODESTONE.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(79, 2, 58), Blocks.OBSERVER.defaultBlockState());
        data.enqueueChunkBuild(mid.offset(79, 1, 62), Blocks.LODESTONE.defaultBlockState());
        for (int lx = 63; lx <= 65; lx++) {
            data.enqueueChunkBuild(mid.offset(lx, 0, 53), yellow);
        }
        for (int lz = 59; lz <= 61; lz++) {
            data.enqueueChunkBuild(mid.offset(78, 0, lz), yellow);
            data.enqueueChunkBuild(mid.offset(79, 0, lz), dark);
        }
    }

    private static void frameBulkheadWallNS(PrologueSavedData data, BlockPos center) {
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        for (int dy = 0; dy <= 3; dy++) {
            data.enqueueChunkBuild(center.offset(-2, dy, 0), iron);
            data.enqueueChunkBuild(center.offset(2, dy, 0), iron);
        }
        for (int dx = -1; dx <= 1; dx++) {
            data.enqueueChunkBuild(center.offset(dx, 3, 0), iron);
        }
    }

    private static void frameBulkheadWallEW(PrologueSavedData data, BlockPos center) {
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        for (int dy = 0; dy <= 3; dy++) {
            data.enqueueChunkBuild(center.offset(0, dy, -2), iron);
            data.enqueueChunkBuild(center.offset(0, dy, 2), iron);
        }
        for (int dz = -1; dz <= 1; dz++) {
            data.enqueueChunkBuild(center.offset(0, 3, dz), iron);
        }
    }

    private static void queueBulkheadDoor3x3(PrologueSavedData data, BlockPos center, Direction facing, boolean open, boolean locked) {
        Direction side = facing.getClockWise();
        for (int ds = -1; ds <= 1; ds++) {
            PrologueBulkheadDoorBlock.DoorPart part = (ds < 0)
                    ? PrologueBulkheadDoorBlock.DoorPart.LEFT
                    : (ds > 0 ? PrologueBulkheadDoorBlock.DoorPart.RIGHT : PrologueBulkheadDoorBlock.DoorPart.CENTER);
            BlockState bs = BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get().defaultBlockState()
                    .setValue(PrologueBulkheadDoorBlock.FACING, facing)
                    .setValue(PrologueBulkheadDoorBlock.OPEN, open)
                    .setValue(PrologueBulkheadDoorBlock.LOCKED, locked)
                    .setValue(PrologueBulkheadDoorBlock.PART, part);
            for (int dy = 0; dy <= 2; dy++) {
                data.enqueueChunkBuild(center.relative(side, ds).above(dy), bs);
            }
        }
    }

    private static void openDoorway(PrologueSavedData data, BlockPos origin, int x0, int x1, int z0, int z1, int y0, int y1) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int dy = y0; dy <= y1; dy++) {
                    data.enqueueChunkBuild(origin.offset(lx, dy, lz), air);
                }
            }
        }
    }

    private static void queueLocker(PrologueSavedData data, BlockPos lowerPos, Direction facing, LockerRole role) {
        BlockState lower = BaseNexusMod.TACTICAL_LOCKER_BLOCK.get().defaultBlockState()
                .setValue(TacticalLockerBlock.FACING, facing)
                .setValue(TacticalLockerBlock.OPEN, false)
                .setValue(TacticalLockerBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(TacticalLockerBlock.ROLE, role);
        BlockState upper = lower.setValue(TacticalLockerBlock.HALF, DoubleBlockHalf.UPPER);
        data.enqueueChunkBuild(lowerPos, lower);
        data.enqueueChunkBuild(lowerPos.above(), upper);
        data.getLockerPositions().add(lowerPos.immutable());
    }

    private static void queueSpecimenTank(PrologueSavedData data, BlockPos lowerPos, Direction facing, boolean breached) {
        BlockState lower = BaseNexusMod.VIREX_SPECIMEN_TANK_BLOCK.get().defaultBlockState()
                .setValue(VirexSpecimenTankBlock.FACING, facing)
                .setValue(VirexSpecimenTankBlock.BREACHED, breached)
                .setValue(VirexSpecimenTankBlock.HALF, DoubleBlockHalf.LOWER);
        data.enqueueChunkBuild(lowerPos, lower);
        data.enqueueChunkBuild(lowerPos.above(), lower.setValue(VirexSpecimenTankBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void queueServerRack(PrologueSavedData data, BlockPos lowerPos, Direction facing, boolean damaged) {
        BlockState lower = BaseNexusMod.ARIA_SERVER_RACK_BLOCK.get().defaultBlockState()
                .setValue(AriaServerRackBlock.FACING, facing)
                .setValue(AriaServerRackBlock.DAMAGED, damaged)
                .setValue(AriaServerRackBlock.HALF, DoubleBlockHalf.LOWER);
        data.enqueueChunkBuild(lowerPos, lower);
        data.enqueueChunkBuild(lowerPos.above(), lower.setValue(AriaServerRackBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void queueConsole(PrologueSavedData data, BlockPos pos, Direction facing) {
        data.enqueueChunkBuild(pos, BaseNexusMod.CRYO_MANIFOLD_CONSOLE_BLOCK.get().defaultBlockState()
                .setValue(CryoManifoldConsoleBlock.FACING, facing));
    }

    private static void placeServerRackNow(ServerLevel sl, BlockPos lowerPos, Direction facing, boolean damaged) {
        BlockState lower = BaseNexusMod.ARIA_SERVER_RACK_BLOCK.get().defaultBlockState()
                .setValue(AriaServerRackBlock.FACING, facing)
                .setValue(AriaServerRackBlock.DAMAGED, damaged)
                .setValue(AriaServerRackBlock.HALF, DoubleBlockHalf.LOWER);
        sl.setBlock(lowerPos, lower, BUILD_FLAGS);
        sl.setBlock(lowerPos.above(), lower.setValue(AriaServerRackBlock.HALF, DoubleBlockHalf.UPPER), BUILD_FLAGS);
    }

    private static void placeConsoleNow(ServerLevel sl, BlockPos pos, Direction facing) {
        sl.setBlock(pos, BaseNexusMod.CRYO_MANIFOLD_CONSOLE_BLOCK.get().defaultBlockState()
                .setValue(CryoManifoldConsoleBlock.FACING, facing), BUILD_FLAGS);
    }

    private static double organicNoise(int x, int z) {
        double v = Math.sin(x * 0.17D + z * 0.11D) * 0.35D
                + Math.cos(x * 0.09D - z * 0.21D) * 0.35D
                + Math.sin((x + z) * 0.07D) * 0.20D
                + Math.cos(x * 0.31D + z * 0.29D) * 0.10D;
        return Math.max(0.0D, Math.min(1.0D, (v + 1.0D) * 0.5D));
    }

    public static void queueHalfRuin(PrologueSavedData data) {
        BlockPos o = data.getOrigin();
        BlockPos vault = data.getCraterVaultPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cracked = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
        BlockState gravel = Blocks.GRAVEL.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
        BlockState mycelium = Blocks.MYCELIUM.defaultBlockState();
        BlockState wart = Blocks.NETHER_WART_BLOCK.defaultBlockState();
        BlockState fire = Blocks.FIRE.defaultBlockState();
        BlockState slag = BaseNexusMod.VITRIFIED_CRATER_SLAG_BLOCK.get().defaultBlockState();
        BlockState scorchedMyc = BaseNexusMod.SCORCHED_MYCELIUM_BLOCK.get().defaultBlockState();
        BlockState charredFlesh = BaseNexusMod.CHARRED_FLESH_CRUST_BLOCK.get().defaultBlockState();
        BlockState ashLayer = BaseNexusMod.EMBER_ASH_LAYER_BLOCK.get().defaultBlockState();

        // 1. Real organic demolition + V23 concentric aftermath terrain rings across ~50% of surface!
        for (int lx = 2; lx <= 88; lx++) {
            for (int lz = 12; lz <= 116; lz++) {
                double n = organicNoise(lx, lz);
                double dMain = Math.hypot(lx - 52, lz - 64);
                double dNorth = Math.hypot(lx - 34, lz - 46);
                double dSouth = Math.hypot(lx - 38, lz - 84);
                // Protect the breached T5 Core plinth right at (62..66, 62..66)
                if (lx >= 62 && lx <= 66 && lz >= 62 && lz <= 66) continue;

                boolean inMainCrater = dMain <= 14.5D + n * 4.5D;
                boolean inSubCrater = dNorth <= 8.0D + n * 3.0D || dSouth <= 8.5D + n * 3.0D;
                if (inMainCrater || inSubCrater) {
                    int depth = (dMain < 8.0D) ? 2 : 1;
                    for (int dy = 1; dy <= 7; dy++) {
                        data.enqueueChunkRuin(o.offset(lx, dy, lz), air);
                    }
                    for (int dy = 0; dy >= -depth + 1; dy--) {
                        data.enqueueChunkRuin(o.offset(lx, dy, lz), air);
                    }
                    BlockState floor = (dMain <= 8.0D + n * 1.5D) ? slag
                            : (n > 0.72D ? obsidian
                            : (n > 0.50D ? magma
                            : (n > 0.28D ? basalt : blackstone)));
                    data.enqueueChunkRuin(o.offset(lx, -depth, lz), floor);
                    if (n > 0.76D && ((lx * 7 + lz * 13) % 11 == 0)) {
                        data.enqueueChunkRuin(o.offset(lx, -depth, lz), netherrack);
                        data.enqueueChunkRuin(o.offset(lx, -depth + 1, lz), fire);
                    }
                    continue;
                }

                // Concentric aftermath rings around craterCenter (52, 64) — NO checkerboard!
                double dCore = Math.hypot(lx - 64, lz - 64);
                if (dMain <= 16.5D + n * 3.0D) {
                    data.enqueueChunkRuin(o.offset(lx, 0, lz), scorchedMyc);
                    if (n > 0.65D && ((lx * 13 + lz * 7) % 9 == 0)) {
                        data.enqueueChunkRuin(o.offset(lx, 1, lz), ashLayer);
                    }
                } else if (dMain <= 22.5D + n * 3.0D && lx <= 66) {
                    data.enqueueChunkRuin(o.offset(lx, 0, lz), n > 0.40D ? charredFlesh : scorchedMyc);
                    if (n > 0.72D && ((lx * 5 + lz * 11) % 7 == 0)) {
                        data.enqueueChunkRuin(o.offset(lx, 1, lz), ashLayer);
                    }
                } else if (dCore <= 38.0D && lx <= 84) {
                    if (n > 0.68D && lx <= 48) {
                        data.enqueueChunkRuin(o.offset(lx, 0, lz), wart);
                    } else if (n > 0.44D && lx <= 56) {
                        data.enqueueChunkRuin(o.offset(lx, 0, lz), mycelium);
                    } else if (n > 0.30D) {
                        data.enqueueChunkRuin(o.offset(lx, 0, lz), cracked);
                    } else {
                        data.enqueueChunkRuin(o.offset(lx, 0, lz), gravel);
                    }
                    // Scattered rubble piles, ember ash tufts & sparse smoke/fire pockets
                    int h = Math.abs((lx * 31 + lz * 17) ^ (lx * lz));
                    if (n > 0.78D && h % 29 == 0) {
                        data.enqueueChunkRuin(o.offset(lx, 1, lz), Blocks.CAMPFIRE.defaultBlockState());
                    } else if (n < 0.22D && h % 19 == 0) {
                        data.enqueueChunkRuin(o.offset(lx, 1, lz), (h % 2 == 0) ? cracked : Blocks.COBBLESTONE.defaultBlockState());
                    } else if (h % 23 == 0 && dCore <= 30.0D) {
                        data.enqueueChunkRuin(o.offset(lx, 1, lz), ashLayer);
                    }
                    // Blast courtyard pylons & west/central wall fragments outward
                    if ((lx == 60 || lx == 68) && (lz == 60 || lz == 68)) {
                        for (int dy = 3; dy <= 6; dy++) {
                            data.enqueueChunkRuin(o.offset(lx, dy, lz), air);
                        }
                    }
                }
            }
        }

        // Static fallen_soldier_block perimeter corpses around courtyard (always ensures 8 visible fallen defenders!)
        int[][] corpseCoords = new int[][]{
                {78, 52}, {80, 74}, {74, 42}, {74, 86},
                {66, 40}, {66, 88}, {86, 62}, {84, 48}
        };
        com.basenexus.block.FallenSoldierBlock.SoldierVariant[] variants =
                com.basenexus.block.FallenSoldierBlock.SoldierVariant.values();
        Direction[] dirs = new Direction[]{Direction.EAST, Direction.SOUTH, Direction.NORTH, Direction.WEST};
        for (int ci = 0; ci < corpseCoords.length; ci++) {
            int cx = corpseCoords[ci][0];
            int cz = corpseCoords[ci][1];
            data.enqueueChunkRuin(o.offset(cx, 1, cz), BaseNexusMod.FALLEN_SOLDIER_BLOCK.get().defaultBlockState()
                    .setValue(com.basenexus.block.FallenSoldierBlock.FACING, dirs[ci % dirs.length])
                    .setValue(com.basenexus.block.FallenSoldierBlock.VARIANT, variants[ci % variants.length])
                    .setValue(com.basenexus.block.FallenSoldierBlock.LOOTED, false));
        }

        // 2. Collapse North & South West-Half Perimeter Walls into jagged ruins!
        for (int lx = 0; lx <= 58; lx++) {
            double n = organicNoise(lx, 0);
            int maxKeep = 1 + (int) Math.round(n * 2.0D);
            for (int dy = maxKeep + 1; dy <= 5; dy++) {
                data.enqueueChunkRuin(o.offset(lx, dy, 0), air);
                data.enqueueChunkRuin(o.offset(lx, dy, 127), air);
            }
        }

        // 3. Breach Reactor Gallery Skylight Glass & Iron Rim dramatically!
        for (int lx = 56; lx <= 72; lx++) {
            for (int lz = 30; lz <= 36; lz++) {
                double n = organicNoise(lx, lz);
                if (n > 0.35D) {
                    data.enqueueChunkRuin(o.offset(lx, 0, lz), (n > 0.65D) ? air : Blocks.IRON_BARS.defaultBlockState());
                } else {
                    data.enqueueChunkRuin(o.offset(lx, 0, lz), obsidian);
                }
            }
        }

        // 4. Blow upper decks off the North Power Plant generators edge (leaving ruined industrial silhouette)
        for (int lx = 34; lx <= 62; lx += 4) {
            data.enqueueChunkRuin(o.offset(lx, 1, 18), (lx % 8 == 0) ? magma : air);
        }

        // East Rim Signal Mast
        BlockPos mast = o.offset(92, 1, 44);
        for (int my = 0; my < 8; my++) {
            data.enqueueChunkRuin(mast.above(my), Blocks.IRON_BARS.defaultBlockState());
        }
        data.enqueueChunkRuin(mast.above(8), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.enqueueChunkRuin(mast.above(9), Blocks.LIGHTNING_ROD.defaultBlockState());

        // Buried Black Box Vault
        if (!vault.equals(BlockPos.ZERO)) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        boolean shell = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == 0 || dy == 3;
                        data.enqueueChunkRuin(vault.offset(dx, dy, dz), shell
                                ? ((dx == 0 && dz == 0 && dy == 3)
                                    ? Blocks.SEA_LANTERN.defaultBlockState()
                                    : Blocks.DEEPSLATE_BRICKS.defaultBlockState())
                                : Blocks.AIR.defaultBlockState());
                    }
                }
            }
            data.enqueueChunkRuin(vault.offset(-1, 1, 0),
                    BaseNexusMod.DRONE_BLACK_BOX_BLOCK.get().defaultBlockState().setValue(DroneBlackBoxBlock.FACING, Direction.EAST));
            data.enqueueChunkRuin(vault.offset(1, 1, 0),
                    BaseNexusMod.RELIC_RTG_CORE_BLOCK.get().defaultBlockState());
            data.enqueueChunkRuin(vault.offset(0, 1, -1),
                    Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH));
        }
    }
}
