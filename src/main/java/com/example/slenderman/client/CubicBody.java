package com.example.slenderman.client;

import com.example.slenderman.client.mesh.SlenderMesh;
import com.example.slenderman.client.mesh.SlenderPose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.InputStream;

/**
 * The improved cubic body of Slenderman (made in Blockbench: cubes + a few free-form meshes for the suit and the head).
 * It is read from assets/slenderman/models/entity/slender_cubic.bin (made from the .bbmodel by a small script).
 *
 * The body is NOT animated here: SlendermanModel.setupAnim still calculates every pose with its ModelParts (as before),
 * and the angles of the 12 parts are given to the joints of this body (the same way the mesh model does it).
 * Every piece of the body belongs to exactly one joint (full weight), so it moves rigidly like a cube part.
 * If the file is missing or broken, the old cube parts are drawn instead.
 */
public final class CubicBody {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation FILE = new ResourceLocation("slenderman", "models/entity/slender_cubic.bin");

    private static SlenderMesh mesh;
    private static boolean tried = false;

    private static synchronized boolean ensureLoaded() {
        if (!tried) {
            tried = true;
            try (InputStream in = Minecraft.getInstance().getResourceManager().getResource(FILE).getInputStream()) {
                mesh = SlenderMesh.read(in);
            } catch (Exception e) {
                LOGGER.error("Slenderman cubic body could not be loaded, the old cube parts are used", e);
                mesh = null;
            }
        }
        return mesh != null;
    }

    private final ModelPart[] parts;
    private final float[] rot = new float[SlenderMesh.RIG * 3];
    private SlenderPose pose;
    private float[] pos;
    private float[] nrm;
    private boolean posed = false;

    /** @param parts the 12 parts in the order of SlenderMesh.RIG_NAMES */
    public CubicBody(ModelPart[] parts) {
        this.parts = parts;
    }

    /** takes the angles the classic model has just calculated. */
    public void update() {
        posed = false;
        if (!ensureLoaded()) return;
        if (pose == null) {
            pose = new SlenderPose(mesh, null);
            pos = new float[mesh.vertCount * 3];
            nrm = new float[mesh.vertCount * 3];
        }
        for (int i = 0; i < SlenderMesh.RIG; i++) {
            rot[i * 3] = parts[i].xRot;
            rot[i * 3 + 1] = parts[i].yRot;
            rot[i * 3 + 2] = parts[i].zRot;
        }
        pose.setJoints(rot);
        pose.skinBody(pos, nrm);
        posed = true;
    }

    /** true = the cubic body was posed and render() draws it (the old cube parts are then not drawn). */
    public boolean isReady() {
        return posed;
    }

    public void render(PoseStack poseStack, VertexConsumer buffer, int light, int overlay,
                       float r, float g, float b, float a) {
        if (!posed) return;
        Matrix4f m = poseStack.last().pose();
        Matrix3f n = poseStack.last().normal();
        final float k = 1F / 16F;
        for (int t = 0; t < mesh.triCount; t++) {
            // a triangle is sent as a quad whose last two corners are the same
            for (int c = 0; c < 4; c++) {
                int v = mesh.idx[t * 3 + (c < 3 ? c : 2)] & 0xFFFF;
                buffer.vertex(m, pos[v * 3] * k, pos[v * 3 + 1] * k, pos[v * 3 + 2] * k)
                        .color(r, g, b, a)
                        .uv(mesh.uv[v * 2], mesh.uv[v * 2 + 1])
                        .overlayCoords(overlay)
                        .uv2(light)
                        .normal(n, nrm[v * 3], nrm[v * 3 + 1], nrm[v * 3 + 2])
                        .endVertex();
            }
        }
    }
}
