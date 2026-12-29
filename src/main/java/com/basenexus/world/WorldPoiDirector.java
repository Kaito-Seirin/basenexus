package com.basenexus.world;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.FallenSoldierBlock;
import com.basenexus.compat.EasyNpcCompat;
import com.basenexus.compat.SporeBridgeCompat;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * V24 Lazy On-Approach Dynamic POI Director (zero chunkgen blocking!).
 *
 * <p>Tracks visited structure starts in a compact SavedData set (processed at most once per
 * structure). When a player walks within 48m of one of the 4 landmark POIs, evaluates
 * {@link SporeBridgeCompat#getSporeProgression} (cached 200t) to dress the site dynamically
 * ({@code INTACT / ABANDONED / INFECTED / DEVASTATED}) and spawn its Lore NPC via
 * {@link EasyNpcCompat#spawnLoreNpc}.</p>
 */
public class WorldPoiDirector {
    private static final String DATA_NAME = "basenexus_world_poi";
    private static final double TRIGGER_DIST_SQ = 48.0D * 48.0D;
    private static final int SCAN_CHUNK_RADIUS = 3; // +/- 3 chunks (48m) around player, loaded chunks only
    private static final int MAX_DECAY_TILES = 48;
    private static final ResourceLocation SECRET_CRYO_COMPLEX_ID =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "secret_cryo_complex");

    private static final Map<ResourceLocation, EasyNpcCompat.LoreNpcRole> POI_ROLES = Map.of(
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "abandoned_core_lab"),
            EasyNpcCompat.LoreNpcRole.SCIENTIST,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "abandoned_field_post"),
            EasyNpcCompat.LoreNpcRole.QUARTERMASTER,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "overgrown_kinetic_substation"),
            EasyNpcCompat.LoreNpcRole.RADIO_TECH,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "ruined_comms_bunker"),
            EasyNpcCompat.LoreNpcRole.SCAVENGER,
            SECRET_CRYO_COMPLEX_ID,
            EasyNpcCompat.LoreNpcRole.SCIENTIST
    );

    public static class PoiSavedData extends SavedData {
        public static final Factory<PoiSavedData> FACTORY = new Factory<>(PoiSavedData::new, PoiSavedData::load);
        private final Set<String> processed = new HashSet<>();

        public static PoiSavedData get(ServerLevel sl) {
            return sl.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
        }

        public boolean markProcessed(String key) {
            if (processed.add(key)) {
                setDirty();
                return true;
            }
            return false;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag lt = new ListTag();
            for (String s : processed) {
                lt.add(StringTag.valueOf(s));
            }
            tag.put("Processed", lt);
            return tag;
        }

        public static PoiSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
            PoiSavedData d = new PoiSavedData();
            if (tag.contains("Processed", Tag.TAG_LIST)) {
                ListTag lt = tag.getList("Processed", Tag.TAG_STRING);
                for (int i = 0; i < lt.size(); i++) {
                    d.processed.add(lt.getString(i));
                }
            }
            return d;
        }
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        ServerLevel overworld = server.overworld();
        if (overworld == null || overworld.getGameTime() % 40L != 0L) return;

        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!(sp.level() instanceof ServerLevel sl) || sp.isSpectator()) continue;
            // Never overlap dynamic world POIs inside active Site-01 prologue
            if (PrologueSavedData.isInsideActiveSector01(sl, sp.blockPosition())) continue;
            scanNearPlayer(sl, sp);
        }
    }

    private static void scanNearPlayer(ServerLevel sl, ServerPlayer sp) {
        BlockPos pPos = sp.blockPosition();
        if (!sl.isLoaded(pPos)) return;

        var reg = sl.registryAccess().registryOrThrow(Registries.STRUCTURE);
        PoiSavedData data = PoiSavedData.get(sl);
        Set<String> seen = new HashSet<>();
        int baseCx = pPos.getX() >> 4;
        int baseCz = pPos.getZ() >> 4;

        for (int dcx = -SCAN_CHUNK_RADIUS; dcx <= SCAN_CHUNK_RADIUS; dcx++) {
            for (int dcz = -SCAN_CHUNK_RADIUS; dcz <= SCAN_CHUNK_RADIUS; dcz++) {
                int cx = baseCx + dcx;
                int cz = baseCz + dcz;
                if (!sl.hasChunk(cx, cz)) continue;
                Map<Structure, it.unimi.dsi.fastutil.longs.LongSet> refs = sl.getChunk(cx, cz).getAllReferences();
                if (refs.isEmpty()) continue;

                for (var entry : refs.entrySet()) {
                    ResourceLocation id = reg.getKey(entry.getKey());
                    if (id == null) continue;
                    EasyNpcCompat.LoreNpcRole role = POI_ROLES.get(id);
                    if (role == null) continue;

                    for (long packedChunk : entry.getValue()) {
                        ChunkPos cp = new ChunkPos(packedChunk);
                        String key = sl.dimension().location() + "|" + id + "|" + cp.x + "," + cp.z;
                        if (!seen.add(key) || !sl.hasChunk(cp.x, cp.z)) continue;
                        StructureStart start = sl.structureManager().getStartForStructure(
                                SectionPos.of(cp, sl.getMinSection()), entry.getKey(), sl.getChunk(cp.x, cp.z));
                        if (start == null || !start.isValid()) continue;
                        BoundingBox bb = start.getBoundingBox();
                        if (distSqToBox(bb, pPos) > TRIGGER_DIST_SQ) continue;
                        if (!data.markProcessed(key)) continue;

                        applyDynamicVariantAndNpc(sl, bb, role);
                        if (SECRET_CRYO_COMPLEX_ID.equals(id)) {
                            var pdata = PrologueSavedData.get(sl);
                            if (pdata.markMilestoneSite02()) {
                                com.basenexus.prologue.PrologueEvents.triggerMilestoneRadio(sl, pdata, "site02");
                            }
                            sp.displayClientMessage(
                                    net.minecraft.network.chat.Component.translatable("message.basenexus.drop_pod.site02_hint"),
                                    false);
                        }
                    }
                }
            }
        }
    }

    private static double distSqToBox(BoundingBox bb, BlockPos p) {
        double dx = p.getX() < bb.minX() ? bb.minX() - p.getX()
                : (p.getX() > bb.maxX() ? p.getX() - bb.maxX() : 0.0D);
        double dy = p.getY() < bb.minY() ? bb.minY() - p.getY()
                : (p.getY() > bb.maxY() ? p.getY() - bb.maxY() : 0.0D);
        double dz = p.getZ() < bb.minZ() ? bb.minZ() - p.getZ()
                : (p.getZ() > bb.maxZ() ? p.getZ() - bb.maxZ() : 0.0D);
        return dx * dx + dy * dy + dz * dz;
    }

    private static boolean isInsideXZ(BoundingBox bb, int x, int z) {
        return x >= bb.minX() && x <= bb.maxX() && z >= bb.minZ() && z <= bb.maxZ();
    }

    private static void applyDynamicVariantAndNpc(ServerLevel sl, BoundingBox bb, EasyNpcCompat.LoreNpcRole role) {
        BlockPos bbCenter = bb.getCenter();
        int surfY = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bbCenter.getX(), bb.maxZ() + 3);
        if (surfY < sl.getMinBuildHeight() + 8) surfY = bb.minY();
        BlockPos sampleCenter = new BlockPos(bbCenter.getX(), surfY, bb.maxZ() + 3);
        if (!sl.isLoaded(sampleCenter)) return;

        int score = SporeBridgeCompat.getSporeProgression(sl, sampleCenter, 64.0D).score();
        // INTACT (<20) | ABANDONED (20-45) | INFECTED (46-75) | DEVASTATED (>75)
        if (score >= 20) {
            int corpses = (score >= 76 || score < 46) ? 2 : 1;
            dressDecayTiles(sl, bb, score, corpses);
        }

        BlockPos npcPos = findOuterGroundSpot(sl, bb, bbCenter.getX(), bb.maxZ() + 3);
        if (npcPos != null && sl.isLoaded(npcPos)) {
            EasyNpcCompat.spawnLoreNpc(sl, npcPos, role);
        }
    }

    private static void dressDecayTiles(ServerLevel sl, BoundingBox bb, int score, int corpses) {
        BlockState slag = BaseNexusMod.VITRIFIED_CRATER_SLAG_BLOCK.get().defaultBlockState();
        BlockState scorched = BaseNexusMod.SCORCHED_MYCELIUM_BLOCK.get().defaultBlockState();
        BlockState charred = BaseNexusMod.CHARRED_FLESH_CRUST_BLOCK.get().defaultBlockState();
        BlockState ash = BaseNexusMod.EMBER_ASH_LAYER_BLOCK.get().defaultBlockState();

        // Scatter decay strictly on natural ground OUTSIDE the structure roof footprint!
        int placed = 0;
        for (int x = bb.minX() - 5; x <= bb.maxX() + 5 && placed < MAX_DECAY_TILES; x++) {
            int dxOut = x < bb.minX() ? bb.minX() - x : (x > bb.maxX() ? x - bb.maxX() : 0);
            for (int z = bb.minZ() - 5; z <= bb.maxZ() + 5 && placed < MAX_DECAY_TILES; z++) {
                if (isInsideXZ(bb, x, z)) continue; // NEVER overwrite structure roofs!
                int dzOut = z < bb.minZ() ? bb.minZ() - z : (z > bb.maxZ() ? z - bb.maxZ() : 0);
                int d2 = dxOut * dxOut + dzOut * dzOut;
                if (d2 > 25 || ((x * 17 + z * 31) & 3) != 0) continue;

                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                if (y < sl.getMinBuildHeight() + 4) continue;
                BlockPos tp = new BlockPos(x, y, z);
                if (!sl.isLoaded(tp)) continue;
                BlockState cur = sl.getBlockState(tp);
                if (cur.isAir() || !cur.canOcclude() || !cur.getFluidState().isEmpty()) continue;

                if (score > 75) {
                    sl.setBlock(tp, d2 <= 9 ? slag : scorched, Block.UPDATE_CLIENTS);
                    if ((d2 & 3) == 1 && sl.isEmptyBlock(tp.above())) {
                        sl.setBlock(tp.above(), ash, Block.UPDATE_CLIENTS);
                    }
                    placed++;
                } else if (score >= 46) {
                    sl.setBlock(tp, (d2 & 1) == 0 ? scorched : charred, Block.UPDATE_CLIENTS);
                    placed++;
                } else if ((d2 & 3) == 0 && sl.isEmptyBlock(tp.above())) {
                    sl.setBlock(tp.above(), ash, Block.UPDATE_CLIENTS);
                    placed++;
                }
            }
        }

        BlockPos center = bb.getCenter();
        int[][] corpseHints = new int[][]{
                {bb.minX() - 3, center.getZ() + 2},
                {bb.maxX() + 3, center.getZ() - 2}
        };
        FallenSoldierBlock.SoldierVariant[] variants = FallenSoldierBlock.SoldierVariant.values();
        Direction[] dirs = new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        for (int i = 0; i < Math.min(corpses, corpseHints.length); i++) {
            BlockPos cp = findOuterGroundSpot(sl, bb, corpseHints[i][0], corpseHints[i][1]);
            if (cp != null && sl.isLoaded(cp) && sl.isEmptyBlock(cp)
                    && sl.getBlockState(cp.below()).getFluidState().isEmpty()) {
                sl.setBlock(cp, BaseNexusMod.FALLEN_SOLDIER_BLOCK.get().defaultBlockState()
                        .setValue(FallenSoldierBlock.FACING, dirs[(i + center.getX()) & 3])
                        .setValue(FallenSoldierBlock.VARIANT, variants[i % variants.length])
                        .setValue(FallenSoldierBlock.LOOTED, false), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static BlockPos findOuterGroundSpot(ServerLevel sl, BoundingBox bb, int x, int z) {
        int tx = x;
        int tz = z;
        if (isInsideXZ(bb, tx, tz)) {
            tz = bb.maxZ() + 3;
        }
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
        if (y < sl.getMinBuildHeight() + 4 || y >= sl.getMaxBuildHeight() - 2) return null;
        return new BlockPos(tx, y, tz);
    }
}
