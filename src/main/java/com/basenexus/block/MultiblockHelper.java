package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public final class MultiblockHelper {
    private MultiblockHelper() {}

    public static void assembleBox(ServerLevel sl, BlockPos masterPos, List<BlockPos> dummies,
                                   int rx, int minY, int maxY, int rz) {
        disassembleBox(sl, dummies);
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dy = minY; dy <= maxY; dy++) {
                for (int dz = -rz; dz <= rz; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos dp = masterPos.offset(dx, dy, dz);
                    BlockState bs = sl.getBlockState(dp);
                    if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
                        sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                        if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                            dummy.setMasterPos(masterPos);
                        }
                        dummies.add(dp.immutable());
                    }
                }
            }
        }
    }

    public static void disassembleBox(ServerLevel sl, List<BlockPos> dummies) {
        if (dummies.isEmpty()) return;
        List<BlockPos> snapshot = new java.util.ArrayList<>(dummies);
        dummies.clear();
        for (BlockPos dp : snapshot) {
            if (sl.getBlockState(dp).getBlock() instanceof NexusDummyBlock) {
                sl.removeBlock(dp, false);
            }
        }
    }

    public static void saveDummies(CompoundTag tag, List<BlockPos> dummies) {
        ListTag list = new ListTag();
        for (BlockPos p : dummies) {
            list.add(new IntArrayTag(new int[]{p.getX(), p.getY(), p.getZ()}));
        }
        tag.put("Dummies", list);
    }

    public static void loadDummies(CompoundTag tag, List<BlockPos> dummies) {
        dummies.clear();
        if (tag.contains("Dummies", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Dummies", Tag.TAG_INT_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                int[] arr = list.getIntArray(i);
                if (arr.length == 3) {
                    dummies.add(new BlockPos(arr[0], arr[1], arr[2]));
                }
            }
        }
    }
}
