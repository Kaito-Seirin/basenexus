package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Персистентный реестр возведённых RTS-мультиструктур (SavedData per ServerLevel).
 * Каждая построенная структура имеет собственное HP, пресет материала и реальную разрушаемость!
 */
public class BaseStructureManager extends SavedData {
    private static final String DATA_NAME = "basenexus_structures";

    public static final class ConstructedStructure {
        public final UUID id;
        public final int blueprintId;
        public final String name;
        public final BlockPos origin;
        public final BlockPos corePos;
        public final int presetIdx;
        public float maxHp;
        public float hp;
        public final Set<BlockPos> blocks = new HashSet<>();

        public ConstructedStructure(UUID id, int blueprintId, String name, BlockPos origin, BlockPos corePos,
                                    int presetIdx, float maxHp, float hp) {
            this.id = id;
            this.blueprintId = blueprintId;
            this.name = name;
            this.origin = origin.immutable();
            this.corePos = corePos.immutable();
            this.presetIdx = presetIdx;
            this.maxHp = Math.max(100.0F, maxHp);
            this.hp = Math.max(0.0F, Math.min(this.maxHp, hp));
        }
    }

    private final Map<UUID, ConstructedStructure> structures = new HashMap<>();
    private final Map<BlockPos, UUID> posIndex = new HashMap<>();

    public static BaseStructureManager get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(BaseStructureManager::new, BaseStructureManager::load),
                DATA_NAME
        );
    }

    public ConstructedStructure registerStructure(int blueprintId, String name, BlockPos origin, BlockPos corePos,
                                                  int presetIdx, float maxHp, Collection<BlockPos> positions) {
        UUID id = UUID.randomUUID();
        ConstructedStructure st = new ConstructedStructure(id, blueprintId, name, origin, corePos, presetIdx, maxHp, maxHp);
        for (BlockPos p : positions) {
            BlockPos imm = p.immutable();
            st.blocks.add(imm);
            posIndex.put(imm, id);
        }
        structures.put(id, st);
        setDirty();
        return st;
    }

    @Nullable
    public ConstructedStructure findAt(BlockPos pos) {
        UUID id = posIndex.get(pos);
        return id != null ? structures.get(id) : null;
    }

    public boolean damageStructureAt(ServerLevel sl, BlockPos pos, float amount) {
        ConstructedStructure st = findAt(pos);
        if (st == null || amount <= 0.0F) return false;
        st.hp = Math.max(0.0F, st.hp - amount);
        setDirty();

        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 8, 0.4, 0.4, 0.4, 0.06);

        if (st.hp <= 0.0F) {
            collapseStructure(sl, st);
            return false; // Destroyed!
        }

        if (st.hp < st.maxHp * 0.5F && sl.getGameTime() % 40L == 0L) {
            for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(st.origin).inflate(64.0D))) {
                sp.displayClientMessage(Component.literal(
                        "§e[Постройка «" + st.name + "»] §cПовреждена! HP: §f" + Math.round(st.hp) + "/" + Math.round(st.maxHp)
                ), true);
            }
        }
        return true; // Absorbed damage while still standing
    }

    private void collapseStructure(ServerLevel sl, ConstructedStructure st) {
        structures.remove(st.id);
        for (BlockPos bp : st.blocks) {
            posIndex.remove(bp);
            if (sl.isLoaded(bp) && !sl.getBlockState(bp).isAir() && sl.getBlockEntity(bp) == null) {
                sl.destroyBlock(bp, true);
            }
        }
        sl.playSound(null, st.origin, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.4F, 0.75F);
        sl.sendParticles(ParticleTypes.EXPLOSION, st.origin.getX() + 0.5, st.origin.getY() + 1.5, st.origin.getZ() + 0.5, 6, 1.8, 1.5, 1.8, 0.05);
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(st.origin).inflate(80.0D))) {
            sp.displayClientMessage(Component.literal("§4[Постройка «" + st.name + "»] §cРАЗРУШЕНА!"), false);
        }
        setDirty();
    }

    public boolean repairDamagedNear(ServerLevel sl, BlockPos corePos, double radius, float healAmount) {
        double rSq = radius * radius;
        for (ConstructedStructure st : structures.values()) {
            if (st.hp < st.maxHp && st.origin.distSqr(corePos) <= rSq) {
                st.hp = Math.min(st.maxHp, st.hp + healAmount);
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, st.origin.getX() + 0.5, st.origin.getY() + 1.5, st.origin.getZ() + 0.5, 4, 1.0, 1.0, 1.0, 0.04);
                setDirty();
                return true;
            }
        }
        return false;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ConstructedStructure st : structures.values()) {
            CompoundTag ct = new CompoundTag();
            ct.putUUID("Id", st.id);
            ct.putInt("Bp", st.blueprintId);
            ct.putString("Name", st.name);
            ct.putLong("Origin", st.origin.asLong());
            ct.putLong("Core", st.corePos.asLong());
            ct.putInt("Preset", st.presetIdx);
            ct.putFloat("MaxHp", st.maxHp);
            ct.putFloat("Hp", st.hp);
            long[] arr = new long[st.blocks.size()];
            int i = 0;
            for (BlockPos p : st.blocks) arr[i++] = p.asLong();
            ct.put("Blocks", new LongArrayTag(arr));
            list.add(ct);
        }
        tag.put("Structures", list);
        return tag;
    }

    public static BaseStructureManager load(CompoundTag tag, HolderLookup.Provider registries) {
        BaseStructureManager mgr = new BaseStructureManager();
        ListTag list = tag.getList("Structures", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag ct = list.getCompound(i);
            UUID id = ct.hasUUID("Id") ? ct.getUUID("Id") : UUID.randomUUID();
            ConstructedStructure st = new ConstructedStructure(
                    id,
                    ct.getInt("Bp"),
                    ct.getString("Name"),
                    BlockPos.of(ct.getLong("Origin")),
                    BlockPos.of(ct.getLong("Core")),
                    ct.getInt("Preset"),
                    ct.getFloat("MaxHp"),
                    ct.getFloat("Hp")
            );
            for (long packed : ct.getLongArray("Blocks")) {
                BlockPos bp = BlockPos.of(packed);
                st.blocks.add(bp);
                mgr.posIndex.put(bp, id);
            }
            mgr.structures.put(id, st);
        }
        return mgr;
    }
}
