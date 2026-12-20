package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Протокол самоликвидации Ядра в стиле SCP: Containment Breach (v8.5).
 * Длительность: 2656 тиков (132.8 сек) — синхронизирована 1:1 с self_destruct.ogg.
 * - Двухступенчатое подтверждение (Arm -> Confirm в течение 10 сек).
 * - Кнопка ОТМЕНА работает до T-15с (точки невозврата).
 * - Реальные спецэффекты: мигание щита, трещины/лава/молнии, эффекты на экране игроков,
 *   финальный перевод Ядра в состояние BROKEN (полное разрушение щита и энергии).
 */
public final class SelfDestructSequence {
    public static final int TOTAL_TICKS = 2656; // 132.8s @ 20 TPS
    public static final int ARM_WINDOW_TICKS = 200; // 10s
    public static final int ABORT_LOCK_TICKS = 300; // T-15s point of no return

    private boolean armed = false;
    private int armedTimer = 0;
    private boolean active = false;
    private int ticksRemaining = 0;

    public boolean isActive() {
        return active;
    }

    public boolean isArmed() {
        return armed;
    }

    public int getTicksRemaining() {
        return ticksRemaining;
    }

    public void armOrConfirm(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (active) {
            player.displayClientMessage(Component.literal("§c[СИСТЕМА]: Самоликвидация уже запущена! Для отмены жмите §aОТМЕНА§c (до T-15с)."), true);
            return;
        }
        if (!armed) {
            armed = true;
            armedTimer = ARM_WINDOW_TICKS;
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.4F, 0.5F);
            player.sendSystemMessage(Component.literal(
                    "§c§l[ВНИМАНИЕ]: §eСамоликвидация ВЗВЕДЕНА. Нажмите §c⚠ ЛИКВИД. §eещё раз за 10 сек для запуска!"
            ));
            return;
        }
        armed = false;
        armedTimer = 0;
        active = true;
        ticksRemaining = TOTAL_TICKS;
        level.playSound(null, pos, BaseNexusMod.SELF_DESTRUCT_SOUND.get(), SoundSource.RECORDS, 4.0F, 1.0F);
        broadcast(level, pos, 180.0D,
                "§4§l[АВТОМАТИКА]: §cВНИМАНИЕ! АКТИВИРОВАН ПРОТОКОЛ САМОЛИКВИДАЦИИ БАЗЫ. "
                        + "ДО ДЕТОНАЦИИ ЯДРА: §e2 МИН 13 СЕК§c. НАЧАТ РАЗГОН РЕАКТОРА.", false);
    }

    public void triggerAutoDestruct(ServerLevel level, BlockPos pos) {
        if (active) return;
        armed = false;
        armedTimer = 0;
        active = true;
        ticksRemaining = TOTAL_TICKS;
        level.playSound(null, pos, BaseNexusMod.SELF_DESTRUCT_SOUND.get(), SoundSource.RECORDS, 4.0F, 1.0F);
        broadcast(level, pos, 180.0D,
                "§4§l[АВТО-ЛИКВИДАЦИЯ]: §cЩИТ ПРОБИТ, HP ЯДРА < 1%! АКТИВИРОВАН ПРОТОКОЛ САМОЛИКВИДАЦИИ.", false);
    }

    public boolean abort(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!active) {
            if (armed) {
                armed = false;
                armedTimer = 0;
                player.displayClientMessage(Component.literal("§a[СИСТЕМА]: Взведение самоликвидации отменено."), true);
                return true;
            }
            player.displayClientMessage(Component.literal("§7[СИСТЕМА]: Самоликвидация не активна."), true);
            return false;
        }
        if (ticksRemaining <= ABORT_LOCK_TICKS) {
            player.sendSystemMessage(Component.literal(
                    "§4[БЛОКИРОВКА]: §cТочка невозврата (T-15 сек) пройдена. Отмена невозможна!"
            ));
            return false;
        }
        active = false;
        ticksRemaining = 0;
        level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 2.0F, 0.9F);
        broadcast(level, pos, 180.0D,
                "§a§l[ОМЕГА-1]: §fПротокол самоликвидации прерван оператором §e" + player.getGameProfile().getName()
                        + "§f. Контур охлаждения стабилизирован.", false);
        return true;
    }

    public void tick(ServerLevel level, BlockPos pos, BaseCoreBlockEntity core) {
        if (armed) {
            armedTimer--;
            if (armedTimer <= 0) {
                armed = false;
            }
        }
        if (!active) {
            return;
        }
        ticksRemaining--;

        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 1.5D;
        double cz = pos.getZ() + 0.5D;

        // SCP-style announcements + player screen pulses
        if (ticksRemaining == 2400) {
            broadcast(level, pos, 180.0D,
                    "§4[ОМЕГА-1]: §cДО ДЕТОНАЦИИ §e2 МИНУТЫ§c. ВСЕМУ ПЕРСОНАЛУ ПОКИНУТЬ СЕКТОР.", false);
            applyScreenPulse(level, pos, 96.0D, 35, 0);
        } else if (ticksRemaining == 1800) {
            broadcast(level, pos, 180.0D,
                    "§4[СИСТЕМА]: §cКРИТИЧЕСКИЙ ПЕРЕГРЕВ КОНТУРА. НАЧИНАЕТСЯ ДЕСТАБИЛИЗАЦИЯ КРИСТАЛЛА.", false);
            spawnLightning(level, cx + 6, cy, cz + 6);
            applyScreenPulse(level, pos, 96.0D, 45, 0);
        } else if (ticksRemaining == 1200) {
            broadcast(level, pos, 180.0D,
                    "§4§l[ОМЕГА-1]: §e60 СЕКУНД ДО ДЕТОНАЦИИ. §cЖМИТЕ §aОТМЕНА §cВ ТЕРМИНАЛЕ ВЛАДЕЛЬЦА.", false);
            spawnLightning(level, cx - 5, cy, cz + 5);
            applyScreenPulse(level, pos, 110.0D, 60, 0);
        } else if (ticksRemaining == 600) {
            broadcast(level, pos, 180.0D,
                    "§4§l[КРИТИЧНО]: §c30 СЕКУНД! ЩИТ ДЕСТАБИЛИЗИРУЕТСЯ. ПРИОРИТЕТ — ЭВАКУАЦИЯ!", false);
            spawnLightning(level, cx + 4, cy, cz - 5);
            spawnLightning(level, cx - 4, cy, cz - 4);
            applyScreenPulse(level, pos, 128.0D, 80, 1);
        } else if (ticksRemaining == ABORT_LOCK_TICKS) {
            broadcast(level, pos, 200.0D,
                    "§4§l[БЛОКИРОВКА]: §cТОЧКА НЕВОЗВРАТА ПРОЙДЕНА (T-15с). ОТМЕНА ЗАБЛОКИРОВАНА.", false);
            applyScreenPulse(level, pos, 140.0D, 100, 1);
        }

        // Destabilize/flicker shield in final 30 seconds
        if (ticksRemaining <= 600 && ticksRemaining > 0 && ticksRemaining % 15 == 0) {
            core.setShieldFlicker(ticksRemaining % 30 == 0);
        }

        // Escalating visual cracking & energy storm
        int tierScale = Math.max(1, core.getTier() + 1);
        int stage = (ticksRemaining < 300 ? 4 : (ticksRemaining < 600 ? 3 : (ticksRemaining < 1200 ? 2 : 1)));
        int vfxCount = stage * Math.min(3, tierScale);
        if (ticksRemaining % 3 == 0) {
            level.sendParticles(ParticleTypes.FLAME, cx, cy, cz, vfxCount * 3, 1.3, 1.8, 1.3, 0.05);
            level.sendParticles(ParticleTypes.LAVA, cx, cy, cz, vfxCount * 2, 1.0, 1.2, 1.0, 0.08);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 1.0, cz, stage * 2, 1.5, 1.6, 1.5, 0.03);
            if (stage >= 2) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, vfxCount * 4, 2.6, 2.5, 2.6, 0.18);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, stage * 3, 2.0, 2.0, 2.0, 0.06);
            }
            if (stage >= 3) {
                level.sendParticles(ParticleTypes.DRAGON_BREATH, cx, cy, cz, stage * 4, 3.0, 2.5, 3.0, 0.08);
            }
        }
        if (ticksRemaining <= 600 && ticksRemaining % 40 == 0) {
            double rx = (level.random.nextDouble() - 0.5) * 16.0;
            double rz = (level.random.nextDouble() - 0.5) * 16.0;
            spawnLightning(level, cx + rx, cy, cz + rz);
        }

        // Final 10-second live countdown
        if (ticksRemaining > 0 && ticksRemaining <= 200 && ticksRemaining % 20 == 0) {
            int sec = ticksRemaining / 20;
            broadcast(level, pos, 200.0D, "§4§l[ДЕТОНАЦИЯ]: §eT - " + sec + " СЕК", true);
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 2.5F, 1.3F + (10 - sec) * 0.08F);
            if (sec <= 3) {
                applyScreenPulse(level, pos, 140.0D, 30, 1);
            }
        }

        // DETONATION: shatter shield, force Core into permanent BROKEN state, shockwave!
        if (ticksRemaining <= 0) {
            active = false;
            ticksRemaining = 0;

            core.forceDetonationBroken(level, pos);
            double wipeR = 24.0D + core.getTier() * 14.0D;
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(wipeR), e -> e instanceof Enemy || ModIntegrations.isSporeEntity(e) || ModIntegrations.isHordeEntity(e))) {
                m.hurt(level.damageSources().magic(), 9999.0F);
            } // wipeHostiles

            level.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 8, 3.5, 2.5, 3.5, 0.0);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 12, 4.0, 2.5, 4.0, 0.0);
            level.sendParticles(ParticleTypes.LAVA, cx, cy, cz, 40, 5.0, 3.0, 5.0, 0.2);
            level.playSound(null, pos, SoundEvents.ENDER_DRAGON_DEATH, SoundSource.BLOCKS, 4.0F, 0.55F);
            level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0F, 0.5F);
            spawnLightning(level, cx, cy, cz);

            // Visual flash + shock effect for nearby players
            AABB box = new AABB(pos).inflate(128.0D);
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box)) {
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 55, 0, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 90, 0, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false));
            }

            broadcast(level, pos, 220.0D,
                    "§4§l[ЯДРО УНИЧТОЖЕНО]: §cЩИТ РАЗРУШЕН. РЕАКТОР ПЕРЕВЕДЁН В КРИТИЧЕСКОЕ СОСТОЯНИЕ BROKEN.", false);
            // Explosive blast around perimeter (core itself survives visually as BROKEN model)
            level.explode(null, cx, cy, cz, 10.0F, true, Level.ExplosionInteraction.NONE);
        }
    }

    public void save(CompoundTag tag) {
        tag.putBoolean("SdActive", active);
        tag.putInt("SdTicks", ticksRemaining);
    }

    public void load(CompoundTag tag) {
        active = tag.getBoolean("SdActive");
        ticksRemaining = tag.getInt("SdTicks");
    }

    private static void spawnLightning(ServerLevel level, double x, double y, double z) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
    }

    private static void applyScreenPulse(ServerLevel level, BlockPos center, double radius, int ticks, int amp) {
        AABB box = new AABB(center).inflate(radius);
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box)) {
            p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, ticks, amp, false, false));
        }
    }

    private static void broadcast(ServerLevel level, BlockPos center, double radius, String msg, boolean actionBar) {
        AABB box = new AABB(center).inflate(radius);
        List<ServerPlayer> players = level.getEntitiesOfClass(ServerPlayer.class, box);
        Component c = Component.literal(msg);
        for (ServerPlayer p : players) {
            p.displayClientMessage(c, actionBar);
        }
    }
}
