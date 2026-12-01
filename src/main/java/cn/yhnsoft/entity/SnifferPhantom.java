package cn.yhnsoft.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public final class SnifferPhantom extends SnifferBossEntity {
    private static final EntityDataAccessor<Boolean> FLYING =
            SynchedEntityData.defineId(SnifferPhantom.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> GRASPING =
            SynchedEntityData.defineId(SnifferPhantom.class, EntityDataSerializers.BOOLEAN);
    private static final double MAX_HEALTH = 20.0D;
    private static final double FLIGHT_SPEED = 1.08D;
    private static final int MAX_FLIGHT_TICKS = 32;
    private static final int CHARGE_WINDUP = 16;
    private static final int DEATH_SPIN_TICKS = 100;
    private static final int CHARGE_RUN = 13;
    private static final double BLAST_RADIUS = 3.5D;
    private static final double FLANK_RADIUS = 4.1D;
    private static final double MELEE_POSITION_RADIUS = 2.15D;
    private static final double PURSUIT_SPEED = 1.15D;

    @Nullable
    private UUID summonerId;
    private long expiresAt;
    private int ownerEpoch;
    private Vec3 flightStep = Vec3.ZERO;
    private int executionFlightTicks;
    private Vec3 executionFlightStart = Vec3.ZERO;
    private Vec3 executionFlightEnd = Vec3.ZERO;
    private double graspHeight;
    private float flankBearing = Float.NaN;
    private long chargeStartsAt = -1L;
    @Nullable
    private UUID chargeTargetId;
    @Nullable
    private Vec3 chargeAim;
    private boolean chargeTelegraphed;
    private boolean chargeCommitted;
    private boolean deathCharge;
    @Nullable
    private DamageSource fatalSource;

    public SnifferPhantom(EntityType<? extends SnifferPhantom> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return SnifferBossEntity.createAttributes().add(Attributes.MAX_HEALTH, MAX_HEALTH);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(FLYING, false);
        entityData.define(GRASPING, false);
    }

    @Override
    public boolean isPhantom() {
        return true;
    }

    @Override
    public boolean isFlyingShade() {
        return entityData.get(FLYING);
    }

    public boolean isGrasping() {
        return entityData.get(GRASPING);
    }

    @Override
    @Nullable
    public SnifferBossEntity getSummoner() {
        if (summonerId != null && level() instanceof ServerLevel server
                && server.getEntity(summonerId) instanceof SnifferBossEntity boss && !boss.isPhantom()) {
            return boss;
        }
        return null;
    }

    void bindTo(SnifferBossEntity boss, long expiresAt) {
        summonerId = boss.getUUID();
        this.expiresAt = expiresAt;
        ownerEpoch = boss.phantomEpoch();
    }

    boolean belongsTo(SnifferBossEntity boss) {
        return boss.getUUID().equals(summonerId);
    }

    void setFlankBearing(float bearing) {
        flankBearing = Mth.wrapDegrees(bearing);
    }

    boolean followFlankPath(Player target) {
        if (!Float.isFinite(flankBearing)) {
            SnifferBossEntity summoner = getSummoner();
            if (summoner == null) {
                return false;
            }
            setFlankBearing(summoner.flankBearingFor(getUUID()));
        }

        Vec3 fromTarget = position().subtract(target.position());
        float currentBearing = (float) (Mth.atan2(-fromTarget.x, fromTarget.z) * Mth.RAD_TO_DEG);
        float turn = Mth.wrapDegrees(flankBearing - currentBearing);
        if (fromTarget.horizontalDistanceSqr() > 0.25D && Math.abs(turn) > 55.0F) {
            // Take a point along the outside of the group before cutting in for melee.
            float waypoint = currentBearing + Math.copySign(50.0F, turn);
            if (followFlankWaypoint(target, waypoint, FLANK_RADIUS, false)) {
                return true;
            }
        }
        return followFlankWaypoint(target, flankBearing, MELEE_POSITION_RADIUS, true);
    }

    private boolean followFlankWaypoint(Player target, float bearing, double radius, boolean meleePosition) {
        Vec3 destination = target.position().add(Vec3.directionFromRotation(0.0F, bearing).scale(radius));
        Path path = getNavigation().createPath(BlockPos.containing(destination), 0);
        if (path == null || path.isDone() || !path.canReach()) {
            return false;
        }
        Vec3 endpoint = path.getEntityPosAtNode(this, path.getNodeCount() - 1);
        if (endpoint.distanceToSqr(position()) < 0.64D) {
            return false;
        }
        if (meleePosition && (endpoint.subtract(target.position()).horizontalDistanceSqr() > HEAD_STRIKE_REACH * HEAD_STRIKE_REACH
                || Math.abs(endpoint.y - target.getY()) > HEAD_STRIKE_HEIGHT)) {
            return false;
        }
        return getNavigation().moveTo(path, PURSUIT_SPEED);
    }

    void beginFlight(SnifferBossEntity boss, Vec3 target) {
        bindTo(boss, level().getGameTime() + MAX_FLIGHT_TICKS);
        entityData.set(FLYING, true);
        setNoAi(true);
        setNoGravity(true);
        flightStep = target.subtract(flightCenter()).normalize().scale(FLIGHT_SPEED);
        float yaw = (float) (Mth.atan2(-flightStep.x, flightStep.z) * Mth.RAD_TO_DEG);
        moveTo(getX(), getY(), getZ(), yaw, 0.0F);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    void beginGrasp(SnifferBossEntity boss, double height, long vanishAt) {
        bindTo(boss, vanishAt);
        graspHeight = height;
        entityData.set(GRASPING, true);
        setNoAi(true);
        setNoGravity(true);
        noPhysics = true;
    }

    void beginExecutionFlight(SnifferBossEntity boss, Vec3 target, int flightTicks, long impactAt) {
        beginFlight(boss, target);
        executionFlightTicks = flightTicks;
        executionFlightStart = position();
        executionFlightEnd = target.subtract(0.0D, getBbHeight() * 0.48D, 0.0D);
        expiresAt = impactAt + 1L;
        noPhysics = true;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || isRemoved()) {
            return;
        }
        SnifferBossEntity summoner = getSummoner();
        if (summoner != null && ownerEpoch != summoner.phantomEpoch()) {
            discard();
            return;
        }
        if (deathCharge) {
            // A command that disables AI during the charge must not leave a phantom stuck at one HP.
            if (level().getGameTime() > chargeStartsAt + DEATH_SPIN_TICKS + CHARGE_RUN) {
                completeCharge();
            }
            return;
        }
        if (level().getGameTime() >= expiresAt || (summoner != null && !summoner.isAlive())) {
            discard();
        } else if (isGrasping()) {
            setDeltaMovement(Vec3.ZERO);
            setPos(getX(), Math.min(graspHeight, getY() + 0.10D), getZ());
        } else if (executionFlightTicks > 0) {
            long launchAt = expiresAt - 1L - executionFlightTicks;
            double rawProgress = Mth.clamp((double) (level().getGameTime() - launchAt) / executionFlightTicks, 0.0D, 1.0D);
            // Move most of the distance early while keeping the original flight window.
            double progress = 1.0D - Math.pow(1.0D - rawProgress, 1.7D);
            Vec3 point = executionFlightStart.lerp(executionFlightEnd, progress);
            setDeltaMovement(Vec3.ZERO);
            setPos(point.x, point.y + 3.4D * progress * (1.0D - progress), point.z);
        } else if (isFlyingShade()) {
            if (isAlive()) {
                tickFlight();
            } else {
                discard();
            }
        }
    }

    boolean isAvailableForCombat() {
        return !isFlyingShade() && !isGrasping() && !deathCharge && isAlive() && !isNoAi() && !isPassenger();
    }

    boolean canJoinGroupCharge() {
        return isAvailableForCombat() && onGround()
                && !isInWater() && chargeStartsAt < 0L
                && level().getGameTime() + CHARGE_WINDUP + CHARGE_RUN + 2L < expiresAt;
    }

    void scheduleGroupCharge(Player target, long startsAt) {
        prepareCharge(target, startsAt);
        startPhantomRamCooldown(startsAt + CHARGE_WINDUP + CHARGE_RUN);
    }

    private void prepareCharge(@Nullable Player target, long startsAt) {
        chargeStartsAt = startsAt;
        chargeTargetId = target == null ? null : target.getUUID();
        chargeAim = target == null ? null : target.position();
        chargeTelegraphed = false;
        chargeCommitted = false;
    }

    @Override
    protected void customServerAiStep() {
        if (chargeStartsAt < 0L) {
            super.customServerAiStep();
            return;
        }
        long elapsed = level().getGameTime() - chargeStartsAt;
        if (elapsed < 0L) {
            return;
        }
        int windup = deathCharge ? DEATH_SPIN_TICKS : CHARGE_WINDUP;
        if (elapsed < windup) {
            if (!chargeTelegraphed) {
                stopAttack();
                SnifferBossEntity summoner = deathCharge ? getSummoner() : null;
                if (summoner != null) {
                    summoner.holdPhantomGroupUntil(expiresAt);
                }
            }
            Player target = chargeTargetId == null ? null : level().getPlayerByUUID(chargeTargetId);
            if (target == null && deathCharge) {
                target = findAttackTarget();
            }
            if (target != null && target.canBeSeenAsEnemy()) {
                chargeAim = target.position();
            }
            if (deathCharge) {
                float speed = 8.0F + 24.0F * elapsed / DEATH_SPIN_TICKS;
                spinBeforeDeathCharge(speed, elapsed % 25L == 0L);
            } else {
                telegraphPhantomCharge(chargeAim, !chargeTelegraphed);
            }
            chargeTelegraphed = true;
            return;
        }
        if (chargeAim == null || elapsed >= windup + CHARGE_RUN || (chargeCommitted && horizontalCollision)) {
            completeCharge();
            return;
        }
        if (!chargeCommitted) {
            aimRamAt(chargeAim);
            chargeCommitted = true;
        }
        if (driveRam(deathCharge ? 0.0F : 8.0F) && deathCharge) {
            completeCharge();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !deathCharge && !isGrasping() && executionFlightTicks == 0 && super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        if (isFlyingShade() || level().isClientSide || isRemoved()) {
            super.die(source);
            return;
        }
        if (!deathCharge) {
            fatalSource = source;
            deathCharge = true;
            setHealth(1.0F);
            stopAttack();
            finishPhantomCharge(0);
            Player target = source.getEntity() instanceof Player player && player.canBeSeenAsEnemy()
                    ? player : findAttackTarget();
            long startsAt = level().getGameTime() + 1L;
            prepareCharge(target, startsAt);
            expiresAt = Math.max(expiresAt, startsAt + DEATH_SPIN_TICKS + CHARGE_RUN + 22L);
            SnifferBossEntity summoner = getSummoner();
            if (summoner != null) {
                summoner.holdPhantomGroupUntil(expiresAt);
            }
        }
    }

    private void completeCharge() {
        finishPhantomCharge(18);
        chargeStartsAt = -1L;
        chargeTargetId = null;
        chargeAim = null;
        if (deathCharge) {
            deathCharge = false;
            blastPlayers();
            setHealth(0.0F);
            super.die(fatalSource == null ? damageSources().generic() : fatalSource);
            fatalSource = null;
        }
    }

    private void blastPlayers() {
        ServerLevel server = (ServerLevel) level();
        Vec3 center = flightCenter();
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z,
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        playSound(SoundEvents.GENERIC_EXPLODE, 1.5F, 0.9F);
        AABB area = new AABB(center, center).inflate(BLAST_RADIUS);
        DamageSource blast = damageSources().explosion(this, null);
        for (Player player : server.getEntitiesOfClass(Player.class, area, Player::canBeSeenAsEnemy)) {
            Vec3 offset = player.getBoundingBox().getCenter().subtract(center);
            double distance = offset.length();
            if (distance >= BLAST_RADIUS || !hasLineOfSight(player)) {
                continue;
            }
            float strength = (float) (1.0D - distance / BLAST_RADIUS);
            if (player.hurt(blast, 2.0F + 6.0F * strength)) {
                player.knockback(0.95D * strength, -offset.x, -offset.z);
            }
        }
    }

    private Vec3 flightCenter() {
        return position().add(0.0D, getBbHeight() * 0.48D, 0.0D);
    }

    private void tickFlight() {
        Vec3 start = flightCenter();
        Vec3 end = start.add(flightStep);
        HitResult obstacle = level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this));
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level(), this, start, obstacle.getLocation(),
                getBoundingBox().expandTowards(flightStep).inflate(0.5D),
                entity -> entity instanceof Player player && player.canBeSeenAsEnemy(), 0.55F);
        if (hit != null && hit.getEntity() instanceof Player player) {
            player.hurt(damageSources().mobProjectile(this, getSummoner()), 8.0F);
            discard();
        } else if (obstacle.getType() != HitResult.Type.MISS) {
            discard();
        } else {
            setDeltaMovement(Vec3.ZERO);
            setPos(getX() + flightStep.x, getY() + flightStep.y, getZ() + flightStep.z);
        }
    }

    @Override
    public boolean isPushable() {
        return !isFlyingShade() && !isGrasping() && super.isPushable();
    }

    @Override
    public boolean shouldBeSaved() {
        return !isFlyingShade() && !isGrasping() && super.shouldBeSaved();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason.shouldDestroy() && !isFlyingShade()) {
            SnifferBossEntity summoner = getSummoner();
            if (summoner != null) {
                summoner.onPhantomRemoved(getUUID());
            }
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (summonerId != null) {
            tag.putUUID("Summoner", summonerId);
        }
        tag.putLong("ExpiresAt", expiresAt);
        tag.putInt("OwnerEpoch", ownerEpoch);
        if (Float.isFinite(flankBearing)) {
            tag.putFloat("FlankBearing", flankBearing);
        }
        if (deathCharge) {
            tag.putBoolean("DeathCharge", true);
            if (chargeTargetId != null) {
                tag.putUUID("ChargeTarget", chargeTargetId);
            }
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        summonerId = tag.hasUUID("Summoner") ? tag.getUUID("Summoner") : null;
        expiresAt = tag.getLong("ExpiresAt");
        ownerEpoch = tag.getInt("OwnerEpoch");
        flankBearing = tag.contains("FlankBearing", Tag.TAG_FLOAT) ? tag.getFloat("FlankBearing") : Float.NaN;
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(MAX_HEALTH);
        setHealth(getHealth());
        deathCharge = tag.getBoolean("DeathCharge");
        if (deathCharge) {
            long startsAt = level().getGameTime() + 1L;
            prepareCharge(null, startsAt);
            chargeTargetId = tag.hasUUID("ChargeTarget") ? tag.getUUID("ChargeTarget") : null;
            expiresAt = Math.max(expiresAt, startsAt + DEATH_SPIN_TICKS + CHARGE_RUN + 22L);
        }
    }
}
