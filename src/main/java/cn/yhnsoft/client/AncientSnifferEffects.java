package cn.yhnsoft.client;

import cn.yhnsoft.entity.ExecutionSeal;
import cn.yhnsoft.entity.SnifferBossEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;

final class AncientSnifferEffects {
    private static final int BASALT = 0x493830;
    private static final int SANDSTONE = 0xB68C58;
    private static final int PALE_SAND = 0xE7CAA0;
    private static final int BRONZE = 0xAA673E;
    private static final int GOLD = 0xE8B46D;
    private static final int JADE = 0x75CFB0;
    private static final int EMBER = 0xE98654;
    private static final int AMETHYST = 0xA78BDB;
    private static final int GATEWAY_GLINT = 0x448D92;
    private static final int VOID_EDGE = 0x15222C;
    private static final int RIFT_SEGMENTS = 24;
    private static final String[][] ENGRAVINGS = {
            {".###.", "#.#.#", "#...#", ".#.#.", "..#.."},
            {"..#..", ".###.", "#.#.#", "..#..", ".###."},
            {"##.##", ".#.#.", ".###.", ".#.#.", "##.##"},
            {"###..", "#..#.", ".###.", ".#..#", "..###"}
    };

    private AncientSnifferEffects() {
    }

    static void render(SnifferBossEntity boss, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        if (!boss.isAlive() || boss.isInvisible()) {
            return;
        }
        if (!boss.isPhantom()) {
            renderBossAura(boss, partialTick, pose, buffers, false, boss.isSummoning() ? 1.0F : 0.0F);
        }
        float time = boss.tickCount + partialTick;
        if (boss.isSummoning()) {
            float radius = 2.08F + 0.20F * Mth.sin(time * 0.18F);
            VertexConsumer gateway = buffers.getBuffer(RenderType.endGateway());
            drawVoidAperture(pose.last().pose(), gateway, time, radius);
            drawGatewayShards(pose.last().pose(), gateway, time, 2.65F);
            VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
            drawVoidFringe(pose.last().pose(), quads, time, radius, JADE);
            drawSeal(pose, quads, time * 0.022F, 3.05F, 0.50F, 16, JADE, false);
            drawSeal(pose, quads, -time * 0.034F, 1.73F, 0.27F, 8, GOLD, false);
            float wave = (time % 20.0F) / 20.0F;
            drawRipple(pose.last().pose(), quads, 1.1F + 2.9F * wave, (int) (155.0F * (1.0F - wave)), PALE_SAND);
            drawTablets(pose, quads, time, 3.52F, JADE);
            drawDust(pose.last().pose(), quads, time, 3.85F, PALE_SAND);
        } else if (boss.isDeathSpinning()) {
            float radius = 1.15F + 0.12F * Mth.sin(time * 0.26F);
            drawVoidAperture(pose.last().pose(), buffers.getBuffer(RenderType.endGateway()), time, radius);
            VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
            drawVoidFringe(pose.last().pose(), quads, time, radius, EMBER);
            drawSeal(pose, quads, time * 0.13F, 1.5F, 0.34F, 8, EMBER, true);
            drawSeal(pose, quads, -time * 0.075F, 2.24F, 0.22F, 12, GOLD, true);
            drawTablets(pose, quads, time * 1.9F, 2.15F, EMBER);
            drawDust(pose.last().pose(), quads, time * 1.6F, 2.65F, EMBER);
        } else if (boss.isTelegraphingCharge() || boss.isCharging()) {
            VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
            int inlay = boss.isPhantom() ? JADE : GOLD;
            float bodyYaw = Mth.rotLerp(partialTick, boss.yBodyRotO, boss.yBodyRot);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
            if (boss.isCharging()) {
                drawChargeWake(pose.last().pose(), quads, time, inlay);
            } else {
                drawSeal(pose, quads, time * 0.05F, 1.42F, 0.22F, 8, inlay, true);
                drawChevrons(pose.last().pose(), quads, time, inlay);
            }
            pose.popPose();
        }
    }

