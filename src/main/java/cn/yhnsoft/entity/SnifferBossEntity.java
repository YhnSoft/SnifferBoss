package cn.yhnsoft.entity;

import cn.yhnsoft.snifferboss.SnifferBoss;
import com.mojang.serialization.Dynamic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class SnifferBossEntity extends Sniffer {
    public static final String BOSS_BAR_TITLE = "boss_bar." + SnifferBoss.MOD_ID + ".sniffer_boss";
    private static final String EXECUTION_RESERVATION_TAG = "SnifferBossExecutionReservation";
    private static final EntityDataAccessor<Byte> ATTACK_POSE =
            SynchedEntityData.defineId(SnifferBossEntity.class, EntityDataSerializers.BYTE);
    private static final byte RESTING = 0;
    private static final byte CROUCHING = 1;
    private static final byte SUMMONING = 2;
    private static final byte BRACING = 3;
    private static final byte LUNGING = 4;
    private static final byte HEAD_STRIKING = 5;
    private static final byte CHARGE_CALL = 6;
    private static final byte DEATH_SPIN = 7;
    private static final byte RAM_BRACING = 8;
    private static final byte SNIFF_EVENT = 70;
    private static final TargetingConditions ATTACK_TARGET = TargetingConditions.forCombat().range(24.0D);
    private static final TargetingConditions PHANTOM_PURSUIT_TARGET = ATTACK_TARGET.copy().ignoreLineOfSight();
    private static final TargetingConditions EXECUTION_TARGET = ATTACK_TARGET.copy().range(16.0D)
            .selector(target -> target.getHealth() <= 1.0F && target.onGround() && !target.isPassenger());
    private static final Attack[] BOSS_ATTACKS = {
            Attack.THROW, Attack.AIR_SHADES, Attack.RAM, Attack.SUMMON, Attack.DARK_AMBUSH
    };
    private static final Attack[] PHANTOM_ATTACKS = {Attack.THROW, Attack.RAM};
    private static final int THROW_INTERVAL = 10;
    private static final int PHANTOM_THROW_COOLDOWN = 12;
    private static final int PERSONAL_THROW_COOLDOWN = 28;
    private static final int NO_MELEE_TIMEOUT = 120;
    private static final int PHANTOM_THROW_LEASE = THROW_INTERVAL + 4;
    private static final int PHANTOM_LIFETIME = 900;
    private static final int GROUND_SUMMON_COOLDOWN = 240;
    private static final int SUMMON_PAUSE_TICKS = 200;
    private static final int FIRST_GROUP_CHARGE_DELAY = 120;
    private static final int GROUP_CHARGE_COOLDOWN = 240;
    private static final int PHANTOM_RAM_COOLDOWN = 120;
    private static final int PHANTOM_PURSUIT_BEFORE_SPECIAL = 35;
    private static final double PHANTOM_MELEE_PRIORITY_RANGE = 5.0D;
    private static final TargetingConditions PHANTOM_NEAR_TARGET =
            ATTACK_TARGET.copy().range(PHANTOM_MELEE_PRIORITY_RANGE);
    private static final int HEAD_STRIKE_WINDUP = 4;
    private static final int HEAD_STRIKE_IMPACT = 7;
    private static final int HEAD_STRIKE_RETRACT = 10;
    private static final int HEAD_STRIKE_COOLDOWN = 28;
    static final double HEAD_STRIKE_REACH = 2.8D;
    static final double HEAD_STRIKE_HEIGHT = 1.1D;
    private static final int RAM_WINDUP = 10;
    private static final int RAM_END = 21;
    private static final double RAM_SPEED = 0.85D;
    private static final int AMBUSH_DARKNESS_TICKS = 100;
    private static final int AMBUSH_LAUNCH_TICK = 36;
    private static final int AMBUSH_ANGLES = 12;
    private static final double[] AMBUSH_DISTANCES = {8.0D, 6.0D, 4.5D};
    private static final int[] AMBUSH_LANES = {0, -1, 1};

    private enum Attack {
        HEAD_STRIKE(13), THROW(53), AIR_SHADES(39), RAM(28), SUMMON(47), DARK_AMBUSH(59), WARDEN_SUMMON(47);

        private final int duration;

        Attack(int duration) {
            this.duration = duration;
        }
    }

    private record AmbushPlan(UUID target, List<Vec3> origins, Vec3 cue) {
    }

    private record ExecutionPositions(Vec3 boss, Vec3 warden) {
    }

    private record PendingExecution(UUID target, long expiresAt) {
    }

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            createBossBarTitle(), BossEvent.BossBarColor.GREEN, BossEvent.BossBarOverlay.PROGRESS);
    private final Set<UUID> summonedPhantoms = new HashSet<>();
    private final Set<UUID> ramHits = new HashSet<>();
    private long phantomGroupExpiresAt;
    private long nextPhantomThrow;
    private long nextPersonalThrow;
    private long lastPhantomCloseCombat;
    private long throwModeCheckedAt = Long.MIN_VALUE;
    private boolean personalThrows;
    private boolean personalThrowWindup;
    private long nextGroupCharge;
    private long nextPhantomRam;
    private long nextHeadStrike;
    @Nullable
    private UUID phantomThrower;
    private long phantomThrowExpiresAt;
    @Nullable
    private Attack attack;
    @Nullable
    private AmbushPlan ambushPlan;
    private boolean darkAmbushUnlocked;
    private boolean firstWardenSummonComplete;
    @Nullable
    private UUID wardenPhantomId;
    private long wardenMissingSince = -1L;
    @Nullable
    private ExecutionSeal executionSeal;
    @Nullable
    private PendingExecution pendingExecution;
    private long summonLockUntil;
    private long nextGroundSummon;
    private long nextWardenCast;
    private int phantomEpoch;
    private int attackTick;
    private int nextAttackIndex;
    private int recovery;
    private int phantomPursuitTicks;
    private long nextPhantomPathUpdate;
    private Vec3 ramDirection = Vec3.ZERO;
    private float previousCrouch;
    private float crouch;
    private float previousHeadLift;
    private float headLift;
    private float previousThrust;
    private float thrust;

    public SnifferBossEntity(EntityType<? extends Sniffer> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Sniffer.createAttributes().add(Attributes.MAX_HEALTH, 100.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.23D);
    }

    public boolean isPhantom() {
        return false;
    }

    public boolean isFlyingShade() {
        return false;
    }

    @Nullable
    protected SnifferBossEntity getSummoner() {
        return null;
    }

    @Override
    protected Brain<?> makeBrain(Dynamic<?> savedMemory) {
        // Keep Sniffer's memory slots without installing the vanilla activities.
        return brainProvider().makeBrain(savedMemory);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(ATTACK_POSE, RESTING);
    }

    @Override
    protected void customServerAiStep() {
        if (isFlyingShade()) {
            return;
        }
        if (!isPhantom() && getHealth() <= getMaxHealth() * 0.5F) {
            darkAmbushUnlocked = true;
        }
        SnifferBossEntity summoner = isPhantom() ? getSummoner() : this;
        if (summoner == null || !summoner.isAlive()) {
            stopAttack();
            getNavigation().stop();
            return;
        }

        if (!isPhantom() && level() instanceof ServerLevel server) {
            if (executionSeal != null && !executionSeal.isRemoved()) {
                getNavigation().stop();
                stopRamMotion();
                setSpeed(0.0F);
                entityData.set(ATTACK_POSE, SUMMONING);
                return;
            }
            if (beginPendingExecution(server)) {
                return;
            }
            long now = server.getGameTime();
            if (attack != Attack.WARDEN_SUMMON && darkAmbushUnlocked && wardenPhantomId == null
                    && now >= summonLockUntil && now >= nextWardenCast && onGround() && !isPassenger()) {
                stopAttack();
                startAttack(Attack.WARDEN_SUMMON);
            }
            if (attack == Attack.WARDEN_SUMMON) {
                tickWardenSummon(server);
                advanceAttack();
                return;
            }
            if (canExecuteNow() && now >= summonLockUntil && tickCount % 5 == 0 && tryStartExecution(server)) {
                return;
            }
        }

        if (attack == Attack.RAM && attackTick >= RAM_WINDUP) {
            tickRam(null);
            advanceAttack();
            return;
        }
        if (attack == Attack.DARK_AMBUSH) {
            tickDarkAmbush();
            advanceAttack();
            return;
        }

        Player target = findAttackTarget();
        if (target == null || isPassenger()) {
            stopAttack();
            Player pursuitTarget = isPhantom() && !isPassenger()
                    ? level().getNearestPlayer(PHANTOM_PURSUIT_TARGET, this)
                    : null;
            if (pursuitTarget != null) {
                recovery = Math.max(0, recovery - 1);
                walkTowardPlayer(pursuitTarget);
            } else {
                phantomPursuitTicks = 0;
                getNavigation().stop();
            }
            return;
        }

        boolean preferPhantomMelee = isPhantom()
                && distanceToSqr(target) < PHANTOM_MELEE_PRIORITY_RANGE * PHANTOM_MELEE_PRIORITY_RANGE;
        if (preferPhantomMelee && (attack == Attack.THROW || attack == Attack.RAM)) {
            // The committed part of a ram is handled above, so only a windup can be interrupted.
            stopAttack();
        }
        if (canStartHeadStrike(target)) {
            stopAttack();
            startAttack(Attack.HEAD_STRIKE);
            nextHeadStrike = level().getGameTime() + HEAD_STRIKE_COOLDOWN;
        }

        if (attack == null) {
            if (recovery > 0) {
                recovery--;
            } else if (onGround() && !isInWater()
                    && (!isPhantom() || (!preferPhantomMelee && phantomPursuitTicks >= PHANTOM_PURSUIT_BEFORE_SPECIAL))) {
                startNextAttack(target, summoner);
            }
            if (attack == null) {
                if (isPhantom()) {
                    if (isInHeadStrikeRange(target)) {
                        phantomPursuitTicks = 0;
                        getNavigation().stop();
                        setSpeed(0.0F);
                        face(target.position().subtract(position()));
                    } else {
                        walkTowardPlayer(target);
                    }
                } else if (tickCount % 10 == 0 && distanceToSqr(target) > 9.0D) {
                    getNavigation().moveTo(target, 1.15D);
                }
                return;
            }
        }

        face(target.position().subtract(position()));
        switch (attack) {
            case HEAD_STRIKE -> tickHeadStrike(target);
            case THROW -> tickThrow(target, summoner);
            case AIR_SHADES -> tickAirShades(target);
            case DARK_AMBUSH -> tickDarkAmbush();
            case RAM -> tickRam(target);
            case SUMMON -> tickSummon();
            case WARDEN_SUMMON -> throw new IllegalStateException("Warden summons use the second-phase tick");
        }
        advanceAttack();
    }

    private boolean canStartHeadStrike(Player target) {
        return (attack == null || attack == Attack.THROW)
                && level().getGameTime() >= nextHeadStrike && onGround() && !isInWater()
                && isInHeadStrikeRange(target);
    }

    private boolean isInHeadStrikeRange(Player target) {
        return target.position().subtract(position()).horizontalDistanceSqr() <= HEAD_STRIKE_REACH * HEAD_STRIKE_REACH
                && Math.abs(target.getY() - getY()) <= HEAD_STRIKE_HEIGHT;
    }

    private void walkTowardPlayer(Player target) {
        phantomPursuitTicks = Math.min(phantomPursuitTicks + 1, PHANTOM_PURSUIT_BEFORE_SPECIAL);
        long now = level().getGameTime();
        if (now >= nextPhantomPathUpdate) {
            nextPhantomPathUpdate = now + (getNavigation().isDone() ? 5L : 10L);
            if (!(this instanceof SnifferPhantom phantom) || !phantom.followFlankPath(target)) {
                getNavigation().moveTo(target, 1.15D);
            }
        }
    }

    private void tickHeadStrike(Player target) {
        stopRamMotion();
        setSpeed(0.0F);
        if (attackTick < HEAD_STRIKE_WINDUP) {
            entityData.set(ATTACK_POSE, BRACING);
        } else if (attackTick < HEAD_STRIKE_RETRACT) {
            entityData.set(ATTACK_POSE, HEAD_STRIKING);
        } else {
            entityData.set(ATTACK_POSE, RESTING);
        }
        if (attackTick != HEAD_STRIKE_IMPACT || !hasLineOfSight(target)) {
            return;
        }

        Vec3 direction = Vec3.directionFromRotation(0.0F, getYRot());
        Vec3 headBase = position().add(0.0D, getBbHeight() * 0.52D, 0.0D);
        Vec3 headTip = headBase.add(direction.scale(HEAD_STRIKE_REACH));
        AABB targetBounds = target.getBoundingBox().inflate(0.22D);
        if ((targetBounds.contains(headBase) || targetBounds.clip(headBase, headTip).isPresent())
                && target.hurt(damageSources().mobAttack(this), isPhantom() ? 6.0F : 8.0F)) {
            target.knockback(0.35D, -direction.x, -direction.z);
            recordPhantomMeleeHit();
        }
    }

    private void startNextAttack(Player target, SnifferBossEntity summoner) {
        Attack[] rotation = isPhantom() ? PHANTOM_ATTACKS : BOSS_ATTACKS;
        long now = level().getGameTime();
        boolean canSummon = now >= summonLockUntil;
        for (int offset = 0; offset < rotation.length; offset++) {
            int index = (nextAttackIndex + offset) % rotation.length;
            Attack candidate = rotation[index];
            AmbushPlan plannedAmbush = candidate == Attack.DARK_AMBUSH && darkAmbushUnlocked && canSummon
                    ? planDarkAmbush(target)
                    : null;
            boolean available = switch (candidate) {
                case HEAD_STRIKE, WARDEN_SUMMON -> false; // Chosen before the regular rotation.
                case THROW -> !isPhantom() || preparePhantomThrow(summoner);
                case AIR_SHADES -> canSummon;
                case DARK_AMBUSH -> plannedAmbush != null;
                case RAM -> distanceToSqr(target) <= 11.5D * 11.5D
                        && (!isPhantom() || level().getGameTime() >= nextPhantomRam);
                case SUMMON -> canSummon && now >= nextGroundSummon && summonedPhantoms.isEmpty();
            };
            if (available) {
                nextAttackIndex = (index + 1) % rotation.length;
                startAttack(candidate);
                ambushPlan = plannedAmbush;
                return;
            }
        }
    }

    private void startAttack(Attack next) {
        attack = next;
        attackTick = 0;
        phantomPursuitTicks = 0;
        nextPhantomPathUpdate = 0L;
        getNavigation().stop();
        if (isPhantom() && next == Attack.RAM) {
            startPhantomRamCooldown(level().getGameTime());
        }
    }

    protected final void startPhantomRamCooldown(long startsAt) {
        nextPhantomRam = Math.max(nextPhantomRam, startsAt + PHANTOM_RAM_COOLDOWN);
    }

    private void advanceAttack() {
        if (attack != null && ++attackTick >= attack.duration) {
            if (attack == Attack.WARDEN_SUMMON && wardenPhantomId != null) {
                firstWardenSummonComplete = true;
            }
            int cooldown = attack == Attack.HEAD_STRIKE ? 7 : isPhantom() ? 18 : 24;
            stopAttack();
            recovery = cooldown;
        }
    }

    protected final void stopAttack() {
        if (attack == Attack.RAM && entityData.get(ATTACK_POSE) == LUNGING) {
            stopRamMotion();
        }
        if (attack == Attack.THROW && isPhantom()) {
            SnifferBossEntity summoner = getSummoner();
            if (summoner != null) {
                summoner.releasePhantomThrow(getUUID());
            }
        }
        attack = null;
        ambushPlan = null;
        attackTick = 0;
        entityData.set(ATTACK_POSE, RESTING);
    }

    @Nullable
    protected final Player findAttackTarget() {
        return level().getNearestPlayer(ATTACK_TARGET, this);
    }

    private void face(Vec3 direction) {
        if (direction.horizontalDistanceSqr() > 1.0E-4D) {
            setFacing(Mth.approachDegrees(getYRot(), bearingOf(direction), 25.0F));
        }
    }

    private static float bearingOf(Vec3 direction) {
        return (float) (Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG);
    }

    private void setFacing(float yaw) {
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    private void tickThrow(Player target, SnifferBossEntity summoner) {
        long now = level().getGameTime();
        if (isPhantom() && (personalThrowWindup != summoner.usesPersonalThrows()
                || (!personalThrowWindup && !summoner.hasPhantomThrow(getUUID(), now)))) {
            stopAttack();
            return;
        }

        entityData.set(ATTACK_POSE, CROUCHING);
        if (attackTick == 4 || (!isPhantom() && attackTick == 24)) {
            playSound(SoundEvents.SNIFFER_SNIFFING, 1.0F, 1.0F);
            level().broadcastEntityEvent(this, SNIFF_EVENT);
        }
        if (attackTick > 0 && attackTick % THROW_INTERVAL == 0) {
            if (!isPhantom()) {
                throwBlock(target);
            } else if (now >= (personalThrowWindup ? nextPersonalThrow : summoner.nextPhantomThrow)) {
                throwBlock(target);
                summoner.nextPhantomThrow = now + PHANTOM_THROW_COOLDOWN;
                nextPersonalThrow = now + PERSONAL_THROW_COOLDOWN;
                stopAttack();
                recovery = 14;
            }
        }
    }

    private boolean preparePhantomThrow(SnifferBossEntity summoner) {
        personalThrowWindup = summoner.usesPersonalThrows();
        if (personalThrowWindup) {
            return level().getGameTime() + THROW_INTERVAL >= nextPersonalThrow;
        }
        return summoner.reservePhantomThrow(getUUID());
    }

    private boolean usesPersonalThrows() {
        if (!(level() instanceof ServerLevel server)) {
            return false;
        }
        long now = server.getGameTime();
        if (throwModeCheckedAt != now) {
            throwModeCheckedAt = now;
            for (UUID id : summonedPhantoms) {
                if (server.getEntity(id) instanceof SnifferPhantom phantom && phantom.isAvailableForCombat()
                        && server.getNearestPlayer(PHANTOM_NEAR_TARGET, phantom) != null) {
                    lastPhantomCloseCombat = now;
                    break;
                }
            }
            boolean newMode = now - lastPhantomCloseCombat >= NO_MELEE_TIMEOUT;
            if (newMode != personalThrows) {
                phantomThrower = null;
                phantomThrowExpiresAt = 0L;
                personalThrows = newMode;
            }
        }
        return personalThrows;
    }

    private void recordPhantomMeleeHit() {
        if (isPhantom()) {
            SnifferBossEntity summoner = getSummoner();
            if (summoner != null) {
                summoner.lastPhantomCloseCombat = level().getGameTime();
                summoner.throwModeCheckedAt = Long.MIN_VALUE;
            }
        }
    }

    private boolean reservePhantomThrow(UUID phantom) {
        long now = level().getGameTime();
        if (now < phantomThrowExpiresAt || now + THROW_INTERVAL < nextPhantomThrow) {
            return false;
        }
        phantomThrower = phantom;
        // If the thrower unloads before firing, the next phantom can still take a turn.
        phantomThrowExpiresAt = now + PHANTOM_THROW_LEASE;
        return true;
    }

    private boolean hasPhantomThrow(UUID phantom, long now) {
        return phantom.equals(phantomThrower) && now < phantomThrowExpiresAt;
    }

    private void releasePhantomThrow(UUID phantom) {
        if (phantom.equals(phantomThrower)) {
            phantomThrower = null;
            phantomThrowExpiresAt = 0L;
        }
    }

    private void throwBlock(Player target) {
        SnifferThrownBlock block = new SnifferThrownBlock(SnifferBoss.SNIFFER_THROWN_BLOCK.get(), level());
        Vec3 towardTarget = target.position().subtract(position());
        Vec3 groundDirection = new Vec3(towardTarget.x, 0.0D, towardTarget.z);
        double forwardOffset = Math.min(getBbWidth() * 0.42D, groundDirection.length() * 0.55D);
        Vec3 origin = position().add(groundDirection.normalize().scale(forwardOffset))
                .add(0.0D, getBbHeight() * 0.48D, 0.0D);
        block.setOwner(this);
        block.setPos(origin.x, origin.y, origin.z);
        block.launchAt(target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D));
        level().addFreshEntity(block);
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (!isPhantom() && executionSeal != null && !executionSeal.isRemoved()) {
            return false;
        }
        SnifferBossEntity summoner = isPhantom() ? getSummoner() : null;
        if (summoner != null && summoner.usesPersonalThrows()
                && source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)) {
            return false;
        }
        return super.hurt(source, amount);
    }

    private void tickAirShades(Player target) {
        entityData.set(ATTACK_POSE, SUMMONING);
        if (attackTick == 5) {
            purr(0.80F);
        }
        if (attackTick == 21) {
            Vec3 forward = Vec3.directionFromRotation(0.0F, getYRot());
            Vec3 side = new Vec3(forward.z, 0.0D, -forward.x);
            for (int i = -1; i <= 1; i++) {
                Vec3 origin = position().add(side.scale(i * 2.1D)).add(0.0D, i == 0 ? 3.3D : 2.6D, 0.0D);
                spawnAirShade(origin, target.getBoundingBox().getCenter());
            }
        }
    }

    @Nullable
    private AmbushPlan planDarkAmbush(Player target) {
        Vec3 aim = target.getBoundingBox().getCenter();
        EntityDimensions shadeSize = SnifferBoss.SNIFFER_PHANTOM.get().getDimensions();
        float firstAngle = random.nextFloat() * Mth.TWO_PI;
        List<Vec3> bestOrigins = List.of();
        for (double distance : AMBUSH_DISTANCES) {
            for (int i = 0; i < AMBUSH_ANGLES; i++) {
                float angle = firstAngle + i * Mth.TWO_PI / AMBUSH_ANGLES;
                Vec3 radial = new Vec3(Mth.sin(angle), 0.0D, Mth.cos(angle));
                Vec3 side = new Vec3(radial.z, 0.0D, -radial.x);
                Vec3 middle = target.position().add(radial.scale(distance));
                List<Vec3> origins = new ArrayList<>(AMBUSH_LANES.length);
                for (int lane : AMBUSH_LANES) {
                    Vec3 origin = middle.add(side.scale(lane * 1.95D)).add(0.0D, lane == 0 ? 2.9D : 2.45D, 0.0D);
                    BlockPos pos = BlockPos.containing(origin);
                    if (!level().hasChunkAt(pos) || !level().getWorldBorder().isWithinBounds(pos)
                            || !level().noCollision(shadeSize.makeBoundingBox(origin))) {
                        continue;
                    }
                    Vec3 flightCenter = origin.add(0.0D, shadeSize.height * 0.48D, 0.0D);
                    if (level().clip(new ClipContext(flightCenter, aim, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS) {
                        origins.add(origin);
                    }
                }
                if (origins.size() > bestOrigins.size()) {
                    bestOrigins = origins;
                    if (origins.size() == AMBUSH_LANES.length) {
                        return new AmbushPlan(target.getUUID(), origins, origins.get(0));
                    }
                }
            }
        }
        return bestOrigins.isEmpty() ? null : new AmbushPlan(target.getUUID(), bestOrigins, bestOrigins.get(0));
    }

    private void tickDarkAmbush() {
        AmbushPlan plan = ambushPlan;
        Player target = plan == null ? null : level().getPlayerByUUID(plan.target());
        if (plan == null || target == null || !target.canBeSeenAsEnemy()) {
            stopAttack();
            return;
        }
        entityData.set(ATTACK_POSE, attackTick < AMBUSH_LAUNCH_TICK ? SUMMONING : RESTING);
        if (attackTick == 0) {
            clearSnifferPhantoms();
            clearWardenPhantom();
            summonLockUntil = Math.max(summonLockUntil,
                    level().getGameTime() + AMBUSH_LAUNCH_TICK + SUMMON_PAUSE_TICKS);
            target.addEffect(new MobEffectInstance(MobEffects.DARKNESS, AMBUSH_DARKNESS_TICKS, 0,
                    false, false, true), this);
        } else if (attackTick == 12) {
            playAmbushCue(plan.cue(), SoundEvents.SNIFFER_HAPPY, 0.73F);
        } else if (attackTick == 26) {
            playAmbushCue(plan.cue(), SoundEvents.SNIFFER_SCENTING, 0.92F);
        } else if (attackTick == AMBUSH_LAUNCH_TICK) {
            summonLockUntil = Math.max(summonLockUntil, level().getGameTime() + SUMMON_PAUSE_TICKS);
            playAmbushCue(plan.cue(), SoundEvents.SNIFFER_SNIFFING, 1.05F);
            // Keep the warned-about origin fixed even if the target moves during the windup.
            Vec3 aim = target.getBoundingBox().getCenter();
            for (Vec3 origin : plan.origins()) {
                spawnAirShade(origin, aim);
            }
        }
    }

    private void playAmbushCue(Vec3 origin, SoundEvent sound, float pitch) {
        level().playSound(null, origin.x, origin.y + 0.7D, origin.z, sound, SoundSource.HOSTILE, 1.55F, pitch);
    }

    private void spawnAirShade(Vec3 origin, Vec3 aim) {
        SnifferPhantom shade = new SnifferPhantom(SnifferBoss.SNIFFER_PHANTOM.get(), level());
        shade.setPos(origin.x, origin.y, origin.z);
        if (level().noCollision(shade)) {
            shade.beginFlight(this, aim);
            level().addFreshEntity(shade);
        }
    }

    void releaseExecutionShades(Vec3 aim, int flightTicks, long impactAt) {
        Vec3 forward = Vec3.directionFromRotation(0.0F, getYRot());
        Vec3 side = new Vec3(forward.z, 0.0D, -forward.x);
        for (int i = -1; i <= 1; i++) {
            Vec3 origin = position().add(side.scale(i * 1.65D)).add(0.0D, i == 0 ? 2.9D : 2.45D, 0.0D);
            SnifferPhantom shade = new SnifferPhantom(SnifferBoss.SNIFFER_PHANTOM.get(), level());
            shade.setPos(origin.x, origin.y, origin.z);
            shade.beginExecutionFlight(this, aim, flightTicks, impactAt);
            level().addFreshEntity(shade);
        }
    }

    private void tickRam(@Nullable Player target) {
        if (attackTick < RAM_WINDUP) {
            entityData.set(ATTACK_POSE, RAM_BRACING);
            if (attackTick == RAM_WINDUP - 1 && target != null) {
                aimRamAt(target.position());
            }
        } else if (attackTick < RAM_END && (attackTick == RAM_WINDUP || !horizontalCollision)) {
            driveRam(10.0F);
        } else {
            if (entityData.get(ATTACK_POSE) == LUNGING) {
                stopRamMotion();
            }
            entityData.set(ATTACK_POSE, RESTING);
            attackTick = Math.max(attackTick, RAM_END);
        }
    }

    protected final void aimRamAt(Vec3 target) {
        ramHits.clear();
        Vec3 offset = target.subtract(position());
        ramDirection = new Vec3(offset.x, 0.0D, offset.z).normalize();
        if (ramDirection.lengthSqr() < 1.0E-4D) {
            ramDirection = Vec3.directionFromRotation(0.0F, getYRot());
        }
    }

    protected final boolean driveRam(float damage) {
        entityData.set(ATTACK_POSE, LUNGING);
        setFacing(bearingOf(ramDirection));
        setDeltaMovement(ramDirection.x * RAM_SPEED, getDeltaMovement().y, ramDirection.z * RAM_SPEED);
        Vec3 head = position().add(ramDirection.scale(getBbWidth() * 0.55D)).add(0.0D, getBbHeight() * 0.52D, 0.0D);
        AABB strike = new AABB(head, head).inflate(0.78D, 0.7D, 0.78D)
                .expandTowards(ramDirection.scale(RAM_SPEED));
        boolean contactedPlayer = false;
        for (Player player : level().getEntitiesOfClass(Player.class, strike, Player::canBeSeenAsEnemy)) {
            Vec3 offset = player.position().subtract(position());
            if (offset.dot(ramDirection) >= 0.0D && hasLineOfSight(player) && ramHits.add(player.getUUID())) {
                contactedPlayer = true;
                if (damage > 0.0F && player.hurt(damageSources().mobAttack(this), damage)) {
                    player.knockback(0.75D, -ramDirection.x, -ramDirection.z);
                    recordPhantomMeleeHit();
                }
            }
        }
        return contactedPlayer;
    }

    private void stopRamMotion() {
        setDeltaMovement(0.0D, getDeltaMovement().y, 0.0D);
    }

    protected final void telegraphPhantomCharge(@Nullable Vec3 target, boolean playPurr) {
        getNavigation().stop();
        stopRamMotion();
        setSpeed(0.0F);
        entityData.set(ATTACK_POSE, CHARGE_CALL);
        if (target != null) {
            face(target.subtract(position()));
        }
        if (playPurr) {
            purr(0.8F);
        }
    }

    protected final void spinBeforeDeathCharge(float degreesPerTick, boolean playPurr) {
        getNavigation().stop();
        stopRamMotion();
        setSpeed(0.0F);
        entityData.set(ATTACK_POSE, DEATH_SPIN);
        setFacing(Mth.wrapDegrees(getYRot() + degreesPerTick));
        if (playPurr) {
            purr(0.7F);
        }
    }

    protected final void finishPhantomCharge(int recoveryTicks) {
        stopRamMotion();
        entityData.set(ATTACK_POSE, RESTING);
        recovery = recoveryTicks;
    }

    private void tickSummonGesture() {
        getNavigation().stop();
        stopRamMotion();
        setSpeed(0.0F);
        entityData.set(ATTACK_POSE, SUMMONING);
        if (attackTick == 4 || attackTick == 13 || attackTick == 22) {
            purr(0.76F + attackTick * 0.01F);
        }
    }

    private void tickSummon() {
        tickSummonGesture();
        if (attackTick == 33 && summonedPhantoms.isEmpty()) {
            long now = level().getGameTime();
            nextGroundSummon = now + GROUND_SUMMON_COOLDOWN;
            phantomGroupExpiresAt = now + PHANTOM_LIFETIME;
            nextGroupCharge = now + FIRST_GROUP_CHARGE_DELAY;
            lastPhantomCloseCombat = now;
            throwModeCheckedAt = Long.MIN_VALUE;
            for (int i = 0; i < 4; i++) {
                SnifferPhantom phantom = new SnifferPhantom(SnifferBoss.SNIFFER_PHANTOM.get(), level());
                float flankBearing = getYRot() + 45.0F + i * 90.0F;
                Vec3 origin = findSummonPosition(phantom, flankBearing);
                phantom.moveTo(origin.x, origin.y, origin.z, getYRot(), 0.0F);
                phantom.bindTo(this, phantomGroupExpiresAt);
                phantom.setFlankBearing(flankBearing);
                if (level().addFreshEntity(phantom)) {
                    summonedPhantoms.add(phantom.getUUID());
                }
            }
        }
    }

    private void tickWardenSummon(ServerLevel server) {
        tickSummonGesture();
        if (attackTick != 33) {
            return;
        }
        WardenPhantom warden = new WardenPhantom(SnifferBoss.WARDEN_PHANTOM.get(), server);
        for (int i = 0; i < 12; i++) {
            double radius = i < 6 ? 3.55D : 6.1D;
            float bearing = getYRot() + 30.0F + (i % 6) * 60.0F;
            Vec3 destination = position().add(Vec3.directionFromRotation(0.0F, bearing).scale(radius));
            Vec3 ground = findStagePosition(warden, destination);
            if (ground != null) {
                warden.moveTo(ground.x, ground.y, ground.z, getYRot(), 0.0F);
                warden.bindTo(this);
                if (server.addFreshEntity(warden)) {
                    wardenPhantomId = warden.getUUID();
                    nextGroundSummon = server.getGameTime() + GROUND_SUMMON_COOLDOWN;
                    server.broadcastEntityEvent(warden, (byte) 61);
                    return;
                }
                break;
            }
        }
        nextWardenCast = server.getGameTime() + 50L;
    }

    public float limitBossDamage(float damage) {
        float limited = Math.min(damage, 5.0F);
        if (!firstWardenSummonComplete) {
            limited = Math.min(limited, Math.max(0.0F, getHealth() - getMaxHealth() * 0.5F));
        }
        return limited;
    }

    boolean canExecuteNow() {
        return firstWardenSummonComplete && isAlive() && !isRemoved() && !isNoAi()
                && getHealth() <= getMaxHealth() * 0.5F;
    }

    public boolean queueLethalExecution(ServerPlayer victim) {
        if (!(level() instanceof ServerLevel server) || victim.level() != server || !victim.canBeSeenAsEnemy()
                || victim.isPassenger() || !canExecuteNow() || executionSeal != null
                || server.getGameTime() < summonLockUntil || distanceToSqr(victim) > 24.0D * 24.0D) {
            return false;
        }
        if (pendingExecution != null) {
            return victim.getUUID().equals(pendingExecution.target()) && server.getGameTime() <= pendingExecution.expiresAt();
        }
        WardenPhantom warden = executionWarden(server);
        if (warden == null || findExecutionPositions(warden, victim.position()) == null) {
            return false;
        }
        // Commit after the damage event so the player is already at half a heart when mounted.
        pendingExecution = new PendingExecution(victim.getUUID(), server.getGameTime() + 5L);
        victim.getPersistentData().putUUID(EXECUTION_RESERVATION_TAG, getUUID());
        return true;
    }

    public static boolean isAwaitingExecution(ServerPlayer victim) {
        CompoundTag data = victim.getPersistentData();
        if (!data.hasUUID(EXECUTION_RESERVATION_TAG)) {
            return false;
        }
        ServerLevel server = victim.serverLevel();
        if (server.getEntity(data.getUUID(EXECUTION_RESERVATION_TAG)) instanceof SnifferBossEntity boss
                && boss.canExecuteNow() && boss.pendingExecution != null
                && victim.getUUID().equals(boss.pendingExecution.target())
                && server.getGameTime() <= boss.pendingExecution.expiresAt()) {
            return true;
        }
        data.remove(EXECUTION_RESERVATION_TAG);
        return false;
    }

    private boolean beginPendingExecution(ServerLevel server) {
        PendingExecution pending = pendingExecution;
        if (pending == null) {
            return false;
        }
        pendingExecution = null;
        if (!(server.getPlayerByUUID(pending.target()) instanceof ServerPlayer victim)) {
            return false;
        }
        CompoundTag data = victim.getPersistentData();
        if (data.hasUUID(EXECUTION_RESERVATION_TAG) && getUUID().equals(data.getUUID(EXECUTION_RESERVATION_TAG))) {
            data.remove(EXECUTION_RESERVATION_TAG);
        }
        if (server.getGameTime() > pending.expiresAt() || !canExecuteNow() || server.getGameTime() < summonLockUntil
                || !victim.canBeSeenAsEnemy() || victim.isPassenger() || victim.getHealth() > 1.0F) {
            return false;
        }
        WardenPhantom warden = executionWarden(server);
        return warden != null && startExecution(server, warden, victim);
    }

    private boolean tryStartExecution(ServerLevel server) {
        if (!(server.getNearestPlayer(EXECUTION_TARGET, this) instanceof ServerPlayer victim)) {
            return false;
        }
        WardenPhantom warden = executionWarden(server);
        return warden != null && startExecution(server, warden, victim);
    }

    @Nullable
    private WardenPhantom executionWarden(ServerLevel server) {
        return wardenPhantomId != null && server.getEntity(wardenPhantomId) instanceof WardenPhantom warden
                && warden.isAlive() ? warden : null;
    }

    private boolean startExecution(ServerLevel server, WardenPhantom warden, ServerPlayer victim) {
        ExecutionPositions positions = findExecutionPositions(warden, victim.position());
        if (positions == null) {
            return false;
        }
        ExecutionSeal seal = new ExecutionSeal(SnifferBoss.EXECUTION_SEAL.get(), server);
        if (!seal.begin(this, warden, victim)) {
            return false;
        }
        stopAttack();
        clearSnifferPhantoms();
        executionSeal = seal;
        summonLockUntil = Math.max(summonLockUntil, server.getGameTime() + ExecutionSeal.IMPACT_TICK + SUMMON_PAUSE_TICKS);
        Vec3 position = positions.boss();
        float yaw = bearingOf(victim.position().subtract(position));
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        moveTo(position.x, position.y, position.z, yaw, 0.0F);
        setFacing(yaw);
        warden.stageForExecution(positions.warden(), victim.position());
        return true;
    }

    @Nullable
    private ExecutionPositions findExecutionPositions(WardenPhantom warden, Vec3 center) {
        float original = bearingOf(position().subtract(center));
        for (int i = 0; i < 16; i++) {
            double distance = i < 8 ? 6.5D : 5.5D;
            Vec3 offset = Vec3.directionFromRotation(0.0F, original + i * 45.0F).scale(distance);
            Vec3 bossSide = findStagePosition(this, center.add(offset));
            Vec3 wardenSide = findStagePosition(warden, center.subtract(offset));
            if (bossSide != null && wardenSide != null) {
                return new ExecutionPositions(bossSide, wardenSide);
            }
        }
        return null;
    }

    @Nullable
    private Vec3 findStagePosition(LivingEntity actor, Vec3 near) {
        int[] heightOffsets = {0, 1, -1, 2, -2};
        for (int offset : heightOffsets) {
            BlockPos feet = BlockPos.containing(near.x, near.y + offset, near.z);
            BlockPos floor = feet.below();
            Vec3 candidate = new Vec3(near.x, feet.getY(), near.z);
            if (level().getBlockState(floor).isFaceSturdy(level(), floor, Direction.UP)
                    && level().noCollision(actor, actor.getType().getDimensions().makeBoundingBox(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    void onWardenPhantomRemoved(UUID id) {
        if (id.equals(wardenPhantomId)) {
            wardenPhantomId = null;
            wardenMissingSince = -1L;
        }
    }

    boolean ownsWardenPhantom(UUID id) {
        return id.equals(wardenPhantomId);
    }

    private void clearWardenPhantom() {
        if (wardenPhantomId != null && level() instanceof ServerLevel server
                && server.getEntity(wardenPhantomId) instanceof WardenPhantom warden) {
            warden.discard();
        }
        wardenPhantomId = null;
        wardenMissingSince = -1L;
    }

    private void recoverMissingWarden(ServerLevel server) {
        if (wardenPhantomId == null || server.getEntity(wardenPhantomId) instanceof WardenPhantom) {
            wardenMissingSince = -1L;
        } else if (wardenMissingSince < 0L) {
            wardenMissingSince = server.getGameTime();
        } else if (server.getGameTime() - wardenMissingSince >= 100L) {
            // Old saves can retain the UUID of a phantom that already dug away.
            wardenPhantomId = null;
            wardenMissingSince = -1L;
        }
    }

    void onExecutionSealRemoved(ExecutionSeal seal) {
        if (executionSeal == seal) {
            executionSeal = null;
            clearSnifferPhantoms();
            entityData.set(ATTACK_POSE, RESTING);
            summonLockUntil = Math.max(summonLockUntil, level().getGameTime() + SUMMON_PAUSE_TICKS);
        }
    }

    int phantomEpoch() {
        return phantomEpoch;
    }

    private void clearSnifferPhantoms() {
        if (level() instanceof ServerLevel server) {
            phantomEpoch++;
            List<SnifferPhantom> toClear = new ArrayList<>();
            for (Entity entity : server.getAllEntities()) {
                if (entity instanceof SnifferPhantom phantom && phantom.belongsTo(this)) {
                    toClear.add(phantom);
                }
            }
            toClear.forEach(Entity::discard);
            summonedPhantoms.clear();
            phantomThrower = null;
            phantomThrowExpiresAt = 0L;
        }
    }

    private void scheduleGroupCharge(ServerLevel server) {
        long now = server.getGameTime();
        if (summonedPhantoms.size() < 2 || now < nextGroupCharge || !isAlive() || isNoAi()) {
            return;
        }
        // Retry at a modest interval when targets or group members are out of reach.
        nextGroupCharge = now + 10L;
        Player target = findAttackTarget();
        if (target == null) {
            return;
        }
        List<SnifferPhantom> group = new ArrayList<>(summonedPhantoms.size());
        for (UUID id : summonedPhantoms) {
            if (server.getEntity(id) instanceof SnifferPhantom phantom && phantom.canJoinGroupCharge()) {
                group.add(phantom);
            }
        }
        if (group.size() < 2) {
            return;
        }
        long startAt = now + 2L;
        group.forEach(phantom -> phantom.scheduleGroupCharge(target, startAt));
        nextGroupCharge = now + GROUP_CHARGE_COOLDOWN;
    }

    void holdPhantomGroupUntil(long expiresAt) {
        phantomGroupExpiresAt = Math.max(phantomGroupExpiresAt, expiresAt);
    }

    float flankBearingFor(UUID phantom) {
        int slot = 0;
        for (UUID other : summonedPhantoms) {
            if (other.compareTo(phantom) < 0) {
                slot++;
            }
        }
        return getYRot() + 45.0F + slot * 90.0F;
    }

    private Vec3 findSummonPosition(SnifferPhantom phantom, float angle) {
        Vec3 direction = Vec3.directionFromRotation(0.0F, angle);
        double[] distances = {3.4D, 2.2D, 4.5D};
        int[] heightOffsets = {0, 1, -1, 2, -2};
        for (double distance : distances) {
            Vec3 offset = position().add(direction.scale(distance));
            for (int dy : heightOffsets) {
                BlockPos feet = BlockPos.containing(offset.x, getY() + dy, offset.z);
                BlockPos floor = feet.below();
                Vec3 candidate = new Vec3(offset.x, feet.getY(), offset.z);
                if (level().getBlockState(floor).isFaceSturdy(level(), floor, Direction.UP)
                        && level().noCollision(phantom, phantom.getDimensions(phantom.getPose()).makeBoundingBox(candidate))) {
                    return candidate;
                }
            }
        }
        return position();
    }

    private void purr(float pitch) {
        playSound(SoundEvents.SNIFFER_HAPPY, 1.35F, pitch);
    }

    @Override
    @Nullable
    protected SoundEvent getAmbientSound() {
        return attack == Attack.DARK_AMBUSH ? null : super.getAmbientSound();
    }

    void onPhantomRemoved(UUID phantom) {
        summonedPhantoms.remove(phantom);
        releasePhantomThrow(phantom);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (ATTACK_POSE.equals(key) && level().isClientSide && entityData.get(ATTACK_POSE) != CROUCHING) {
            sniffingAnimationState.stop();
        }
    }

    @Override
    public void handleEntityEvent(byte event) {
        if (event == SNIFF_EVENT) {
            sniffingAnimationState.start(tickCount);
        } else {
            super.handleEntityEvent(event);
        }
    }

    public float getAttackCrouch(float partialTick) {
        return Mth.lerp(partialTick, previousCrouch, crouch);
    }

    public float getAttackHeadLift(float partialTick) {
        return Mth.lerp(partialTick, previousHeadLift, headLift);
    }

    public float getAttackThrust(float partialTick) {
        return Mth.lerp(partialTick, previousThrust, thrust);
    }

    public boolean isSummoning() {
        return entityData.get(ATTACK_POSE) == SUMMONING;
    }

    public boolean isTelegraphingCharge() {
        byte pose = entityData.get(ATTACK_POSE);
        return pose == CHARGE_CALL || pose == RAM_BRACING;
    }

    public boolean isCharging() {
        return entityData.get(ATTACK_POSE) == LUNGING || isFlyingShade();
    }

    public boolean isDeathSpinning() {
        return entityData.get(ATTACK_POSE) == DEATH_SPIN;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        AABB bounds = super.getBoundingBoxForCulling();
        return !isPhantom() || isSummoning() || isTelegraphingCharge() || isCharging() || isDeathSpinning()
                ? bounds.inflate(4.2D, 1.0D, 4.2D) : bounds;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            byte pose = isAlive() ? entityData.get(ATTACK_POSE) : RESTING;
            previousCrouch = crouch;
            previousHeadLift = headLift;
            previousThrust = thrust;
            crouch = Mth.approach(crouch, pose == CROUCHING ? 1.0F : 0.0F, 0.125F);
            float liftTarget = switch (pose) {
                case SUMMONING, CHARGE_CALL -> 1.0F;
                case DEATH_SPIN -> 0.65F;
                case BRACING, RAM_BRACING -> 0.35F;
                default -> 0.0F;
            };
            headLift = Mth.approach(headLift, liftTarget, 0.15F);
            thrust = Mth.approach(thrust, (pose == LUNGING || pose == HEAD_STRIKING) ? 1.0F : 0.0F, 0.33F);
            if (isAlive() && !isInvisible()) {
                if (pose == SUMMONING || pose == DEATH_SPIN) {
                    RitualParticles.orbit(level(), position(), random, tickCount, pose == DEATH_SPIN ? 0.85D : 1.25D);
                } else if (pose == LUNGING || isFlyingShade()) {
                    RitualParticles.trail(level(), position(), getYRot(), random, tickCount);
                } else if (!isPhantom() && tickCount % 6 == 0) {
                    RitualParticles.orbit(level(), position(), random, tickCount, 2.35D);
                }
            }
        } else {
            SnifferBossEntity summoner = isPhantom() ? getSummoner() : null;
            if (summoner != null && summoner.usesPersonalThrows() && level() instanceof ServerLevel server) {
                Vec3 center = position().add(0.0D, getBbHeight() * 0.55D, 0.0D);
                server.sendParticles(ParticleTypes.CRIT, center.x, center.y, center.z, 3,
                        getBbWidth() * 0.55D, getBbHeight() * 0.45D, getBbWidth() * 0.55D, 0.015D);
                server.sendParticles(ParticleTypes.ENCHANT, center.x, center.y, center.z, 2,
                        getBbWidth() * 0.4D, getBbHeight() * 0.35D, getBbWidth() * 0.4D, 0.02D);
            }
            if (!isAlive() || isNoAi()) {
                stopAttack();
            }
            if (!isPhantom() && level() instanceof ServerLevel server) {
                recoverMissingWarden(server);
                if (!summonedPhantoms.isEmpty() && level().getGameTime() >= phantomGroupExpiresAt) {
                    summonedPhantoms.clear();
                }
                if (!summonedPhantoms.isEmpty()) {
                    usesPersonalThrows();
                }
                scheduleGroupCharge(server);
                bossEvent.setProgress(getHealth() / getMaxHealth());
            }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (!summonedPhantoms.isEmpty()) {
            ListTag phantoms = new ListTag();
            summonedPhantoms.forEach(uuid -> phantoms.add(NbtUtils.createUUID(uuid)));
            tag.put("SummonedPhantoms", phantoms);
            tag.putLong("PhantomGroupExpiresAt", phantomGroupExpiresAt);
            tag.putLong("NextGroupCharge", nextGroupCharge);
            tag.putLong("LastPhantomCloseCombat", lastPhantomCloseCombat);
        }
        if (nextPhantomThrow > 0L) {
            tag.putLong("NextPhantomThrow", nextPhantomThrow);
        }
        if (nextPhantomRam > 0L) {
            tag.putLong("NextPhantomRam", nextPhantomRam);
        }
        if (nextPersonalThrow > 0L) {
            tag.putLong("NextPersonalThrow", nextPersonalThrow);
        }
        if (darkAmbushUnlocked) {
            tag.putBoolean("DarkAmbushUnlocked", true);
        }
        tag.putBoolean("FirstWardenSummonComplete", firstWardenSummonComplete);
        if (wardenPhantomId != null) {
            tag.putUUID("WardenPhantom", wardenPhantomId);
        }
        tag.putLong("SummonLockUntil", summonLockUntil);
        tag.putLong("NextGroundSummon", nextGroundSummon);
        tag.putInt("PhantomEpoch", phantomEpoch);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        summonedPhantoms.clear();
        for (Tag uuid : tag.getList("SummonedPhantoms", Tag.TAG_INT_ARRAY)) {
            summonedPhantoms.add(NbtUtils.loadUUID(uuid));
        }
        phantomGroupExpiresAt = tag.getLong("PhantomGroupExpiresAt");
        nextGroupCharge = tag.getLong("NextGroupCharge");
        nextPhantomThrow = tag.getLong("NextPhantomThrow");
        nextPhantomRam = tag.getLong("NextPhantomRam");
        nextPersonalThrow = tag.getLong("NextPersonalThrow");
        darkAmbushUnlocked = tag.getBoolean("DarkAmbushUnlocked");
        firstWardenSummonComplete = tag.getBoolean("FirstWardenSummonComplete");
        wardenPhantomId = tag.hasUUID("WardenPhantom") ? tag.getUUID("WardenPhantom") : null;
        // Reloading between the spawn frame and the recovery frame completes the initial transition.
        if (wardenPhantomId != null) {
            firstWardenSummonComplete = true;
        }
        summonLockUntil = tag.getLong("SummonLockUntil");
        nextGroundSummon = tag.getLong("NextGroundSummon");
        phantomEpoch = tag.getInt("PhantomEpoch");
        lastPhantomCloseCombat = tag.contains("LastPhantomCloseCombat", Tag.TAG_LONG)
                ? tag.getLong("LastPhantomCloseCombat") : level().getGameTime();
        throwModeCheckedAt = Long.MIN_VALUE;
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        if (!isPhantom()) {
            bossEvent.setProgress(getHealth() / getMaxHealth());
            bossEvent.addPlayer(player);
        }
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        if (!isPhantom()) {
            bossEvent.removePlayer(player);
        }
    }

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        bossEvent.setName(createBossBarTitle());
    }

    private Component createBossBarTitle() {
        return Component.translatable(BOSS_BAR_TITLE, getDisplayName());
    }
}
