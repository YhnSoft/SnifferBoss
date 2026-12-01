package cn.yhnsoft.entity;

import com.mojang.serialization.Dynamic;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.WardenAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public final class WardenPhantom extends Warden {
    public static final float MELEE_DAMAGE = 8.0F;
    public static final float SONIC_DAMAGE = 8.0F;
    private static final double MOVE_SPEED = 0.24D;
    private static final int SONIC_COOLDOWN_TICKS = 160;
    private static final int SONIC_ANIMATION_FIRE_TICK = 34;
    private static final int SONIC_ANIMATION_RECOVERY = 26;
    private static final EntityDataAccessor<Long> EXECUTION_SONIC_RELEASE =
            SynchedEntityData.defineId(WardenPhantom.class, EntityDataSerializers.LONG);
    private static final ThreadLocal<WardenPhantom> DARKNESS_PULSE = new ThreadLocal<>();
    @Nullable
    private UUID summonerId;
    @Nullable
    private UUID linkedTarget;
    private int orphanTicks;
    private long nextSonicCharge;
    private boolean staged;
    private boolean executionSonicFired;
    private boolean cancellingDig;

    public WardenPhantom(EntityType<? extends WardenPhantom> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Warden.createAttributes().add(Attributes.MAX_HEALTH, 250.0D)
                .add(Attributes.MOVEMENT_SPEED, MOVE_SPEED)
                .add(Attributes.ATTACK_DAMAGE, MELEE_DAMAGE);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(EXECUTION_SONIC_RELEASE, -1L);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (EXECUTION_SONIC_RELEASE.equals(key) && level().isClientSide() && entityData.get(EXECUTION_SONIC_RELEASE) >= 0L) {
            sonicBoomAnimationState.stop();
            attackAnimationState.stop();
            roarAnimationState.stop();
            sniffAnimationState.stop();
        }
    }

    public static boolean blocksNativeDarkness(LivingEntity target, MobEffectInstance effect) {
        WardenPhantom source = DARKNESS_PULSE.get();
        return source != null && source.level() == target.level() && effect.getEffect() == MobEffects.DARKNESS
                && effect.getDuration() == 260 && effect.getAmplifier() == 0 && !effect.isVisible();
    }

    void bindTo(SnifferBossEntity summoner) {
        summonerId = summoner.getUUID();
        setPersistenceRequired();
    }

    @Override
    protected Brain<?> makeBrain(Dynamic<?> savedMemory) {
        Brain<?> brain = super.makeBrain(savedMemory);
        // Summoned companions are built directly, so vanilla finalizeSpawn never seeds this memory.
        brain.setMemory(MemoryModuleType.DIG_COOLDOWN, Unit.INSTANCE);
        return brain;
    }

    @Nullable
    public SnifferBossEntity getSummoner() {
        if (summonerId != null && level() instanceof ServerLevel server
                && server.getEntity(summonerId) instanceof SnifferBossEntity boss && !boss.isPhantom()) {
            return boss;
        }
        return null;
    }

    @Override
    public boolean canTargetEntity(@Nullable Entity entity) {
        return entity instanceof Player && entity.getUUID().equals(linkedTarget) && super.canTargetEntity(entity);
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (staged) {
            return false;
        }
        return super.hurt(source, amount);
    }

    @Override
    protected void customServerAiStep() {
        SnifferBossEntity boss = getSummoner();
        if (boss != null && !boss.ownsWardenPhantom(getUUID())) {
            discard();
            return;
        }
        long releaseAt = entityData.get(EXECUTION_SONIC_RELEASE);
        if (staged || (releaseAt >= 0L && level().getGameTime() < releaseAt + SONIC_ANIMATION_RECOVERY)) {
            getNavigation().stop();
            setSpeed(0.0F);
            setDeltaMovement(0.0D, getDeltaMovement().y, 0.0D);
            return;
        }
        Player player = boss == null ? null : boss.findAttackTarget();
        linkedTarget = player == null ? null : player.getUUID();
        LivingEntity current = getTarget();
        if (current != null && current != player) {
            clearAnger(current);
            getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            getNavigation().stop();
        }
        if (player == null) {
            getBrain().eraseMemory(MemoryModuleType.ROAR_TARGET);
        }
        if (player != null && canTargetEntity(player)) {
            if (getAngerManagement().getActiveAnger(player) < 85) {
                increaseAngerAt(player, 100, false);
            }
            if (getTarget() != player) {
                setAttackTarget(player);
            }
        }

        long now = level().getGameTime();
        enforceSonicCooldown(now);
        // Scope the effect veto to the tick on which vanilla emits this Warden's aura.
        if ((tickCount + getId()) % 120 == 0) {
            DARKNESS_PULSE.set(this);
            try {
                super.customServerAiStep();
            } finally {
                DARKNESS_PULSE.remove();
            }
        } else {
            super.customServerAiStep();
        }
        if (now >= nextSonicCharge && getBrain().hasMemoryValue(MemoryModuleType.SONIC_BOOM_SOUND_DELAY)) {
            long windup = getBrain().getTimeUntilExpiry(MemoryModuleType.SONIC_BOOM_SOUND_DELAY);
            nextSonicCharge = now + windup + SONIC_COOLDOWN_TICKS;
        }
        enforceSonicCooldown(now);
        if (boss != null && player == null && tickCount % 10 == 0 && distanceToSqr(boss) > 25.0D) {
            getNavigation().moveTo(boss, 1.0D);
        }
    }

    private void enforceSonicCooldown(long now) {
        long remaining = nextSonicCharge - now;
        if (remaining > 0L && remaining > getBrain().getTimeUntilExpiry(MemoryModuleType.SONIC_BOOM_COOLDOWN)) {
            // Native melee and Sonic Boom recovery can overwrite this memory with a shorter cooldown.
            SonicBoom.setCooldown(this, (int) remaining);
        }
    }

    @Override
    public void tick() {
        if (level() instanceof ServerLevel server) {
            long releaseAt = entityData.get(EXECUTION_SONIC_RELEASE);
            if (releaseAt >= 0L && server.getGameTime() >= releaseAt + SONIC_ANIMATION_RECOVERY) {
                entityData.set(EXECUTION_SONIC_RELEASE, -1L);
            }
            if (!getBrain().hasMemoryValue(MemoryModuleType.DIG_COOLDOWN)) {
                getBrain().setMemory(MemoryModuleType.DIG_COOLDOWN, Unit.INSTANCE);
            }
            if (hasPose(Pose.DIGGING) || getBrain().isActive(Activity.DIG)) {
                // Stopping vanilla Digging normally discards the Warden.
                cancellingDig = true;
                try {
                    getBrain().stopAll(server, this);
                } finally {
                    cancellingDig = false;
                }
                setPose(Pose.STANDING);
                WardenAi.updateActivity(this);
            }
        }
        super.tick();
        if (level().isClientSide() && isAlive() && !isInvisible() && tickCount % 6 == 0) {
            RitualParticles.orbit(level(), position(), random, tickCount, 2.15D);
        }
        if (!level().isClientSide && isAlive()) {
            SnifferBossEntity boss = getSummoner();
            if (boss == null ? ++orphanTicks > 100 : !boss.isAlive()) {
                discard();
            } else if (boss != null) {
                orphanTicks = 0;
            }
        }
    }

    void stageForExecution(Vec3 position, Vec3 victim) {
        staged = true;
        executionSonicFired = false;
        entityData.set(EXECUTION_SONIC_RELEASE, -1L);
        getNavigation().stop();
        getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (level() instanceof ServerLevel server) {
            getBrain().stopAll(server, this);
        }
        Vec3 direction = victim.subtract(position);
        float yaw = (float) (Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG);
        moveTo(position.x, position.y, position.z, yaw, 0.0F);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        setDeltaMovement(Vec3.ZERO);
    }

    void releaseFromExecution() {
        staged = false;
        if (!executionSonicFired) {
            entityData.set(EXECUTION_SONIC_RELEASE, -1L);
        }
    }

    void chargeExecutionSonicBoom(long releaseAt) {
        entityData.set(EXECUTION_SONIC_RELEASE, releaseAt);
        playSound(SoundEvents.WARDEN_SONIC_CHARGE, 3.0F, 0.65F);
    }

    public long executionSonicFrame(float partialTick) {
        long fireAt = entityData.get(EXECUTION_SONIC_RELEASE);
        if (fireAt < 0L) {
            return -1L;
        }
        float relativeTick = (level().getGameTime() - fireAt) + partialTick;
        if (relativeTick >= SONIC_ANIMATION_RECOVERY) {
            return -1L;
        }
        // Stretch the windup, then play the native recoil at its normal speed after impact.
        float animationTick = relativeTick < 0.0F
                ? SONIC_ANIMATION_FIRE_TICK * Mth.clamp(1.0F + relativeTick / ExecutionSeal.SONIC_WINDUP, 0.0F, 1.0F)
                : SONIC_ANIMATION_FIRE_TICK + relativeTick;
        return Math.round(animationTick * 50.0F);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(3.5D, 0.8D, 3.5D);
    }

    void fireExecutionSonicBoom(ServerLevel server, Vec3 target) {
        executionSonicFired = true;
        Vec3 origin = position().add(0.0D, 1.6D, 0.0D);
        Vec3 beam = target.subtract(origin);
        Vec3 direction = beam.normalize();
        for (int i = 1; i <= Mth.ceil(beam.length() * 2.0D) + 2; i++) {
            Vec3 point = origin.add(direction.scale(i * 0.5D));
            server.sendParticles(ParticleTypes.SONIC_BOOM, point.x, point.y, point.z, 1, 0, 0, 0, 0);
        }
        playSound(SoundEvents.WARDEN_SONIC_BOOM, 3.0F, 1.0F);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (cancellingDig && reason == RemovalReason.DISCARDED) {
            return;
        }
        if (!level().isClientSide && (reason.shouldDestroy() || reason == RemovalReason.CHANGED_DIMENSION)) {
            SnifferBossEntity boss = getSummoner();
            if (boss != null) {
                boss.onWardenPhantomRemoved(getUUID());
            }
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (summonerId != null) {
            tag.putUUID("SnifferSummoner", summonerId);
        }
        tag.putLong("NextSonicCharge", nextSonicCharge);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        summonerId = tag.hasUUID("SnifferSummoner") ? tag.getUUID("SnifferSummoner") : null;
        nextSonicCharge = tag.getLong("NextSonicCharge");
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(MOVE_SPEED);
    }
}
