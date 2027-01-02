package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.item.SeedZeroCaseItem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;

/**
 * Diegetic heartbeat compass for Seed-Zero Case / Base Core T0:
 * - Subtle low hum speeds up when nearing any intact Outpost Crystal (early game).
 * - Resonates sharply above Sector-01's Buried Vault hatch in the crater (endgame discovery, ZERO floating HUD pins!).
 */
public final class SeedZeroHeartbeatClient {
    @Nullable
    private static BlockPos craterVaultPos = null;
    private static int tickCounter = 0;
    private static int nextPulseTick = 40;
    private static double cachedDist = Double.MAX_VALUE;
    private static boolean cachedVaultTarget = false;

    private SeedZeroHeartbeatClient() {}

    public static void setCraterVaultPos(@Nullable BlockPos pos) {
        craterVaultPos = (pos == null || pos.equals(BlockPos.ZERO)) ? null : pos.immutable();
    }

    public static void setPrologueActive(boolean active) {
        SeedZeroCaseItem.setClientPrologueActive(active);
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null || mc.player == null) return;

        Player player = mc.player;
        if (!carriesSeedOrCore(player)) return;

        tickCounter++;
        // Refresh nearest target once per second
        if (tickCounter % 20 == 0) {
            updateNearestTarget(mc, player);
        }

        if (cachedDist > 260.0D || tickCounter < nextPulseTick) return;

        float sfxVol = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        if (sfxVol <= 0.01F) {
            nextPulseTick = tickCounter + 40;
            return;
        }

        float prox = (float) Mth.clamp(1.0D - (cachedDist / 220.0D), 0.0D, 1.0D);
        int interval = cachedVaultTarget && cachedDist <= 18.0D
                ? 10
                : Math.max(14, Math.round(70.0F - prox * 54.0F));
        nextPulseTick = tickCounter + interval;

        float vol = Mth.clamp((0.04F + prox * 0.18F) * sfxVol, 0.02F, 0.22F);
        float pitch = cachedVaultTarget ? (0.75F + prox * 0.65F) : (0.58F + prox * 0.38F);

        mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, vol, pitch, false);

        if (cachedDist <= 42.0D) {
            mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, vol * 0.55F, 1.15F + prox * 0.35F, false);
            mc.level.addParticle(cachedVaultTarget ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.ELECTRIC_SPARK,
                    player.getX() + (mc.level.random.nextDouble() - 0.5D) * 0.5D,
                    player.getY() + 1.1D,
                    player.getZ() + (mc.level.random.nextDouble() - 0.5D) * 0.5D,
                    0.0D, 0.03D, 0.0D);
        }
    }

    private static void updateNearestTarget(Minecraft mc, Player player) {
        double bestDist = Double.MAX_VALUE;
        boolean isVault = false;

        // 1. Check Sector-01 Crater Vault hatch (if synced)
        if (craterVaultPos != null) {
            double d = Math.sqrt(player.blockPosition().distSqr(craterVaultPos));
            if (d <= 220.0D) {
                bestDist = d;
                isVault = true;
            }
        }

        // 2. Check loaded intact Outpost Crystals
        for (OutpostNodeBlockEntity node : InfectedCoreRegistry.getOutpostNodes(mc.level)) {
            if (node.isCorrupted()) continue;
            double d = Math.sqrt(player.blockPosition().distSqr(node.getBlockPos()));
            // Vault takes slight priority when close to both
            double weighted = (isVault && bestDist < 48.0D) ? d * 1.35D : d;
            if (weighted < bestDist) {
                bestDist = d;
                isVault = false;
            }
        }

        cachedDist = bestDist;
        cachedVaultTarget = isVault;
    }

    private static boolean carriesSeedOrCore(Player player) {
        ItemStack main = player.getMainHandItem();
        if (!main.isEmpty() && (main.getItem() instanceof SeedZeroCaseItem || main.is(BaseNexusMod.BASE_CORE_ITEM.get()))) {
            return true;
        }
        ItemStack off = player.getOffhandItem();
        return !off.isEmpty() && (off.getItem() instanceof SeedZeroCaseItem || off.is(BaseNexusMod.BASE_CORE_ITEM.get()));
    }
}