    static void renderBossAura(LivingEntity boss, float partialTick, PoseStack pose, MultiBufferSource buffers,
                               boolean warden, float power) {
        if (!boss.isAlive() || boss.isInvisible()) {
            return;
        }
        float time = boss.tickCount + partialTick;
        float radius = (warden ? 2.20F : 2.42F) + power * 0.33F;
        float crown = boss.getBbHeight() * 0.75F;
        int inlay = warden ? JADE : GOLD;
        int second = warden ? AMETHYST : JADE;

        pose.pushPose();
        pose.translate(0.0D, crown - 0.20F, 0.0D);
        drawGatewayShards(pose.last().pose(), buffers.getBuffer(RenderType.endGateway()), time * 0.80F, radius + 0.35F);
        pose.popPose();

        Matrix4f matrix = pose.last().pose();
        VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
        drawOrbitBand(matrix, quads, time * 0.052F, radius, 0.14F, 0.18F, inlay, second);
        drawOrbitBand(matrix, quads, -time * 0.061F, radius * 0.83F, 0.11F, crown, second, inlay);
        for (int i = 0; i < 8; i++) {
            float angle = i * Mth.TWO_PI / 8.0F + time * (warden ? -0.063F : 0.049F);
            float r = radius + 0.32F + 0.13F * Mth.sin(time * 0.13F + i);
            float height = 0.35F + 0.52F * crown + 0.38F * Mth.sin(time * 0.12F + i * 1.45F);
            float x = Mth.sin(angle) * r;
            float z = Mth.cos(angle) * r;
            shard(matrix, quads, x, height, z, 0.15F, 0.28F + power * 0.13F,
                    time * 0.10F + i, i % 2 == 0 ? inlay : second, 190);
            shard(matrix, quads, x * 1.06F, height - 0.20F, z * 1.06F,
                    0.062F, 0.12F, -time * 0.15F + i, PALE_SAND, 145);
        }
        if (power > 0.0F) {
            drawOrbitBand(matrix, quads, time * 0.13F, radius + 0.56F * power, 0.09F, crown * 0.52F, PALE_SAND, inlay);
            drawDust(matrix, quads, time * 1.4F, radius + 0.7F, second);
        }
    }

    private static void drawOrbitBand(Matrix4f matrix, VertexConsumer quads, float rotation, float radius,
                                      float width, float height, int primary, int accent) {
        float step = Mth.TWO_PI / 32.0F;
        for (int i = 0; i < 32; i++) {
            if (i % 8 >= 6) {
                continue;
            }
            float a = i * step + rotation;
            sector(matrix, quads, a, a + step * 0.89F, radius, radius + width, height,
                    i % 3 == 1 ? accent : primary, 155);
            sector(matrix, quads, a + step * 0.12F, a + step * 0.82F, radius + width,
                    radius + width + 0.035F, height + 0.014F, PALE_SAND, 182);
        }
    }

    static void renderExecutionSeal(float time, PoseStack pose, MultiBufferSource buffers) {
        float progress = Mth.clamp(time / ExecutionSeal.IMPACT_TICK, 0.0F, 1.0F);
        float radius = 1.15F + 1.44F * progress * progress;
        VertexConsumer gateway = buffers.getBuffer(RenderType.endGateway());
        drawVoidAperture(pose.last().pose(), gateway, -time, radius);
        drawGatewayShards(pose.last().pose(), gateway, -time, 2.8F + 0.36F * progress);
        VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
        drawVoidFringe(pose.last().pose(), quads, -time, radius, EMBER);
        drawSeal(pose, quads, time * 0.036F, 3.05F, 0.39F, 16, GOLD, false);
        drawSeal(pose, quads, -time * 0.064F, 1.20F, 0.25F, 10, JADE, true);
        drawTablets(pose, quads, time, 3.42F, EMBER);
        drawDust(pose.last().pose(), quads, time, 3.48F, JADE);
        Matrix4f matrix = pose.last().pose();
        drawOrbitBand(matrix, quads, time * 0.080F, 3.48F, 0.12F, 0.21F, JADE, EMBER);
        float ripple = 0.55F + (1.0F - progress) * 2.63F;
        drawRipple(matrix, quads, ripple, 105 + (int) (115.0F * progress), EMBER);
        float grasp = Mth.clamp(time / 12.0F, 0.0F, 1.0F);
        for (int arm = 0; arm < 4; arm++) {
            float angle = Mth.PI * 0.25F + arm * Mth.HALF_PI;
            for (int link = 0; link < 9; link++) {
                float distance = 2.33F - link * 0.23F * grasp;
                float x = Mth.sin(angle) * distance;
                float z = Mth.cos(angle) * distance;
                float y = 0.3F + grasp * (0.27F + link * 0.075F);
                float facing = angle + (link % 2 == 0 ? 0.15F : Mth.HALF_PI);
                shard(matrix, quads, x, y, z, 0.13F, 0.10F, facing,
                        link % 2 == 0 ? GOLD : JADE, 105 + (int) (125.0F * grasp));
            }
        }
    }

