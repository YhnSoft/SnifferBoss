package cn.yhnsoft.client;

import cn.yhnsoft.entity.WardenPhantom;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.animation.definitions.WardenAnimation;
import net.minecraft.client.model.WardenModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.WardenRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.warden.Warden;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

public final class WardenPhantomRenderer extends WardenRenderer {
    public WardenPhantomRenderer(EntityRendererProvider.Context context) {
        super(context);
        model = new WardenModel<>(context.bakeLayer(ModelLayers.WARDEN)) {
            private final Vector3f animationScratch = new Vector3f();

            @Override
            public void setupAnim(Warden warden, float swing, float swingAmount, float ageInTicks,
                                  float headYaw, float headPitch) {
                super.setupAnim(warden, swing, swingAmount, ageInTicks, headYaw, headPitch);
                if (warden instanceof WardenPhantom phantom) {
                    float partial = Mth.clamp(ageInTicks - phantom.tickCount, 0.0F, 1.0F);
                    long frame = phantom.executionSonicFrame(partial);
                    if (frame >= 0L) {
                        KeyframeAnimations.animate(this, WardenAnimation.WARDEN_SONIC_BOOM, frame, 1.0F, animationScratch);
                    }
                }
            }

            @Override
            public void renderToBuffer(PoseStack pose, VertexConsumer vertices, int light, int overlay,
                                       float red, float green, float blue, float alpha) {
                super.renderToBuffer(pose, vertices, light, overlay, red * 0.67F, green * 0.95F, blue, alpha * 0.58F);
            }
        };
    }

    @Override
    public void render(Warden warden, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(warden, yaw, partialTick, pose, buffers, light);
        if (warden instanceof WardenPhantom phantom) {
            long frame = phantom.executionSonicFrame(partialTick);
            float boost = frame < 0L ? 0.0F : Math.min(frame / 1700.0F, (3000.0F - frame) / 1300.0F);
            AncientSnifferEffects.renderBossAura(phantom, partialTick, pose, buffers, true, Mth.clamp(boost, 0.0F, 1.0F));
        }
    }

    @Override
    @Nullable
    protected RenderType getRenderType(Warden warden, boolean bodyVisible, boolean translucent, boolean glowing) {
        if (bodyVisible || translucent) {
            return RenderType.entityTranslucent(getTextureLocation(warden));
        }
        return super.getRenderType(warden, bodyVisible, translucent, glowing);
    }
}
