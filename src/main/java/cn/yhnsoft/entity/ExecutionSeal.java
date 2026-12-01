package cn.yhnsoft.entity;

import cn.yhnsoft.snifferboss.SnifferBoss;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class ExecutionSeal extends Entity {
    public static final int IMPACT_TICK = 96;
    static final int SONIC_WINDUP = 62;
    private static final int FLIGHT_TICKS = 28;
    private static final double GRASP_RADIUS = 2.65D;
    private static final double GRASP_HEAD_DEPTH = 0.75D;
    @Nullable
    private SnifferBossEntity boss;
    @Nullable
    private WardenPhantom warden;
    @Nullable
    private ServerPlayer victim;
    private boolean releasing;

    public ExecutionSeal(EntityType<? extends ExecutionSeal> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    boolean begin(SnifferBossEntity boss, WardenPhantom warden, ServerPlayer victim) {
        this.boss = boss;
        this.warden = warden;
        this.victim = victim;
        setPos(victim.getX(), victim.getY(), victim.getZ());
        if (!level().addFreshEntity(this)) {
            return false;
        }
        if (!victim.startRiding(this, true)) {
            discard();
            return false;
        }
        victim.setHealth(1.0F);
        return true;
    }

    public boolean holds(Entity entity) {
        return !releasing && victim == entity && entity.getVehicle() == this
                && isAlive() && entity.isAlive() && boss != null && boss.canExecuteNow();
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            double radius = 0.55D + 0.8D * Mth.clamp((double) tickCount / IMPACT_TICK, 0.0D, 1.0D);
            RitualParticles.orbit(level(), position(), random, tickCount, radius);
            return;
        }
        if (!(level() instanceof ServerLevel server) || boss == null || !boss.canExecuteNow()
                || warden == null || !warden.isAlive() || victim == null || !victim.canBeSeenAsEnemy()
                || victim.level() != server || victim.getVehicle() != this) {
            discard();
            return;
        }
        Vec3 target = victim.getBoundingBox().getCenter();
        if (tickCount == 1) {
            raiseGraspingPhantoms(server);
            server.playSound(null, blockPosition(), SoundEvents.DEEPSLATE_BRICKS_BREAK, SoundSource.HOSTILE, 1.4F, 0.72F);
        } else if (tickCount == IMPACT_TICK - SONIC_WINDUP) {
            warden.chargeExecutionSonicBoom(server.getGameTime() + SONIC_WINDUP);
        } else if (tickCount == IMPACT_TICK - FLIGHT_TICKS) {
            boss.releaseExecutionShades(target, FLIGHT_TICKS, server.getGameTime() + FLIGHT_TICKS);
        } else if (tickCount >= IMPACT_TICK) {
            releasing = true;
            warden.fireExecutionSonicBoom(server, target);
            server.sendParticles(ParticleTypes.FLASH, target.x, target.y, target.z, 2, 0.12D, 0.18D, 0.12D, 0.0D);
            server.sendParticles(ParticleTypes.SOUL, target.x, target.y, target.z, 24, 0.55D, 0.45D, 0.55D, 0.055D);
            server.sendParticles(ParticleTypes.REVERSE_PORTAL, target.x, target.y, target.z,
                    14, 0.5D, 0.5D, 0.5D, 0.08D);
            server.sendParticles(ParticleTypes.ENCHANT, target.x, target.y, target.z, 8, 0.4D, 0.4D, 0.4D, 0.07D);
            server.playSound(null, blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.HOSTILE, 2.0F, 0.8F);
            DamageSource execution = new DamageSource(victim.damageSources().genericKill().typeHolder(), warden, boss);
            victim.hurt(execution, Float.MAX_VALUE);
            discard();
        }
    }

    private void raiseGraspingPhantoms(ServerLevel server) {
        if (boss == null) {
            return;
        }
        long vanishAt = server.getGameTime() + IMPACT_TICK + 5L;
        for (int i = 0; i < 4; i++) {
            float angle = 45.0F + i * 90.0F;
            Vec3 offset = Vec3.directionFromRotation(0.0F, angle).scale(GRASP_RADIUS);
            Vec3 surface = position().add(offset);
            double headPosition = surface.y - GRASP_HEAD_DEPTH;
            SnifferPhantom phantom = new SnifferPhantom(SnifferBoss.SNIFFER_PHANTOM.get(), server);
            phantom.moveTo(surface.x, headPosition - 0.70D, surface.z, Mth.wrapDegrees(angle + 180.0F), 0.0F);
            phantom.beginGrasp(boss, headPosition, vanishAt);
            server.addFreshEntity(phantom);
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        releasing = true;
        if (!level().isClientSide) {
            if (victim != null && victim.getVehicle() == this) {
                victim.stopRiding();
            }
            if (warden != null) {
                warden.releaseFromExecution();
            }
            if (boss != null) {
                boss.onExecutionSealRemoved(this);
            }
        }
        super.remove(reason);
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        if (hasPassenger(passenger)) {
            move.accept(passenger, getX(), getY(), getZ());
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(4.2D, 2.0D, 4.2D);
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
