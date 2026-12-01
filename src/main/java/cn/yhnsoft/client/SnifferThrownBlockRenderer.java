package cn.yhnsoft.client;

import cn.yhnsoft.entity.SnifferThrownBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.model.data.ModelData;

public final class SnifferThrownBlockRenderer extends EntityRenderer<SnifferThrownBlock> {
    private final BlockRenderDispatcher blocks;

    public SnifferThrownBlockRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(SnifferThrownBlock block, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        float time = block.tickCount + partialTick;
        float size = block.getBbWidth();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(time * 19.0F));
        pose.mulPose(Axis.XP.rotationDegrees(time * 13.0F));
        pose.scale(size, size, size);
        pose.translate(-0.5D, -0.5D, -0.5D);
        blocks.renderSingleBlock(block.getBlockState(), pose, buffers, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        pose.popPose();
        super.render(block, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SnifferThrownBlock block) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