    private static void drawVoidAperture(Matrix4f matrix, VertexConsumer portal, float time, float radius) {
        float step = Mth.TWO_PI / RIFT_SEGMENTS;
        float y = 0.028F;
        for (int i = 0; i < RIFT_SEGMENTS; i++) {
            float start = i * step;
            float end = start + step;
            float startRadius = riftRadius(start, time, radius);
            float endRadius = riftRadius(end, time, radius);
            float x = Mth.sin(end) * endRadius;
            float z = Mth.cos(end) * endRadius;
            // The vanilla gateway shader needs only positions, including on this triangle fan.
            portal.vertex(matrix, 0.0F, y, 0.0F).endVertex();
            portal.vertex(matrix, Mth.sin(start) * startRadius, y, Mth.cos(start) * startRadius).endVertex();
            portal.vertex(matrix, x, y, z).endVertex();
            portal.vertex(matrix, x, y, z).endVertex();
        }
    }

    private static void drawGatewayShards(Matrix4f matrix, VertexConsumer portal, float time, float orbitRadius) {
        for (int i = 0; i < 3; i++) {
            float angle = time * 0.043F + i * Mth.TWO_PI / 3.0F;
            float x = Mth.sin(angle) * orbitRadius;
            float z = Mth.cos(angle) * orbitRadius;
            float y = 0.55F + 0.16F * Mth.sin(time * 0.15F + i);
            float dx = Mth.cos(angle) * 0.22F;
            float dz = -Mth.sin(angle) * 0.22F;
            // Both sides display the same projected starfield as the ground aperture.
            for (int face = -1; face <= 1; face += 2) {
                portal.vertex(matrix, x + dx * 0.22F, y + 0.45F, z + dz * 0.22F).endVertex();
                portal.vertex(matrix, x + dx * face, y + 0.02F + 0.06F * face, z + dz * face).endVertex();
                portal.vertex(matrix, x - dx * 0.2F, y - 0.35F, z - dz * 0.2F).endVertex();
                portal.vertex(matrix, x - dx * face, y + 0.02F - 0.06F * face, z - dz * face).endVertex();
            }
        }
    }

    private static void drawVoidFringe(Matrix4f matrix, VertexConsumer quads, float time, float radius, int accent) {
        float step = Mth.TWO_PI / RIFT_SEGMENTS;
        for (int i = 0; i < RIFT_SEGMENTS; i++) {
            float start = i * step;
            float end = start + step;
            float r0 = riftRadius(start, time, radius);
            float r1 = riftRadius(end, time, radius);
            float outer = 0.07F + (i % 4 == 0 ? 0.07F : 0.0F);
            int color = i % 7 == 0 ? accent : GATEWAY_GLINT;
            vertex(matrix, quads, Mth.sin(start) * r0, 0.039F, Mth.cos(start) * r0, color, 140);
            vertex(matrix, quads, Mth.sin(end) * r1, 0.039F, Mth.cos(end) * r1, color, 140);
            vertex(matrix, quads, Mth.sin(end) * (r1 + outer), 0.039F, Mth.cos(end) * (r1 + outer), VOID_EDGE, 50);
            vertex(matrix, quads, Mth.sin(start) * (r0 + outer), 0.039F, Mth.cos(start) * (r0 + outer), VOID_EDGE, 50);
        }
    }

    private static float riftRadius(float angle, float time, float radius) {
        return radius * (0.87F + 0.10F * Mth.sin(angle * 3.0F + time * 0.09F)
                + 0.06F * Mth.cos(angle * 7.0F - time * 0.07F));
    }

