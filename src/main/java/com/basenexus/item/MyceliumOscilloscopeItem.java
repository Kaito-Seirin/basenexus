package com.basenexus.item;

import com.basenexus.block.EnergyCableBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Mycelium Oscilloscope (#4):
 * - Scans R=12 for EnergyCableBlockEntity segments.
 * - Detects mycelium infection, signal distortion, and whether the cable branch is energized or safely de-energized.
 * - Emits pulsing particle trails (visible through terrain) to pinpoint buried infected cables.
 */
public class MyceliumOscilloscopeItem extends Item {
    public static final int SCAN_RADIUS = 12;
    private static final DustParticleOptions INFECTED_LIVE_PARTICLE = new DustParticleOptions(new Vector3f(0.95F, 0.15F, 0.75F), 1.35F);
    private static final DustParticleOptions INFECTED_SAFE_PARTICLE = new DustParticleOptions(new Vector3f(0.20F, 0.90F, 0.70F), 1.25F);

    public MyceliumOscilloscopeItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (level instanceof ServerLevel sl) {
            runScan(sl, player, ctx.getClickedPos());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel sl) {
            runScan(sl, player, player.blockPosition());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private void runScan(ServerLevel sl, Player player, BlockPos center) {
        int minCx = (center.getX() - SCAN_RADIUS) >> 4;
        int maxCx = (center.getX() + SCAN_RADIUS) >> 4;
        int minCz = (center.getZ() - SCAN_RADIUS) >> 4;
        int maxCz = (center.getZ() + SCAN_RADIUS) >> 4;

        int totalCables = 0;
        List<EnergyCableBlockEntity> infected = new ArrayList<>();
        EnergyCableBlockEntity nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        int energizedCount = 0;
        int deenergizedCount = 0;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                LevelChunk chunk = sl.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof EnergyCableBlockEntity cable) || cable.isRemoved()) continue;
                    double dSq = cable.getBlockPos().distSqr(center);
                    if (dSq > SCAN_RADIUS * SCAN_RADIUS) continue;
                    totalCables++;
                    if (cable.isMyceliumInfected()) {
                        infected.add(cable);
                        if (cable.isBranchDeenergized(sl)) {
                            deenergizedCount++;
                        } else {
                            energizedCount++;
                        }
                        if (dSq < nearestDistSq) {
                            nearestDistSq = dSq;
                            nearest = cable;
                        }
                    }
                }
            }
        }

        if (player instanceof ServerPlayer sp) {
            for (EnergyCableBlockEntity cable : infected) {
                BlockPos cp = cable.getBlockPos();
                boolean safe = cable.isBranchDeenergized(sl);
                DustParticleOptions dust = safe ? INFECTED_SAFE_PARTICLE : INFECTED_LIVE_PARTICLE;
                for (int i = 0; i < 6; i++) {
                    sl.sendParticles(sp, dust, true,
                            cp.getX() + 0.5D, cp.getY() + 0.5D + i * 0.55D, cp.getZ() + 0.5D,
                            2, 0.12D, 0.12D, 0.12D, 0.0D);
                }
                if (!safe) {
                    sl.sendParticles(sp, ParticleTypes.ELECTRIC_SPARK, true,
                            cp.getX() + 0.5D, cp.getY() + 0.7D, cp.getZ() + 0.5D,
                            4, 0.2D, 0.2D, 0.2D, 0.02D);
                }
            }

            if (nearest != null) {
                BlockPos np = nearest.getBlockPos();
                boolean nearestSafe = nearest.isBranchDeenergized(sl);
                DustParticleOptions nearestDust = nearestSafe ? INFECTED_SAFE_PARTICLE : INFECTED_LIVE_PARTICLE;
                for (int i = 0; i < 12; i++) {
                    sl.sendParticles(sp, nearestDust, true,
                            np.getX() + 0.5D, np.getY() + 0.5D + i * 0.35D, np.getZ() + 0.5D,
                            3, 0.08D, 0.08D, 0.08D, 0.0D);
                }
                sl.sendParticles(sp, ParticleTypes.END_ROD, true,
                        np.getX() + 0.5D, np.getY() + 2.8D, np.getZ() + 0.5D,
                        6, 0.12D, 0.35D, 0.12D, 0.01D);

                Vec3 from = sp.getEyePosition().add(sp.getLookAngle().scale(0.8D));
                Vec3 to = Vec3.atCenterOf(np);
                Vec3 delta = to.subtract(from);
                int steps = Math.max(6, Math.min(24, (int) (delta.length() * 2.0D)));
                for (int i = 1; i <= steps; i++) {
                    double t = i / (double) steps;
                    Vec3 p = from.add(delta.scale(t));
                    sl.sendParticles(sp, ParticleTypes.SOUL_FIRE_FLAME, true, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0.0);
                }
            }
        }

        if (infected.isEmpty()) {
            sl.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.35F);
            player.displayClientMessage(Component.translatable("message.basenexus.oscilloscope.clean", totalCables), true);
        } else {
            sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 1.0F, 0.65F);
            sl.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.6F, 0.55F);
            int distortionPct = Math.min(100, Math.round((infected.size() / (float) Math.max(1, totalCables)) * 100.0F));
            BlockPos np = nearest.getBlockPos();
            String powerState = energizedCount > 0
                    ? Component.translatable("message.basenexus.oscilloscope.state_energized", energizedCount).getString()
                    : Component.translatable("message.basenexus.oscilloscope.state_safe", deenergizedCount).getString();

            player.displayClientMessage(Component.translatable(
                    "message.basenexus.oscilloscope.infected",
                    infected.size(), distortionPct, np.getX(), np.getY(), np.getZ(), powerState
            ), false);
        }

        player.getCooldowns().addCooldown(this, 20);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.mycelium_oscilloscope"));
        tooltip.add(Component.literal("§dПурпурный маркер§7 = под напряжением (опасно!)"));
        tooltip.add(Component.literal("§bБирюзовый маркер§7 = обесточен (безопасно резать)"));
    }
}
