package cn.yhnsoft.client;

import cn.yhnsoft.entity.ExecutionSeal;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public final class ExecutionSealRenderer extends EntityRenderer<ExecutionSeal> {
    public ExecutionSealRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ExecutionSeal seal, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        AncientSnifferEffects.renderExecutionSeal(seal.tickCount + partialTick, pose, buffers);
    }

    @Override
    public ResourceLocation getTextureLocation(ExecutionSeal seal) {
        return ResourceLocation.withDefaultNamespace("textures/particle/generic_0.png");
    }
}