    private static void drawSeal(PoseStack pose, VertexConsumer quads, float rotation, float radius,
                                 float width, int tiles, int inlay, boolean fractured) {
        Matrix4f matrix = pose.last().pose();
        float step = Mth.TWO_PI / tiles;
        for (int i = 0; i < tiles; i++) {
            if (fractured && i % 4 == 2) {
                continue;
            }
            float angle = rotation + i * step;
            float start = angle - step * 0.46F;
            float end = angle + step * 0.46F;
            float outer = radius + width;
            int face = i % 3 == 1 ? BRONZE : SANDSTONE;
            sector(matrix, quads, start, end, radius, outer, 0.042F, BASALT, 194);
            sector(matrix, quads, start + 0.013F, end - 0.013F, radius + 0.029F,
                    outer - 0.023F, 0.052F, face, 178);
            sector(matrix, quads, start, end, outer - 0.044F, outer, 0.057F, GOLD, 210);
            sector(matrix, quads, start + 0.03F, end - 0.03F, radius + 0.018F,
                    radius + 0.035F, 0.059F, BRONZE, 210);

            float middle = radius + width * 0.55F;
            pose.pushPose();
            pose.translate(Mth.sin(angle) * middle, 0.068F, Mth.cos(angle) * middle);
            pose.mulPose(Axis.YP.rotation(angle));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            glyph(pose.last().pose(), quads, i, width * 0.155F, 0.0F, inlay, 226);
            pose.popPose();
        }
    }

