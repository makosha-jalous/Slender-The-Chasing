package com.example.slenderman.client;

import com.example.slenderman.SlenderDecalEntity;
import com.example.slenderman.SlendermanMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Draws a pencil drawing as one flat rectangle lying on the surface. Textures: assets/slenderman/textures/entity/slender_decal_white / slender / tree_a / tree_b .png
 * (cut to the drawn part, transparent around it).
 */
public class SlenderDecalRenderer extends EntityRenderer<SlenderDecalEntity> {
    private static final ResourceLocation[] TEXTURES = new ResourceLocation[SlenderDecalEntity.NAMES.length];

    static {
        for (int i = 0; i < TEXTURES.length; i++) {
            TEXTURES[i] = new ResourceLocation(SlendermanMod.ID, "textures/entity/slender_decal_" + SlenderDecalEntity.NAMES[i] + ".png");
        }
    }

    public SlenderDecalRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(SlenderDecalEntity entity) {
        return TEXTURES[Mth.clamp(entity.getVariant(), 0, TEXTURES.length - 1)];
    }

    @Override
    public void render(SlenderDecalEntity entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        // light of the air block in front of the middle of the picture
        int light = LevelRenderer.getLightColor(entity.level, new BlockPos(entity.getX(), entity.getY(), entity.getZ()));

        Direction face = entity.getFace();
        Direction[] ax = SlenderDecalEntity.axes(face, entity.getSpin());
        float hw = entity.getDecalWidth() * 0.5F, hh = entity.getDecalHeight() * 0.5F;
        float rx = ax[0].getStepX() * hw, ry = ax[0].getStepY() * hw, rz = ax[0].getStepZ() * hw;
        float ux = ax[1].getStepX() * hh, uy = ax[1].getStepY() * hh, uz = ax[1].getStepZ() * hh;
        float nx = face.getStepX(), ny = face.getStepY(), nz = face.getStepZ();
        float u0 = entity.isFlipped() ? 1.0F : 0.0F, u1 = 1.0F - u0;

        PoseStack.Pose last = poseStack.last();
        Matrix4f pose = last.pose();
        Matrix3f normal = last.normal();
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityTranslucent(this.getTextureLocation(entity)));

        // top left, bottom left, bottom right, top right
        vertex(consumer, pose, normal, -rx + ux, -ry + uy, -rz + uz, u0, 0.0F, nx, ny, nz, light);
        vertex(consumer, pose, normal, -rx - ux, -ry - uy, -rz - uz, u0, 1.0F, nx, ny, nz, light);
        vertex(consumer, pose, normal, rx - ux, ry - uy, rz - uz, u1, 1.0F, nx, ny, nz, light);
        vertex(consumer, pose, normal, rx + ux, ry + uy, rz + uz, u1, 0.0F, nx, ny, nz, light);

        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f pose, Matrix3f normal, float x, float y, float z,
                               float u, float v, float nx, float ny, float nz, int light) {
        consumer.vertex(pose, x, y, z)
                .color(255, 255, 255, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(normal, nx, ny, nz)
                .endVertex();
    }
}
