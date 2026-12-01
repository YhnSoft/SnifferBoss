package cn.yhnsoft.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;

public final class SnifferThrownBlock extends Projectile {
    private static final float DAMAGE = 6.0F;
    private static final double GRAVITY = 0.065D;
    private static final int MAX_LIFETIME = 80;

    public SnifferThrownBlock(EntityType<? extends SnifferThrownBlock> type, Level level) {
        super(type, level);
    }

    public BlockState getBlockState() {
        return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    }

    public void launchAt(Vec3 target) {
        Vec3 offset = target.subtract(position());
        double distance = offset.horizontalDistance();
        double spread = Math.min(3.4D, 0.6D + distance * 0.13D);
        double angle = random.nextDouble() * Mth.TWO_PI;
        double radius = spread * Math.sqrt(random.nextDouble());
        Vec3 scatteredOffset = offset.add(Math.cos(angle) * radius, 0.0D, Math.sin(angle) * radius);

        int flightTicks = Mth.clamp(Mth.ceil(16.0D + distance * 0.53D), 16, 28);
        double gravityDrop = GRAVITY * flightTicks * (flightTicks - 1) / 2.0D;
        setDeltaMovement(scatteredOffset.add(0.0D, gravityDrop, 0.0D).scale(1.0D / flightTicks));
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (tickCount >= MAX_LIFETIME) {
                discard();
                return;
            }
            HitResult hit = ProjectileUtil.getHitResultOnMoveVector(this, this::canHitEntity);
            if (hit.getType() != HitResult.Type.MISS && !ForgeEventFactory.onProjectileImpact(this, hit)) {
                onHit(hit);
                return;
            }
        }

        Vec3 velocity = getDeltaMovement();
        setPos(getX() + velocity.x, getY() + velocity.y, getZ() + velocity.z);
        if (!isNoGravity()) {
            setDeltaMovement(velocity.add(0.0D, -GRAVITY, 0.0D));
        }
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        return entity instanceof Player player && player.canBeSeenAsEnemy() && super.canHitEntity(player);
    }

    @Override
    protected void onHit(HitResult hit) {
        if (level().isClientSide) {
            return;
        }
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof Player player) {
            LivingEntity thrower = getOwner() instanceof LivingEntity living ? living : null;
            player.hurt(damageSources().mobProjectile(this, thrower), DAMAGE);
        }
        discard();
    }
}
