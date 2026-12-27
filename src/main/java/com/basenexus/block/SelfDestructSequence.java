package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ColdSweatCompat;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Протокол самоликвидации Ядра 2.0 (синхронизация с ритмом self_destruct.ogg).
 * Длительность: 2656 тиков (132.8 сек).
 * - Локализованная RU/EN голосовая озвучка на ключевых рубежах (включая T-15с точку невозврата).
 * - Прогрессивный структурный распад щита на протяжении всего отсчёта (с полным крахом купола на T-10с).
 * - Экстремальная тепловая волна (Cold Sweat + таяние снега/льда + жар/пепел).
 * - Ритмическая пульсация, синхронизированная с нарастающим темпом музыки.
 */
public final class SelfDestructSequence {
    public enum Phase {
        IDLE,
        ARMED,
        SPINUP,
        DESTABILIZE,
        CRITICAL,
        DETONATED
    }

    public static final int TOTAL_TICKS = 2656; // 132.8s @ 20 TPS
    public static final int ARM_WINDOW_TICKS = 200; // 10s
    public static final int FRACTURE_START_TICKS = 1200; // T-60s: shield begins animated fracture!
    public static final int ABORT_LOCK_TICKS = 300; // T-15s point of no return
    public static final int SHIELD_SHATTER_TICKS = 200; // T-10s structural dome collapse

    private Phase phase = Phase.IDLE;
    private boolean armed = false;
    private int armedTimer = 0;
    private boolean active = false;
    private int ticksRemaining = 0;

    // Staged post-detonation crater & cascading cable meltdown
    private boolean meltdownActive = false;
    private int craterStep = 0;
    private int craterMaxRadius = 0;
    private final ArrayDeque<BlockPos> cableMeltQueue = new ArrayDeque<>();
    private final Set<BlockPos> cableMeltVisited = new HashSet<>();
    private int cablesMelted = 0;

