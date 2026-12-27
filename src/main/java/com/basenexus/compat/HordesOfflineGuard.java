package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import javax.annotation.Nullable;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Global crash-guard for the {@code Atlas-Lib 1.1.14} offline-skin NPE
 * ({@code PlayerTextureRenderer.getSkinType()} on pirate / e4mc / LAN clients).
 *
 * <p>The Hordes ships "player-skinned" zombies ({@code hordes:zombie_player},
 * {@code hordes:husk_player}, {@code hordes:drowned_player}). Their renderer asks Atlas-Lib for a
 * Mojang skin type, which NPEs on any client whose profile is offline. The server cannot know which
 * client is offline (an e4mc / LAN host runs an <i>online</i> integrated server while the friend may
 * be a pirate), so by default this guard is <b>always on</b>: such entities are never added to the
 * level and are replaced with the plain vanilla Zombie / Husk / Drowned equivalent.</p>
 *
 * <p>Toggle: JVM property {@code -Dbasenexus.hordes.vanillaPlayerMobs=false} or
 * {@link #setAlwaysReplace(boolean)} (e.g. from a config hook) to restore the original mobs on
 * authenticated servers. When the server is in offline mode ({@code !usesAuthentication()}) the
 * guard is forced on regardless of the toggle.</p>
 *
 * <p>Registered explicitly via {@code NeoForge.EVENT_BUS.register(HordesOfflineGuard.class)}.</p>
 * <p>Server-side only. No client imports.</p>
 */
public final class HordesOfflineGuard {
    public static final String REPLACED_TAG = "basenexus_hordes_replaced";

    private static volatile boolean alwaysReplace =
            !"false".equalsIgnoreCase(System.getProperty("basenexus.hordes.vanillaPlayerMobs", "true"));
    private static final AtomicInteger REPLACED_COUNT = new AtomicInteger();

    private HordesOfflineGuard() {}

    public static void setAlwaysReplace(boolean value) {
        alwaysReplace = value;
    }

    public static boolean isAlwaysReplace() {
        return alwaysReplace;
    }

    public static int getReplacedCount() {
        return REPLACED_COUNT.get();
    }

    /** Matches hordes:*_player (also the alternative "thehordes" namespace). */
    @Nullable
    public static EntityType<? extends Zombie> vanillaReplacementFor(@Nullable ResourceLocation id) {
        if (id == null) return null;
        String ns = id.getNamespace();
        if (!ns.equals("hordes") && !ns.equals("thehordes")) return null;
        return switch (id.getPath()) {
            case "zombie_player" -> EntityType.ZOMBIE;
            case "husk_player" -> EntityType.HUSK;
            case "drowned_player" -> EntityType.DROWNED;
            default -> null;
        };
    }

    public static boolean isPlayerZombieEntity(@Nullable Entity entity) {
        if (entity == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return vanillaReplacementFor(id) != null;
    }

    public static boolean shouldReplace(@Nullable MinecraftServer server) {
        if (alwaysReplace) return true;
        return server != null && !server.usesAuthentication();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Entity entity = event.getEntity();
        // Fast reject: vanilla / our own entities never reach the registry lookup cost below.
        EntityType<?> type = entity.getType();
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        EntityType<? extends Zombie> replacementType = vanillaReplacementFor(id);
        if (replacementType == null) return;

        MinecraftServer server = sl.getServer();
        if (!shouldReplace(server)) return;

        // Never let the original join - this is what protects every client from the Atlas-Lib NPE.
        event.setCanceled(true);
        if (event.loadedFromDisk()) {
            // Stale persisted player-zombie: just drop it, the wave will respawn vanilla mobs.
            REPLACED_COUNT.incrementAndGet();
            return;
        }

        final Zombie replacement;
        try {
            replacement = replacementType.create(sl);
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.warn("HordesOfflineGuard: could not create {} replacement", replacementType, t);
            return;
        }
        if (replacement == null) return;

        copyState(entity, replacement);
        final LivingEntity target = entity instanceof Mob m ? m.getTarget() : null;
        replacement.addTag(REPLACED_TAG);

        Runnable spawn = () -> {
            try {
                if (!sl.hasChunkAt(replacement.blockPosition())) return;
                if (target != null && target.isAlive() && !target.isRemoved()) {
                    replacement.setTarget(target);
                }
                sl.addFreshEntity(replacement);
            } catch (Throwable t) {
                BaseNexusMod.LOGGER.warn("HordesOfflineGuard: replacement spawn failed", t);
            }
        };
        if (server != null) {
            server.execute(spawn);
        } else {
            spawn.run();
        }

        int n = REPLACED_COUNT.incrementAndGet();
        if (n == 1 || n % 50 == 0) {
            BaseNexusMod.LOGGER.info("HordesOfflineGuard: replaced {} with vanilla {} (total {}) - Atlas-Lib offline NPE protection",
                    id, BuiltInRegistries.ENTITY_TYPE.getKey(replacementType), n);
        }
    }

    private static void copyState(Entity old, Zombie repl) {
        repl.moveTo(old.getX(), old.getY(), old.getZ(), old.getYRot(), old.getXRot());
        repl.setYHeadRot(old.getYHeadRot());
        repl.setDeltaMovement(old.getDeltaMovement());
        if (old.hasCustomName()) {
            repl.setCustomName(old.getCustomName());
            repl.setCustomNameVisible(old.isCustomNameVisible());
        }
        for (String tag : old.getTags()) {
            repl.addTag(tag);
        }
        repl.setRemainingFireTicks(old.getRemainingFireTicks());
        if (old instanceof LivingEntity le) {
            float ratio = le.getMaxHealth() > 0.0F ? Math.max(0.05F, Math.min(1.0F, le.getHealth() / le.getMaxHealth())) : 1.0F;
            repl.setHealth(Math.max(1.0F, repl.getMaxHealth() * ratio));
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                try {
                    var stack = le.getItemBySlot(slot);
                    if (!stack.isEmpty()) repl.setItemSlot(slot, stack.copy());
                } catch (Throwable ignored) {
                }
            }
            if (le.isBaby()) repl.setBaby(true);
        }
        if (old instanceof Mob m) {
            repl.setNoAi(m.isNoAi());
            repl.setCanPickUpLoot(m.canPickUpLoot());
            if (m.isPersistenceRequired()) repl.setPersistenceRequired();
        }
    }
}
