package com.basenexus.world;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.FallenSoldierBlock;
import com.basenexus.compat.EasyNpcCompat;
import com.basenexus.compat.SporeBridgeCompat;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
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

    private static final Map<ResourceLocation, EasyNpcCompat.LoreNpcRole> POI_ROLES = Map.of(
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "abandoned_core_lab"),
            EasyNpcCompat.LoreNpcRole.SCIENTIST,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "abandoned_field_post"),
            EasyNpcCompat.LoreNpcRole.QUARTERMASTER,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "overgrown_kinetic_substation"),
            EasyNpcCompat.LoreNpcRole.RADIO_TECH,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "secret_cryo_complex"),
            EasyNpcCompat.LoreNpcRole.SCAVENGER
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
        Map<Structure, it.unimi.dsi.fastutil.longs.LongSet> found = sl.structureManager().getAllStructuresAt(pPos);
        if (found.isEmpty()) return;

        PoiSavedData data = PoiSavedData.get(sl);
        for (var entry : found.entrySet()) {
            ResourceLocation id = reg.getKey(entry.getKey());
            if (id == null) continue;
            EasyNpcCompat.LoreNpcRole role = POI_ROLES.get(id);
            if (role == null) continue;

            for (long packedChunk : entry.getValue()) {
                ChunkPos cp = new ChunkPos(packedChunk);
                String key = sl.dimension().location() + "|" + id + "|" + cp.x + "," + cp.z;
                if (!sl.hasChunk(cp.x, cp.z)) continue;
                StructureStart start = sl.structureManager().getStartForStructure(
                        net.minecraft.core.SectionPos.of(cp, sl.getMinSection()), entry.getKey(),
                        sl.getChunk(cp.x, cp.z));
                BlockPos center = (start != null && start.isValid())
                        ? start.getBoundingBox().getCenter()
                        : cp.getMiddleBlockPosition(pPos.getY());
                if (center.distSqr(pPos) > TRIGGER_DIST_SQ) continue;
                if (!data.markProcessed(key)) continue;

                applyDynamicVariantAndNpc(sl, center, role);
            }
        }
    }

    private static void applyDynamicVariantAndNpc(ServerLevel sl, BlockPos center, EasyNpcCompat.LoreNpcRole role) {
        int surfY = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        if (surfY < sl.getMinBuildHeight() + 8) surfY = center.getY();
        BlockPos groundCenter = new BlockPos(center.getX(), surfY, center.getZ());
        if (!sl.isLoaded(groundCenter)) return;

        int score = SporeBridgeCompat.getSporeProgression(sl, groundCenter, 64.0D).score();
        // INTACT (<20) | ABANDONED (20-45) | INFECTED (46-75) | DEVASTATED (>75)
        if (score >= 20) {
            int corpses = (score >= 76 || score < 46) ? 2 : 1;
            dressDecayTiles(sl, groundCenter, score, corpses);
        }

        BlockPos npcPos = findStandableSpot(sl, groundCenter.offset(3, 0, 2));
        EasyNpcCompat.spawnLoreNpc(sl, npcPos, role);
    }

    private static void dressDecayTiles(ServerLevel sl, BlockPos center, int score, int corpses) {
        BlockState slag = BaseNexusMod.VITRIFIED_CRATER_SLAG_BLOCK.get().defaultBlockState();
        BlockState scorched = BaseNexusMod.SCORCHED_MYCELIUM_BLOCK.get().defaultBlockState();
        BlockState charred = BaseNexusMod.CHARRED_FLESH_CRUST_BLOCK.get().defaultBlockState();
        BlockState ash = BaseNexusMod.EMBER_ASH_LAYER_BLOCK.get().defaultBlockState();

        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > 28 || ((dx * 17 + dz * 31) & 3) == 0) continue;
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockPos tp = new BlockPos(x, y, z);
                if (!sl.isLoaded(tp)) continue;
                BlockState cur = sl.getBlockState(tp);
                if (cur.isAir() || !cur.canOcclude()) continue;

                if (score > 75) {
                    sl.setBlock(tp, d2 <= 9 ? slag : scorched, Block.UPDATE_CLIENTS);
                    if ((d2 & 3) == 1 && sl.isEmptyBlock(tp.above())) {
                        sl.setBlock(tp.above(), ash, Block.UPDATE_CLIENTS);
                    }
                } else if (score >= 46) {
                    sl.setBlock(tp, (d2 & 1) == 0 ? scorched : charred, Block.UPDATE_CLIENTS);
                } else if ((d2 & 3) == 0 && sl.isEmptyBlock(tp.above())) {
                    sl.setBlock(tp.above(), ash, Block.UPDATE_CLIENTS);
                }
            }
        }

        FallenSoldierBlock.SoldierVariant[] variants = FallenSoldierBlock.SoldierVariant.values();
        Direction[] dirs = new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        for (int i = 0; i < corpses; i++) {
            BlockPos cp = findStandableSpot(sl, center.offset(i == 0 ? -3 : 4, 0, i == 0 ? 2 : -3));
            if (sl.isLoaded(cp) && sl.isEmptyBlock(cp)) {
                sl.setBlock(cp, BaseNexusMod.FALLEN_SOLDIER_BLOCK.get().defaultBlockState()
                        .setValue(FallenSoldierBlock.FACING, dirs[(i + center.getX()) & 3])
                        .setValue(FallenSoldierBlock.VARIANT, variants[i % variants.length])
                        .setValue(FallenSoldierBlock.LOOTED, false), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static BlockPos findStandableSpot(ServerLevel sl, BlockPos hint) {
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, hint.getX(), hint.getZ());
        if (y < sl.getMinBuildHeight() + 4) return hint;
        return new BlockPos(hint.getX(), y, hint.getZ());
    }
}