    private static void drawTablets(PoseStack pose, VertexConsumer quads, float time, float radius, int inlay) {
        for (int i = 0; i < 4; i++) {
            float angle = i * Mth.HALF_PI + time * 0.045F;
            float lift = 0.58F + Mth.sin(time * 0.17F + i * 1.6F) * 0.17F;
            pose.pushPose();
            pose.translate(Mth.sin(angle) * radius, lift, Mth.cos(angle) * radius);
            pose.mulPose(Axis.YP.rotation(angle));
            pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(time * 0.1F + i) * 11.0F));
            Matrix4f face = pose.last().pose();
            rectangle(face, quads, -0.20F, -0.30F, 0.20F, 0.30F, 0.0F, BASALT, 210);
            rectangle(face, quads, -0.18F, -0.27F, 0.18F, 0.27F, 0.014F, BRONZE, 230);
            rectangle(face, quads, -0.147F, -0.235F, 0.147F, 0.235F, 0.022F, SANDSTONE, 225);
            rectangle(face, quads, -0.145F, 0.19F, 0.145F, 0.218F, 0.03F, PALE_SAND, 220);
            rectangle(face, quads, -0.145F, -0.218F, 0.145F, -0.19F, 0.03F, GOLD, 215);
            glyph(face, quads, i, 0.048F, 0.034F, BASALT, 215);
            face.translate(-0.008F, 0.008F, 0.0F);
            glyph(face, quads, i, 0.048F, 0.038F, inlay, 245);
            pose.popPose();
        }
    }

    private static void glyph(Matrix4f matrix, VertexConsumer quads, int index, float cell, float z,
                              int color, int alpha) {
        String[] rows = ENGRAVINGS[index % ENGRAVINGS.length];
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                if (rows[row].charAt(col) == '#') {
                    float x = (col - 2.5F) * cell;
                    float y = (1.5F - row) * cell;
                    rectangle(matrix, quads, x, y, x + cell, y + cell, z, color, alpha);
                }
            }
        }
    }

    private static void drawRipple(Matrix4f matrix, VertexConsumer quads, float radius, int alpha, int color) {
        float step = Mth.TWO_PI / 40.0F;
        for (int i = 0; i < 40; i++) {
            sector(matrix, quads, i * step, (i + 1) * step, radius, radius + 0.06F, 0.078F, color, alpha);
        }
    }

    private static void drawDust(Matrix4f matrix, VertexConsumer quads, float time, float radius, int color) {
        for (int i = 0; i < 18; i++) {
            float phase = ((time + i * 5.0F) % 22.0F) / 22.0F;
            float angle = i * 2.4F + phase * 0.45F;
            float distance = radius * (0.7F + 0.3F * phase);
            float x = Mth.sin(angle) * distance;
            float z = Mth.cos(angle) * distance;
            float y = 0.09F + phase * 1.2F;
            float size = 0.018F + i % 3 * 0.017F;
            int alpha = (int) (170.0F * Mth.sin(phase * Mth.PI));
            shard(matrix, quads, x, y, z, size, size * 1.8F, angle, color, alpha);
        }
    }

    private static void drawChevrons(Matrix4f matrix, VertexConsumer quads, float time, int color) {
        for (int i = 0; i < 3; i++) {
            float z = 1.6F + i * 0.53F;
            int alpha = 105 + (int) (75.0F * (0.5F + 0.5F * Mth.sin(time * 0.25F - i)));
            for (int side = -1; side <= 1; side += 2) {
                vertex(matrix, quads, 0.0F, 0.08F, z + 0.40F, color, alpha);
                vertex(matrix, quads, side * 0.58F, 0.08F, z, SANDSTONE, alpha);
                vertex(matrix, quads, side * 0.48F, 0.08F, z - 0.11F, BRONZE, alpha);
                vertex(matrix, quads, 0.0F, 0.08F, z + 0.22F, color, alpha);
            }
        }
    }

    private static void drawChargeWake(Matrix4f matrix, VertexConsumer quads, float time, int inlay) {
        for (int side = -1; side <= 1; side += 2) {
            for (int lane = 0; lane < 4; lane++) {
                float phase = ((time * 1.45F + lane * 3.0F) % 12.0F) / 12.0F;
                float x = side * (0.82F + lane * 0.16F + phase * 0.31F);
                float y = 0.30F + lane * 0.25F;
                float z = 1.52F - phase * 4.1F;
                int alpha = 45 + (int) (150.0F * Mth.sin(phase * Mth.PI));
                vertex(matrix, quads, x, y + 0.07F, z, inlay, alpha);
                vertex(matrix, quads, x, y - 0.08F, z, GOLD, alpha);
                vertex(matrix, quads, x + side * 0.36F, y - 0.05F, z - 1.15F, SANDSTONE, 26);
                vertex(matrix, quads, x + side * 0.36F, y + 0.025F, z - 1.15F, PALE_SAND, 18);
                shard(matrix, quads, x + side * 0.21F, y * 0.60F, z - 0.4F,
                        0.07F, 0.13F, time * 0.14F + lane, lane % 2 == 0 ? BRONZE : inlay, alpha);
                shard(matrix, quads, x + side * 0.45F, 0.12F + phase * 0.74F, z - 0.85F,
                        0.05F, 0.06F, time * 0.20F + lane, PALE_SAND, alpha / 2);
                if (lane < 2) {
                    shard(matrix, quads, x + side * 0.3F, y + 0.17F, z - 1.18F,
                            0.048F, 0.09F, -time * 0.23F + lane, AMETHYST, alpha * 2 / 3);
                }
            }
        }
    }

    private static void shard(Matrix4f matrix, VertexConsumer quads, float x, float y, float z, float width,
                              float height, float angle, int color, int alpha) {
        float dx = Mth.cos(angle) * width;
        float dz = Mth.sin(angle) * width;
        vertex(matrix, quads, x - dx * 0.33F, y + height, z - dz * 0.33F, PALE_SAND, alpha);
        vertex(matrix, quads, x + dx, y + height * 0.28F, z + dz, color, alpha);
        vertex(matrix, quads, x + dx * 0.25F, y - height, z + dz * 0.25F, color, alpha);
        vertex(matrix, quads, x - dx, y - height * 0.19F, z - dz, BASALT, alpha);
    }

    private static void sector(Matrix4f matrix, VertexConsumer quads, float start, float end, float inner, float outer,
                               float y, int color, int alpha) {
        vertex(matrix, quads, Mth.sin(start) * inner, y, Mth.cos(start) * inner, color, alpha);
        vertex(matrix, quads, Mth.sin(end) * inner, y, Mth.cos(end) * inner, color, alpha);
        vertex(matrix, quads, Mth.sin(end) * outer, y, Mth.cos(end) * outer, color, alpha);
        vertex(matrix, quads, Mth.sin(start) * outer, y, Mth.cos(start) * outer, color, alpha);
    }

    private static void rectangle(Matrix4f matrix, VertexConsumer quads, float x0, float y0, float x1, float y1,
                                  float z, int color, int alpha) {
        vertex(matrix, quads, x0, y0, z, color, alpha);
        vertex(matrix, quads, x1, y0, z, color, alpha);
        vertex(matrix, quads, x1, y1, z, color, alpha);
        vertex(matrix, quads, x0, y1, z, color, alpha);
    }

    private static void vertex(Matrix4f matrix, VertexConsumer quads, float x, float y, float z, int color, int alpha) {
        quads.vertex(matrix, x, y, z).color((alpha << 24) | color).endVertex();
    }
}
