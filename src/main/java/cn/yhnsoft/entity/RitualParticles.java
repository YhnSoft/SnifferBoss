package cn.yhnsoft.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class RitualParticles {
    private RitualParticles() {
    }

    static void orbit(Level level, Vec3 center, RandomSource random, int tick, double radius) {
        if (tick % 3 != 0) {
            return;
        }
        float angle = tick * 0.32F + random.nextFloat() * Mth.TWO_PI;
        double x = Mth.sin(angle) * radius;
        double z = Mth.cos(angle) * radius;
        level.addParticle(ParticleTypes.REVERSE_PORTAL, center.x + x, center.y + 0.12D, center.z + z,
                x * 0.06D, 0.08D + random.nextDouble() * 0.05D, z * 0.06D);
        if (tick % 6 == 0) {
            level.addParticle(ParticleTypes.ENCHANT, center.x - x, center.y + 0.28D, center.z - z,
                    x * 0.24D, 0.26D, z * 0.24D);
        }
    }

    static void trail(Level level, Vec3 center, float yaw, RandomSource random, int tick) {
        if (tick % 4 != 0) {
            return;
        }
        Vec3 backward = Vec3.directionFromRotation(0.0F, yaw).scale(-1.25D);
        Vec3 side = new Vec3(backward.z, 0.0D, -backward.x).scale((random.nextDouble() - 0.5D) * 1.3D);
        Vec3 mote = center.add(backward).add(side).add(0.0D, 0.35D + random.nextDouble() * 0.35D, 0.0D);
        level.addParticle(ParticleTypes.REVERSE_PORTAL, mote.x, mote.y, mote.z,
                backward.x * 0.06D, 0.05D, backward.z * 0.06D);
    }
}
