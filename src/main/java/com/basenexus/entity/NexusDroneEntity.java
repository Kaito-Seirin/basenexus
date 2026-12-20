package com.basenexus.entity;

import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Летающий дрон Нексуса (GeckoLib 4).
 * 3 роли: BUILDER (строитель), EVACUATOR (эвакуирует раненого игрока к Ядру),
 * SCOUT (патрулирует и подсвечивает мобов Spore/орды).
 */
public class NexusDroneEntity extends PathfinderMob implements GeoEntity {
    public enum Role {
        BUILDER, EVACUATOR, SCOUT
    }

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.nexus_drone.idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private Role role = Role.SCOUT;
    private BlockPos homeCorePos = BlockPos.ZERO;
    private int aiCooldown = 0;

    public NexusDroneEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.35D)
                .add(Attributes.FLYING_SPEED, 0.45D)
                .add(Attributes.ARMOR, 4.0D);
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public void setHomeCorePos(BlockPos pos) {
        this.homeCorePos = pos.immutable();
    }

    public BlockPos getHomeCorePos() {
        return homeCorePos;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || !(level() instanceof ServerLevel sl)) {
            return;
        }
        // Soft orbital hover around home core
        if (homeCorePos != BlockPos.ZERO) {
            double angle = (tickCount * 0.04D) + (getId() * 1.5D);
            double tx = homeCorePos.getX() + 0.5D + Math.cos(angle) * 5.0D;
            double ty = homeCorePos.getY() + 4.5D + Math.sin(tickCount * 0.08D) * 0.6D;
            double tz = homeCorePos.getZ() + 0.5D + Math.sin(angle) * 5.0D;
            setDeltaMovement((tx - getX()) * 0.08D, (ty - getY()) * 0.08D, (tz - getZ()) * 0.08D);
        }

        if (aiCooldown > 0) {
            aiCooldown--;
            return;
        }
        aiCooldown = 40;

        if (role == Role.SCOUT) {
            AABB scan = getBoundingBox().inflate(28.0D);
            List<Mob> threats = sl.getEntitiesOfClass(Mob.class, scan,
                    m -> m instanceof Enemy || ModIntegrations.isSporeEntity(m) || ModIntegrations.isHordeEntity(m));
            for (Mob m : threats) {
                m.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
            }
        } else if (role == Role.EVACUATOR && homeCorePos != BlockPos.ZERO) {
            AABB scan = getBoundingBox().inflate(24.0D);
            List<Player> players = sl.getEntitiesOfClass(Player.class, scan, p -> p.getHealth() > 0 && p.getHealth() <= 6.0F);
            if (!players.isEmpty()) {
                Player target = players.get(0);
                target.teleportTo(homeCorePos.getX() + 0.5D, homeCorePos.getY() + 1.5D, homeCorePos.getZ() + 2.5D);
                target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1, false, true));
                target.displayClientMessage(Component.literal("§b[Дрон-Эвакуатор]: §fВы доставлены к безопасному Ядру!"), true);
                aiCooldown = 200;
            }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("DroneRole", role.name());
        tag.putLong("HomeCore", homeCorePos.asLong());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        try {
            role = Role.valueOf(tag.getString("DroneRole"));
        } catch (IllegalArgumentException ignored) {
            role = Role.SCOUT;
        }
        homeCorePos = BlockPos.of(tag.getLong("HomeCore"));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "idle_controller", 0,
                state -> state.setAndContinue(IDLE_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
