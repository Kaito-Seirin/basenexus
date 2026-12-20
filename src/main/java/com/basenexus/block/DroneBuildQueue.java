package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Очередь дронов-строителей (в стиле Clash of Clans / Tower Defense).
 * Берёт нужные блоки из ближайших сундуков (радиус 12 блоков от Ядра),
 * ведёт луч частиц от Ядра к точке строительства и последовательно ставит блоки без лагов.
 */
public final class DroneBuildQueue {
    public static final int DEFAULT_BUILD_TICKS = 16;

    public static final class BuildTask {
        public final BlockPos pos;
        public final BlockState state;
        public int progress;
        public final int required;

        public BuildTask(BlockPos pos, BlockState state, int required) {
            this.pos = pos;
            this.state = state;
            this.progress = 0;
            this.required = Math.max(4, required);
        }
    }

    private final Deque<BuildTask> queue = new ArrayDeque<>();

    public void enqueue(BlockPos pos, BlockState state, int ticks) {
        if (queue.size() < 256) {
            queue.addLast(new BuildTask(pos.immutable(), state, ticks));
        }
    }

    public int size() {
        return queue.size();
    }

    public void clear() {
        queue.clear();
    }

    /**
     * Выполняет не более 1 активной задачи за тик для нулевой нагрузки на TPS.
     */
    public void tick(ServerLevel level, BlockPos corePos) {
        BuildTask task = queue.peekFirst();
        if (task == null) {
            return;
        }
        // Beam/drone particle flight from core to build site
        if (task.progress % 3 == 0) {
            double t = (double) task.progress / (double) task.required;
            double x = corePos.getX() + 0.5 + (task.pos.getX() - corePos.getX()) * t;
            double y = corePos.getY() + 2.0 + (task.pos.getY() - corePos.getY()) * t;
            double z = corePos.getZ() + 0.5 + (task.pos.getZ() - corePos.getZ()) * t;
            level.sendParticles(ParticleTypes.END_ROD, x, y, z, 1, 0.05, 0.05, 0.05, 0.01);
        }
        task.progress++;
        if (task.progress < task.required) {
            return;
        }
        queue.pollFirst();
        if (!level.getBlockState(task.pos).canBeReplaced()) {
            return;
        }
        Item needed = task.state.getBlock().asItem();
        if (needed == null || consumeFromNearbyContainers(level, corePos, needed, 12)) {
            level.setBlock(task.pos, task.state, 3);
            level.playSound(null, task.pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.6F, 1.2F);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    task.pos.getX() + 0.5, task.pos.getY() + 0.5, task.pos.getZ() + 0.5,
                    6, 0.25, 0.25, 0.25, 0.04);
        }
    }

    private static boolean consumeFromNearbyContainers(ServerLevel level, BlockPos center, Item target, int radius) {
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -radius; dz <= radius; dz += 2) {
                    BlockEntity be = level.getBlockEntity(center.offset(dx, dy, dz));
                    if (be instanceof Container c) {
                        for (int i = 0; i < c.getContainerSize(); i++) {
                            ItemStack s = c.getItem(i);
                            if (!s.isEmpty() && s.is(target)) {
                                s.shrink(1);
                                c.setChanged();
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