    public Phase getPhase() {
        return phase;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isArmed() {
        return armed;
    }

    public int getTicksRemaining() {
        return ticksRemaining;
    }

    public float getProgress() {
        if (!active) return 0.0F;
        return Mth.clamp(1.0F - (ticksRemaining / (float) TOTAL_TICKS), 0.0F, 1.0F);
    }

    /**
     * During T-132.8s..T-60s, shield power surges up to nearly 2x (1.0 -> 1.95) WITHOUT breaking!
     */
    public float getShieldOvercharge() {
        if (!active || ticksRemaining <= FRACTURE_START_TICKS) return 1.0F;
        float span = (float) (TOTAL_TICKS - FRACTURE_START_TICKS);
        float surgeProg = Mth.clamp(1.0F - (ticksRemaining - FRACTURE_START_TICKS) / span, 0.0F, 1.0F);
        return 1.0F + 0.95F * surgeProg;
    }

    /**
     * Shield stays 100% intact (1.0) during overcharge (T > 60s), then structurally fractures across the final 60s -> T-10s!
     */
    public float getShieldIntegrity() {
        if (!active) return 1.0F;
        if (ticksRemaining > FRACTURE_START_TICKS) return 1.0F;
        if (ticksRemaining <= SHIELD_SHATTER_TICKS) return 0.0F;
        float span = (float) (FRACTURE_START_TICKS - SHIELD_SHATTER_TICKS);
        float frac = Mth.clamp((ticksRemaining - SHIELD_SHATTER_TICKS) / span, 0.0F, 1.0F);
        return 0.05F + 0.95F * frac;
    }

    /**
     * Escalating musical beat period in ticks, aligned to self_destruct.ogg intensity sections.
     */
    public int getBeatPeriodTicks() {
        if (ticksRemaining <= 300) return 6;   // T-15s..0s: frantic climax (~200 BPM)
        if (ticksRemaining <= 600) return 10;  // T-30s..15s: urgent drive (~120 BPM)
        if (ticksRemaining <= 1200) return 12; // T-60s..30s: destabilize (~100 BPM)
        if (ticksRemaining <= 1800) return 16; // T-90s..60s: escalation (~75 BPM)
        return 20;                             // T-132.8s..90s: heavy reactor spin-up (~60 BPM)
    }

    /**
     * Sharp 0..1 musical beat pulse (works on both client render & server tick).
     */
    public float getBeatPulse(long gameTime) {
        if (!active) return 0.0F;
        int period = getBeatPeriodTicks();
        int elapsed = Math.max(0, TOTAL_TICKS - ticksRemaining);
        double phaseRad = (elapsed % period) / (double) period * Math.PI * 2.0D;
        // Fallback smooth interpolation on client between 20t NBT syncs
        double subTick = (gameTime % period) / (double) period * Math.PI * 2.0D;
        double wave = Math.max(0.0D, Math.cos(phaseRad * 0.25D + subTick * 0.75D));
        return (float) (wave * wave * wave * wave);
    }

    public void reset() {
        this.phase = Phase.IDLE;
        this.armed = false;
        this.armedTimer = 0;
        this.active = false;
        this.ticksRemaining = 0;
        this.meltdownActive = false;
        this.craterStep = 0;
        this.craterMaxRadius = 0;
        this.cablesMelted = 0;
        this.cableMeltQueue.clear();
        this.cableMeltVisited.clear();
    }

    public void armOrConfirm(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (active) {
            player.displayClientMessage(Component.literal("§c[СИСТЕМА]: Самоликвидация уже запущена! Для отмены жмите §aОТМЕНА§c (до T-15с)."), true);
            return;
        }
        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        if (!armed) {
            armed = true;
            armedTimer = ARM_WINDOW_TICKS;
            phase = Phase.ARMED;
            if (sfx > 0.01F) {
                level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.4F * sfx, 0.5F);
            }
            player.sendSystemMessage(Component.literal(
                    "§c§l[ВНИМАНИЕ]: §eСамоликвидация ВЗВЕДЕНА. Нажмите §c⚠ ЛИКВИД. §eещё раз за 10 сек для запуска!"
            ));
            return;
        }
        armed = false;
        armedTimer = 0;
        active = true;
        ticksRemaining = TOTAL_TICKS;
        phase = Phase.SPINUP;
        if (sfx > 0.01F) {
            level.playSound(null, pos, BaseNexusMod.SELF_DESTRUCT_SOUND.get(), SoundSource.RECORDS, 4.0F * sfx, 1.0F);
        }
        broadcast(level, pos, 180.0D,
                "§4§l[АВТОМАТИКА]: §cВНИМАНИЕ! АКТИВИРОВАН ПРОТОКОЛ САМОЛИКВИДАЦИИ БАЗЫ. "
                        + "ДО ДЕТОНАЦИИ ЯДРА: §e2 МИН 13 СЕК§c. НАЧАТ РАЗГОН РЕАКТОРА.", false);
        broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.arm");
    }

    public void triggerAutoDestruct(ServerLevel level, BlockPos pos) {
        if (active) return;
        armed = false;
        armedTimer = 0;
        active = true;
        ticksRemaining = TOTAL_TICKS;
        phase = Phase.SPINUP;
        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        if (sfx > 0.01F) {
            level.playSound(null, pos, BaseNexusMod.SELF_DESTRUCT_SOUND.get(), SoundSource.RECORDS, 4.0F * sfx, 1.0F);
        }
        broadcast(level, pos, 180.0D,
                "§4§l[АВТО-ЛИКВИДАЦИЯ]: §cЩИТ ПРОБИТ, HP ЯДРА < 1%! АКТИВИРОВАН ПРОТОКОЛ САМОЛИКВИДАЦИИ.", false);
        broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.arm");
    }

    public boolean abort(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return abort(player, level, pos, null);
    }

