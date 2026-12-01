package cn.yhnsoft.client;

import cn.yhnsoft.entity.SnifferBossEntity;
import cn.yhnsoft.entity.SnifferPhantom;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.animation.definitions.SnifferAnimation;
import net.minecraft.client.model.SnifferModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;

public final class SnifferBossRenderer extends MobRenderer<SnifferBossEntity, SnifferModel<SnifferBossEntity>> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/sniffer/sniffer.png");
    public SnifferBossRenderer(EntityRendererProvider.Context context) {
        super(context, new AttackingSnifferModel(context.bakeLayer(ModelLayers.SNIFFER)), 1.1F);
    }

    @Override
    public ResourceLocation getTextureLocation(SnifferBossEntity boss) {
        return TEXTURE;
    }

    @Override
    @Nullable
    protected RenderType getRenderType(SnifferBossEntity boss, boolean bodyVisible, boolean translucent, boolean glowing) {
        if (boss.isPhantom() && (bodyVisible || translucent)) {
            return RenderType.entityTranslucent(TEXTURE);
        }
        return super.getRenderType(boss, bodyVisible, translucent, glowing);
    }

    @Override
    public void render(SnifferBossEntity boss, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        super.render(boss, yaw, partialTick, pose, buffers, light);
        AncientSnifferEffects.render(boss, partialTick, pose, buffers);
    }

    private static final class AttackingSnifferModel extends SnifferModel<SnifferBossEntity> {
        private static final long CROUCH_FRAME_MS = 1500L;
        private final Vector3f animationScratch = new Vector3f();
        private final ModelPart bone;
        private final ModelPart body;
        private final ModelPart head;
        private final ModelPart neck;
        private boolean phantom;
        private boolean grasping;
        private float headExtension;

        private AttackingSnifferModel(ModelPart root) {
            super(root);
            bone = root().getChild("bone");
            body = bone.getChild("body");
            head = body.getChild("head");
            MeshDefinition mesh = new MeshDefinition();
            mesh.getRoot().addOrReplaceChild("ram_neck", CubeListBuilder.create()
                    .texOffs(8, 15).addBox(-5.0F, -6.5F, -12.0F, 10.0F, 13.0F, 12.0F),
                    PartPose.offset(0.0F, 6.5F, -19.0F));
            neck = LayerDefinition.create(mesh, 192, 192).bakeRoot().getChild("ram_neck");
        }

        @Override
        public void setupAnim(SnifferBossEntity boss, float limbSwing, float swingAmount, float ageInTicks,
                              float headYaw, float headPitch) {
            super.setupAnim(boss, limbSwing, swingAmount, ageInTicks, headYaw, headPitch);
            phantom = boss.isPhantom();
            grasping = boss instanceof SnifferPhantom shade && shade.isGrasping();
            float partialTick = Mth.clamp(ageInTicks - boss.tickCount, 0.0F, 1.0F);
            float crouch = boss.getAttackCrouch(partialTick);
            if (crouch > 0.0F) {
                // Hold the frame where the vanilla dig animation puts all six legs in the crouch.
                KeyframeAnimations.animate(this, SnifferAnimation.SNIFFER_DIG, CROUCH_FRAME_MS, crouch, animationScratch);
            }
            float lift = boss.getAttackHeadLift(partialTick);
            float thrust = boss.getAttackThrust(partialTick);
            headExtension = thrust * 10.0F + (boss.isFlyingShade() ? 4.0F : 0.0F);
            if (grasping) {
                float reach = Mth.clamp(ageInTicks / 9.0F, 0.0F, 1.0F);
                headExtension += reach * 2.5F;
                head.xRot -= reach * 0.13F;
                head.xScale *= 0.82F;
                head.yScale *= 0.82F;
                head.zScale *= 0.82F;
            }
            head.xRot -= lift * 0.60F;
            head.y -= lift * 2.5F;
            head.z -= headExtension;
            head.xRot += thrust * 0.18F;
            head.zScale += thrust * 0.18F;
            if (boss.isFlyingShade()) {
                head.xRot += 0.20F;
            }
        }

        @Override
        public void renderToBuffer(PoseStack pose, VertexConsumer vertices, int light, int overlay,
                                   float red, float green, float blue, float alpha) {
            if (phantom) {
                red *= 0.62F;
                green *= 0.97F;
                alpha *= 0.52F;
            }
            if (grasping || headExtension > 0.0F) {
                pose.pushPose();
                if (young) {
                    pose.scale(0.5F, 0.5F, 0.5F);
                    pose.translate(0.0F, 1.5F, 0.0F);
                }
                root().translateAndRotate(pose);
                bone.translateAndRotate(pose);
                body.translateAndRotate(pose);
                if (grasping) {
                    head.render(pose, vertices, light, overlay, red, green, blue, alpha);
                } else {
                    neck.zScale = (headExtension + 2.0F) / 12.0F;
                    neck.render(pose, vertices, light, overlay, red, green, blue, alpha);
                }
                pose.popPose();
            }
            if (!grasping) {
                super.renderToBuffer(pose, vertices, light, overlay, red, green, blue, alpha);
            }
        }
    }
}
