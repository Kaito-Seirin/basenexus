package com.basenexus.block;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/**
 * Persistent Core AI Memory storage for Prototype Assembly Bench unlocked recipes.
 * Keyed by Core UUID (or STANDALONE_CORE_ID when no Core is linked).
 */
public class NexusAiMemoryData extends SavedData {
    private static final String DATA_NAME = "basenexus_ai_memory";
    public static final UUID STANDALONE_CORE_ID = new UUID(0L, 0L);

    public static final SavedData.Factory<NexusAiMemoryData> FACTORY =
            new SavedData.Factory<>(NexusAiMemoryData::new, NexusAiMemoryData::load);

    private final Map<UUID, Set<String>> unlockedByCore = new HashMap<>();

    public static NexusAiMemoryData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public boolean isUnlocked(UUID coreId, String recipeId) {
        Set<String> set = unlockedByCore.get(coreId);
        return set != null && set.contains(recipeId);
    }

    public void unlock(UUID coreId, String recipeId) {
        if (coreId == null || recipeId == null || recipeId.isEmpty()) return;
        Set<String> set = unlockedByCore.computeIfAbsent(coreId, k -> new HashSet<>());
        if (set.add(recipeId)) {
            setDirty();
        }
    }

    public void unlockAll(UUID coreId, Collection<String> recipeIds) {
        if (coreId == null || recipeIds == null || recipeIds.isEmpty()) return;
        Set<String> set = unlockedByCore.computeIfAbsent(coreId, k -> new HashSet<>());
        if (set.addAll(recipeIds)) {
            setDirty();
        }
    }

    public List<String> getUnlockedList(UUID coreId) {
        Set<String> set = unlockedByCore.get(coreId);
        if (set == null || set.isEmpty()) return List.of();
        List<String> list = new ArrayList<>(set);
        Collections.sort(list);
        return list;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag coresTag = new CompoundTag();
        for (var entry : unlockedByCore.entrySet()) {
            ListTag list = new ListTag();
            for (String id : entry.getValue()) {
                list.add(StringTag.valueOf(id));
            }
            coresTag.put(entry.getKey().toString(), list);
        }
        tag.put("Cores", coresTag);
        return tag;
    }

    public static NexusAiMemoryData load(CompoundTag tag, HolderLookup.Provider registries) {
        NexusAiMemoryData data = new NexusAiMemoryData();
        if (tag.contains("Cores", Tag.TAG_COMPOUND)) {
            CompoundTag coresTag = tag.getCompound("Cores");
            for (String key : coresTag.getAllKeys()) {
                try {
                    UUID coreId = UUID.fromString(key);
                    ListTag list = coresTag.getList(key, Tag.TAG_STRING);
                    Set<String> set = new HashSet<>();
                    for (int i = 0; i < list.size(); i++) {
                        set.add(list.getString(i));
                    }
                    if (!set.isEmpty()) {
                        data.unlockedByCore.put(coreId, set);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return data;
    }
}