    public boolean abort(ServerPlayer player, ServerLevel level, BlockPos pos, @Nullable BaseCoreBlockEntity core) {
        if (!active) {
            if (armed) {
                armed = false;
                armedTimer = 0;
                phase = Phase.IDLE;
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
        float elapsedFraction = getProgress();
        active = false;
        ticksRemaining = 0;
        phase = Phase.IDLE;

        // Immediately stop self-destruct countdown music on all nearby clients
        ClientboundStopSoundPacket stopMusic = new ClientboundStopSoundPacket(
                BaseNexusMod.SELF_DESTRUCT_SOUND.get().getLocation(), SoundSource.RECORDS);
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(220.0D))) {
            sp.connection.send(stopMusic);
        }

        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        if (sfx > 0.01F) {
            level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 2.0F * sfx, 0.9F);
        }
        if (core == null && level.getBlockEntity(pos) instanceof BaseCoreBlockEntity be) {
            core = be;
        }
        if (core != null) {
            core.applyPostAbortPenalties(level, elapsedFraction);
        }
        broadcast(level, pos, 180.0D,
                "§a§l[ОМЕГА-1]: §fПротокол самоликвидации прерван оператором §e" + player.getGameProfile().getName()
                        + "§f. Зафиксированы повреждения стабилизаторов! Щит заблокирован на время остывания.", false);
        broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.abort");
        return true;
    }

    public void tick(ServerLevel level, BlockPos pos, BaseCoreBlockEntity core) {
        boolean syncNow = false;
        if (armed) {
            armedTimer--;
            if (armedTimer <= 0) {
                armed = false;
                phase = Phase.IDLE;
                syncNow = true;
            } else if (armedTimer % 20 == 0) {
                syncNow = true;
            }
        }
        if (!active) {
            if (syncNow) core.markDirtyAndSync();
            return;
        }
        ticksRemaining--;

        Phase nextPhase = ticksRemaining <= 0 ? Phase.DETONATED
                : (ticksRemaining <= ABORT_LOCK_TICKS ? Phase.CRITICAL
                : (ticksRemaining <= 1200 ? Phase.DESTABILIZE : Phase.SPINUP));
        if (nextPhase != phase) {
            phase = nextPhase;
            syncNow = true;
        }
        if (ticksRemaining % 10 == 0) {
            syncNow = true;
        }

        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 1.5D;
        double cz = pos.getZ() + 0.5D;
        float progress = getProgress();
        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();

        // Localized RU/EN Voice + Chat Announcements at milestone timestamps
        if (ticksRemaining == 2400) {
            broadcast(level, pos, 180.0D,
                    "§4[ОМЕГА-1]: §cДО ДЕТОНАЦИИ §e2 МИНУТЫ§c. ЗАФИКСИРОВАН ТЕРМИЧЕСКИЙ ПЕРЕГРУЗ РЕАКТОРА.", false);
            broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.t120");
            applyScreenPulse(level, pos, 96.0D, 35, 0);
        } else if (ticksRemaining == 1800) {
            broadcast(level, pos, 180.0D,
                    "§4[СИСТЕМА]: §c90 СЕКУНД! НАЧАТ СТРУКТУРНЫЙ РАСПАД ЩИТА. ТЕМПЕРАТУРА ВОКРУГ ЯДРА КРИТИЧЕСКАЯ!", false);
            broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.t90");
            spawnLightning(level, cx + 6, cy, cz + 6);
            applyScreenPulse(level, pos, 96.0D, 45, 0);
        } else if (ticksRemaining == 1200) {
            broadcast(level, pos, 180.0D,
                    "§4§l[ОМЕГА-1]: §e60 СЕКУНД ДО ДЕТОНАЦИИ. §cЦЕЛОСТНОСТЬ ЩИТА < 50%. ЖМИТЕ §aОТМЕНА §cВ ТЕРМИНАЛЕ!", false);
            broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.t60");
            spawnLightning(level, cx - 5, cy, cz + 5);
            applyScreenPulse(level, pos, 110.0D, 60, 0);
        } else if (ticksRemaining == 600) {
            broadcast(level, pos, 180.0D,
                    "§4§l[КРИТИЧНО]: §c30 СЕКУНД! КУПОЛ РАЗРУШАЕТСЯ НА ФРАГМЕНТЫ. ПРИОРИТЕТ — ЭВАКУАЦИЯ!", false);
            broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.t30");
            spawnLightning(level, cx + 4, cy, cz - 5);
            spawnLightning(level, cx - 4, cy, cz - 4);
            applyScreenPulse(level, pos, 128.0D, 80, 1);
        } else if (ticksRemaining == 440) {
            boolean hasCable = false;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                for (int dist = 1; dist <= 2; dist++) {
                    BlockPos check = pos.relative(d, dist);
                    if (level.isLoaded(check) && level.getBlockEntity(check) instanceof EnergyCableBlockEntity) {
                        hasCable = true;
                        break;
                    }
                }
                if (hasCable) break;
            }
            if (hasCable) {
                broadcastVoice(level, pos, 180.0D, "basenexus.sd.voice.diag_conduit_lava");
            }
        } else if (ticksRemaining == ABORT_LOCK_TICKS) {
            broadcast(level, pos, 200.0D,
                    "§4§l[БЛОКИРОВКА]: §cВНИМАНИЕ! ДО УНИЧТОЖЕНИЯ ЯДРА 15 СЕКУНД. ОТМЕНА ДЕТОНАЦИИ БОЛЬШЕ НЕВОЗМОЖНА!", false);
            broadcastVoice(level, pos, 200.0D, "basenexus.sd.voice.t15");
            applyScreenPulse(level, pos, 140.0D, 100, 1);
        } else if (ticksRemaining == SHIELD_SHATTER_TICKS) {
            // Structural total collapse of the shield dome at T-10s (physical glass shatter!)
            double r = core.getShieldRadius();
            broadcastShieldBreach(level, pos, (float) r, 0xFF5522, true);
            core.setShieldFlicker(false);
            broadcast(level, pos, 200.0D,
                    "§4§l[РАЗРУШЕНИЕ ЩИТА]: §c10 СЕКУНД! ЗАЩИТНЫЙ КУПОЛ ПОЛНОСТЬЮ РАЗРУШЕН!", false);
            broadcastVoice(level, pos, 200.0D, "basenexus.sd.voice.final_countdown");
            if (sfx > 0.01F) {
                level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 3.0F * sfx, 0.55F);
                level.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.BLOCKS, 2.5F * sfx, 0.72F);
            }
            for (int i = 0; i < 24; i++) {
                double ang = (Math.PI * 2.0D * i) / 24.0D;
                double sx = cx + Math.cos(ang) * r;
                double sz = cz + Math.sin(ang) * r;
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, cy + 1.5D, sz, 10, 0.6, 2.5, 0.6, 0.25);
                level.sendParticles(ParticleTypes.FLAME, sx, cy + 1.0D, sz, 6, 0.5, 1.5, 0.5, 0.08);
            }
            syncNow = true;
        }

        // Extreme Thermal Overload Wave (Cold Sweat heatwave + snow/ice melting around core)
        if (ticksRemaining > 0 && ticksRemaining % 10 == 0) {
            double heatRadius = 14.0D + progress * 30.0D;
            float baseIntensity = Mth.clamp(0.18F + progress * 0.95F, 0.18F, 1.0F);
            AABB heatBox = new AABB(pos).inflate(heatRadius);
            for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, heatBox)) {
                double dist = Math.sqrt(sp.distanceToSqr(cx, cy, cz));
                if (dist <= heatRadius) {
                    float falloff = (float) Math.max(0.2D, 1.0D - (dist / (heatRadius + 4.0D)));
                    ColdSweatCompat.applyOverheatWave(sp, baseIntensity * falloff);
                    if (progress >= 0.55F && dist < 12.0D) {
                        level.sendParticles(ParticleTypes.SMOKE, sp.getX(), sp.getY() + 1.0D, sp.getZ(), 2, 0.4, 0.5, 0.4, 0.02);
                    }
                }
            }

            // Physically melt snow & ice in an expanding thermal radius around the reactor
            int meltR = (int) Math.min(20, 6 + progress * 14);
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int samples = progress > 0.5F ? 14 : 6;
            for (int i = 0; i < samples; i++) {
                int dx = level.random.nextInt(meltR * 2 + 1) - meltR;
                int dy = level.random.nextInt(9) - 4;
                int dz = level.random.nextInt(meltR * 2 + 1) - meltR;
                mp.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                if (!level.isLoaded(mp)) continue;
                BlockState bs = level.getBlockState(mp);
                if (bs.is(Blocks.SNOW) || bs.is(Blocks.SNOW_BLOCK)) {
                    level.setBlock(mp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    level.sendParticles(ParticleTypes.CLOUD, mp.getX() + 0.5, mp.getY() + 0.3, mp.getZ() + 0.5, 2, 0.2, 0.2, 0.2, 0.02);
                } else if (bs.is(Blocks.ICE) || bs.is(Blocks.FROSTED_ICE)) {
                    level.setBlock(mp, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }

        // Musical Beat-Synced Reactor Throb, Structural Shield Sparks & Lightning
        int beatPeriod = getBeatPeriodTicks();
        int elapsed = Math.max(0, TOTAL_TICKS - ticksRemaining);
        boolean onBeat = (elapsed % beatPeriod) == 0;
        int tierScale = Math.max(1, core.getTier() + 1);
        int stage = (ticksRemaining < 300 ? 4 : (ticksRemaining < 600 ? 3 : (ticksRemaining < 1200 ? 2 : 1)));
        int vfxCount = stage * Math.min(3, tierScale);

        if (onBeat) {
            // Core thermal burst synced right on the musical beat!
            level.sendParticles(ParticleTypes.FLAME, cx, cy, cz, vfxCount * 5, 1.5, 2.2, 1.5, 0.09);
            level.sendParticles(ParticleTypes.LAVA, cx, cy + 0.5D, cz, vfxCount * 3, 1.2, 1.4, 1.2, 0.10);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 1.0D, cz, vfxCount * 6, 2.2, 2.4, 2.2, 0.20);
            if (stage >= 2 && core.isShieldActive()) {
                // Shed fracturing shield sparks around the shield perimeter on every beat!
                double r = core.getShieldRadius();
                int arcs = 4 + stage * 2;
                for (int ai = 0; ai < arcs; ai++) {
                    double ang = level.random.nextDouble() * Math.PI * 2.0D;
                    double sx = cx + Math.cos(ang) * r;
                    double sz = cz + Math.sin(ang) * r;
                    double sy = cy + (level.random.nextDouble() - 0.2D) * Math.min(8.0D, r * 0.45D);
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 5, 0.4, 0.6, 0.4, 0.12);
                    level.sendParticles(ParticleTypes.FLAME, sx, sy, sz, 2, 0.3, 0.4, 0.3, 0.04);
                }
            }
            if (stage >= 3) {
                level.sendParticles(ParticleTypes.DRAGON_BREATH, cx, cy, cz, stage * 5, 3.2, 2.8, 3.2, 0.09);
            }
            if (sfx > 0.01F && ticksRemaining > 200 && stage >= 2 && (elapsed % (beatPeriod * 2) == 0)) {
                level.playSound(null, pos, SoundEvents.WARDEN_HEARTBEAT, SoundSource.BLOCKS, 1.3F * sfx, 0.85F + progress * 0.45F);
            }
            if (stage >= 3 && (elapsed % (beatPeriod * 3) == 0)) {
                double rx = (level.random.nextDouble() - 0.5) * 16.0;
                double rz = (level.random.nextDouble() - 0.5) * 16.0;
                spawnLightning(level, cx + rx, cy, cz + rz);
            }
        } else if (ticksRemaining % 4 == 0) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 1.2D, cz, stage * 2, 1.4, 1.6, 1.4, 0.03);
            if (stage >= 2) {
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, stage * 2, 1.8, 1.8, 1.8, 0.05);
            }
        }

        // Final 10-second live countdown
        if (ticksRemaining > 0 && ticksRemaining <= 200 && ticksRemaining % 20 == 0) {
            int sec = ticksRemaining / 20;
            broadcast(level, pos, 200.0D, "§4§l[ДЕТОНАЦИЯ]: §eT - " + sec + " СЕК", true);
            if (sfx > 0.01F) {
                level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 2.5F * sfx, 1.3F + (10 - sec) * 0.08F);
            }
            if (sec <= 3) {
                applyScreenPulse(level, pos, 140.0D, 30, 1);
            }
        }

        // DETONATION: force Core into DESTROYED state, shockwave & physical crater!
        if (ticksRemaining <= 0) {
            active = false;
            ticksRemaining = 0;
            phase = Phase.DETONATED;
            broadcastVoice(level, pos, 220.0D, "basenexus.sd.voice.detonate");

            int tierIdx = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, core.getTier()));
            int[] tierCraterRadii = {5, 7, 11, 16, 21, 28};
            float scaleMult = BaseNexusConfig.EXPLOSION_SCALE_MULT.get().floatValue();
            int maxCraterR = Math.max(4, Math.round(tierCraterRadii[tierIdx] * scaleMult));

            // Seed staged crater & cascading cable meltdown BEFORE forceDetonationDestroyed clears dummies
            startMeltdown(pos, core.getDummyPositions(), maxCraterR);

            core.forceDetonationDestroyed(level, pos);
            double wipeR = Math.max(24.0D + core.getTier() * 14.0D, maxCraterR * 1.4D);
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(wipeR),
                    e -> e instanceof Enemy || ModIntegrations.isSporeEntity(e) || ModIntegrations.isHordeEntity(e))) {
                m.hurt(level.damageSources().magic(), 9999.0F);
            }

            level.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 12, 4.0, 3.0, 4.0, 0.0);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 16, 4.5, 3.0, 4.5, 0.0);
            level.sendParticles(ParticleTypes.LAVA, cx, cy, cz, 60, 5.5, 3.5, 5.5, 0.25);
            if (sfx > 0.01F) {
                level.playSound(null, pos, SoundEvents.ENDER_DRAGON_DEATH, SoundSource.BLOCKS, 4.0F * sfx, 0.55F);
                level.playSound(null, pos, SoundEvents.WITHER_DEATH, SoundSource.BLOCKS, 4.0F * sfx, 0.65F);
                level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0F * sfx, 0.48F);
            }
            spawnLightning(level, cx, cy, cz);
            for (int li = 0; li < 6; li++) {
                double ang = (Math.PI * 2.0D * li) / 6.0D;
                spawnLightning(level, cx + Math.cos(ang) * 6.5D, cy, cz + Math.sin(ang) * 6.5D);
            }

            AABB box = new AABB(pos).inflate(Math.max(96.0D, maxCraterR * 1.75D));
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box)) {
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 55, 0, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 90, 0, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false));
                ColdSweatCompat.applyOverheatWave(p, 1.0F);
            }

            broadcast(level, pos, 220.0D,
                    "§4§l[ЯДРО УНИЧТОЖЕНО]: §cЩИТ РАЗРУШЕН. РЕАКТОР ПЕРЕВЕДЁН В СОСТОЯНИЕ DESTROYED! ТРЕБУЕТСЯ РЕКОНСТРУКТОР ЯДРА.", false);

            CompoundTag huskSnapshot = core.saveWithoutMetadata(level.registryAccess());
            float immediateBlast = 4.0F + tierIdx * 1.6F;
            Level.ExplosionInteraction interaction = BaseNexusConfig.DETONATION_GRIEFING.get()
                    ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE;
            level.explode(null, cx, cy, cz, immediateBlast, true, interaction);
            if (!level.getBlockState(pos).is(BaseNexusMod.BASE_CORE_BLOCK.get())) {
                level.setBlock(pos, BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                if (level.getBlockEntity(pos) instanceof BaseCoreBlockEntity restoredHusk) {
                    restoredHusk.loadWithComponents(huskSnapshot, level.registryAccess());
                    restoredHusk.forceDetonationDestroyed(level, pos);
                    restoredHusk.getSelfDestruct().copyMeltdownFrom(this);
                }
            } else {
                core.assembleMultiblock();
                core.markDirtyAndSync();
            }
            return;
        }

        if (syncNow) {
            core.markDirtyAndSync();
        }
    }

    public void save(CompoundTag tag) {
        tag.putString("SdPhase", phase.name());
        tag.putBoolean("SdArmed", armed);
        tag.putInt("SdArmedTimer", armedTimer);
        tag.putBoolean("SdActive", active);
        tag.putInt("SdTicks", ticksRemaining);
        tag.putBoolean("SdMeltdown", meltdownActive);
        if (meltdownActive) {
            tag.putInt("SdCraterStep", craterStep);
            tag.putInt("SdCraterMaxR", craterMaxRadius);
            tag.putInt("SdCablesMelted", cablesMelted);
            int qCap = Math.min(cableMeltQueue.size(), 4096);
            long[] qArr = new long[qCap];
            int qi = 0;
            for (BlockPos bp : cableMeltQueue) {
                if (qi >= qCap) break;
                qArr[qi++] = bp.asLong();
            }
            tag.putLongArray("SdMeltQueue", qArr);
            int vCap = Math.min(cableMeltVisited.size(), 8192);
            long[] vArr = new long[vCap];
            int vi = 0;
            for (BlockPos bp : cableMeltVisited) {
                if (vi >= vCap) break;
                vArr[vi++] = bp.asLong();
            }
            tag.putLongArray("SdMeltVisited", vArr);
        }
    }

    public void load(CompoundTag tag) {
        armed = tag.getBoolean("SdArmed");
        armedTimer = tag.getInt("SdArmedTimer");
        active = tag.getBoolean("SdActive");
        ticksRemaining = tag.getInt("SdTicks");
        if (tag.contains("SdPhase")) {
            try {
                phase = Phase.valueOf(tag.getString("SdPhase"));
            } catch (IllegalArgumentException e) {
                phase = Phase.IDLE;
            }
        } else {
            phase = active ? Phase.SPINUP : (armed ? Phase.ARMED : Phase.IDLE);
        }
        meltdownActive = tag.getBoolean("SdMeltdown");
        craterStep = tag.getInt("SdCraterStep");
        craterMaxRadius = tag.getInt("SdCraterMaxR");
        cablesMelted = tag.getInt("SdCablesMelted");
        cableMeltQueue.clear();
        cableMeltVisited.clear();
        if (meltdownActive) {
            for (long packed : tag.getLongArray("SdMeltQueue")) {
                BlockPos imm = BlockPos.of(packed).immutable();
                cableMeltQueue.add(imm);
                cableMeltVisited.add(imm);
            }
            for (long packed : tag.getLongArray("SdMeltVisited")) {
                cableMeltVisited.add(BlockPos.of(packed).immutable());
            }
        }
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

    public void startMeltdown(BlockPos corePos, List<BlockPos> dummies, int maxCraterR) {
        this.meltdownActive = true;
        this.craterStep = 2;
        this.craterMaxRadius = maxCraterR;
        this.cablesMelted = 0;
        this.cableMeltQueue.clear();
        this.cableMeltVisited.clear();
        this.cableMeltVisited.add(corePos.immutable());
        this.cableMeltQueue.add(corePos.immutable());
        for (BlockPos d : dummies) {
            BlockPos imm = d.immutable();
            if (this.cableMeltVisited.add(imm)) {
                this.cableMeltQueue.add(imm);
            }
        }
    }

    public void copyMeltdownFrom(SelfDestructSequence other) {
        this.meltdownActive = other.meltdownActive;
        this.craterStep = other.craterStep;
        this.craterMaxRadius = other.craterMaxRadius;
        this.cablesMelted = other.cablesMelted;
        this.cableMeltQueue.clear();
        this.cableMeltQueue.addAll(other.cableMeltQueue);
        this.cableMeltVisited.clear();
        this.cableMeltVisited.addAll(other.cableMeltVisited);
    }

    public void tickMeltdown(ServerLevel sl, BlockPos corePos) {
        if (!meltdownActive) return;

        boolean griefing = BaseNexusConfig.DETONATION_GRIEFING.get();
        boolean respectClaims = BaseNexusConfig.MELTDOWN_RESPECT_CLAIMS.get();
        List<BaseCoreBlockEntity> allCores = respectClaims ? BaseCoreRegistry.getCores(sl) : List.of();

        // 1. Staged spherical crater expansion (2 shells per tick max, bounded to avoid server freeze)
        if (griefing && craterStep <= craterMaxRadius) {
            int rPrev = Math.max(0, craterStep - 2);
            int rCurr = craterStep;
            int rPrevSq = rPrev * rPrev;
            int rCurrSq = rCurr * rCurr;
            int yMin = Math.max(-craterMaxRadius / 2, -16);
            int yMax = Math.min(craterMaxRadius / 2 + 4, 24);
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int broken = 0;
            for (int dx = -rCurr; dx <= rCurr && broken < 900; dx++) {
                for (int dz = -rCurr; dz <= rCurr && broken < 900; dz++) {
                    int hSq = dx * dx + dz * dz;
                    if (hSq > rCurrSq) continue;
                    for (int dy = yMin; dy <= yMax && broken < 900; dy++) {
                        int dSq = hSq + dy * dy;
                        if (dSq <= rPrevSq || dSq > rCurrSq) continue;
                        // Keep core husk & its 3x3 crater pedestal intact
                        if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && dy >= -1 && dy <= 0) continue;
                        mp.set(corePos.getX() + dx, corePos.getY() + dy, corePos.getZ() + dz);
                        if (!sl.isLoaded(mp) || sl.isOutsideBuildHeight(mp)) continue;
                        if (respectClaims && isProtectedByOtherCore(allCores, corePos, mp)) continue;
                        BlockState bs = sl.getBlockState(mp);
                        if (bs.isAir()) continue;
                        float hardness = bs.getDestroySpeed(sl, mp);
                        if (hardness < 0.0F || hardness >= 50.0F) continue;
                        // Outer 25% of crater is jagged/scorched
                        if (rCurr > craterMaxRadius * 0.75F && sl.random.nextFloat() < 0.45F) continue;
                        if (dy <= -1 && sl.random.nextFloat() < 0.06F) {
                            sl.setBlock(mp, Blocks.FIRE.defaultBlockState(), Block.UPDATE_CLIENTS);
                        } else {
                            sl.setBlock(mp, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                        broken++;
                    }
                }
            }
            craterStep += 2;
        } else if (!griefing) {
            craterStep = craterMaxRadius + 1;
        }

        // 2. Cascading meltdown of connected energy cables into lava (flowing outward via BFS)
        int maxCables = BaseNexusConfig.MELTDOWN_MAX_CABLES.get();
        int processed = 0;
        while (!cableMeltQueue.isEmpty() && processed < 48 && cablesMelted < maxCables) {
            BlockPos cur = cableMeltQueue.poll();
            processed++;
            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                BlockPos imm = next.immutable();
                if (!cableMeltVisited.add(imm) || !sl.isLoaded(imm)) continue;
                if (respectClaims && isProtectedByOtherCore(allCores, corePos, imm)) continue;

                BlockState bs = sl.getBlockState(imm);
                Block blk = bs.getBlock();
                if (blk instanceof EnergyCableBlock || blk instanceof UndergroundCableBlock) {
                    sl.setBlock(imm, Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
                    cablesMelted++;
                    sl.sendParticles(ParticleTypes.LAVA, imm.getX() + 0.5, imm.getY() + 0.5, imm.getZ() + 0.5, 3, 0.2, 0.2, 0.2, 0.05);
                    if (cablesMelted % 8 == 0) {
                        sl.playSound(null, imm, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 0.8F, 0.9F + sl.random.nextFloat() * 0.2F);
                    }
                    cableMeltQueue.add(imm);
                } else if (blk instanceof PowerPylonBlock || blk instanceof PowerRelayPoleBlock
                        || blk instanceof NexusCapacitorBlock || blk instanceof NexusDummyBlock) {
                    cableMeltQueue.add(imm);
                }
            }
        }

        if (craterStep > craterMaxRadius && (cableMeltQueue.isEmpty() || cablesMelted >= maxCables)) {
            meltdownActive = false;
            cableMeltQueue.clear();
            cableMeltVisited.clear();
        }
    }

    private static boolean isProtectedByOtherCore(List<BaseCoreBlockEntity> cores, BlockPos selfPos, BlockPos targetPos) {
        for (BaseCoreBlockEntity other : cores) {
            if (other.getBlockPos().equals(selfPos) || !other.isShieldActive()) continue;
            if (ShieldShapeHelper.isInside(other, targetPos.getCenter(), 1.0D)) {
                return true;
            }
        }
        return false;
    }

    public static void broadcastShieldBreach(ServerLevel level, BlockPos center, float radius, int colorRgb, boolean isSelfDestruct) {
        AABB box = new AABB(center).inflate(Math.max(128.0D, radius + 64.0D));
        NexusPackets.ShieldBreachPayload pkt = new NexusPackets.ShieldBreachPayload(center, radius, colorRgb, isSelfDestruct);
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box)) {
            PacketDistributor.sendToPlayer(p, pkt);
        }
    }

    public static void broadcastVoice(ServerLevel level, BlockPos center, double radius, String langKey) {
        AABB box = new AABB(center).inflate(radius);
        NexusPackets.SelfDestructVoicePayload pkt = new NexusPackets.SelfDestructVoicePayload(center, langKey);
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box)) {
            PacketDistributor.sendToPlayer(p, pkt);
        }
    }
}
