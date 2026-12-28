package com.example.slenderman.client;

import com.example.slenderman.SlenderSignEntity;
import com.example.slenderman.SlendermanMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws the Oakside Park sign: a flat picture that is a little convex (a soft "pillow": the middle sticks out from the wall,
 * the edges lie on it), so it has volume. Texture: assets/slenderman/textures/entity/oakside_sign.png
 */
public class SlenderSignRenderer extends EntityRenderer<SlenderSignEntity> {
    private static final ResourceLocation TEXTURE = new ResourceLocation(SlendermanMod.ID, "textures/entity/oakside_sign.png");
    /** how far the middle of the sign sticks out (blocks). */
    private static final float BULGE = 0.05F;
    private static final int COLS = 24, ROWS = 8;

    public SlenderSignRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(SlenderSignEntity entity) { return TEXTURE; }

    private static float height(float u, float v) {
        return BULGE * (1.0F - u * u) * (1.0F - v * v);
    }

    @Override
    public void render(SlenderSignEntity entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        BlockPos front = new BlockPos(entity.getX(), entity.getY(), entity.getZ());
        int light = LevelRenderer.getLightColor(entity.level, front);

        poseStack.pushPose();
        poseStack.mulPose(Vector3f.YP.rotationDegrees(-entity.getFace().toYRot()));
        PoseStack.Pose last = poseStack.last();
        Matrix4f pose = last.pose();
        Matrix3f normal = last.normal();
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));

        float hw = SlenderSignEntity.HALF_W, hh = SlenderSignEntity.HALF_H;
        for (int i = 0; i < COLS; i++) {
            for (int j = 0; j < ROWS; j++) {
                float u0 = -1F + 2F * i / COLS, u1 = -1F + 2F * (i + 1) / COLS;
                float v0 = -1F + 2F * j / ROWS, v1 = -1F + 2F * (j + 1) / ROWS;
                // counter-clockwise seen from the front: (u0,v0) (u1,v0) (u1,v1) (u0,v1)
                vertex(consumer, pose, normal, hw, hh, u0, v0, light);
                vertex(consumer, pose, normal, hw, hh, u1, v0, light);
                vertex(consumer, pose, normal, hw, hh, u1, v1, light);
                vertex(consumer, pose, normal, hw, hh, u0, v1, light);
            }
        }
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    private static void vertex(VertexConsumer c, Matrix4f pose, Matrix3f normal, float hw, float hh, float u, float v, int light) {
        // the slope of the surface gives the normal, so the light plays on the bulge
        float e = 0.01F;
        float dzdx = (height(u + e, v) - height(u - e, v)) / (2F * e * hw);
        float dzdy = (height(u, v + e) - height(u, v - e)) / (2F * e * hh);
        float len = (float) Math.sqrt(dzdx * dzdx + dzdy * dzdy + 1.0F);
        c.vertex(pose, u * hw, v * hh, height(u, v))
                .color(255, 255, 255, 255)
                .uv(u * 0.5F + 0.5F, 0.5F - v * 0.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(normal, -dzdx / len, -dzdy / len, 1.0F / len)
                .endVertex();
    }
}
