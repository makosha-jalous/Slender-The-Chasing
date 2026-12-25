package com.example.slenderman.client;

import com.example.slenderman.SlendermanEntity;
import com.example.slenderman.SlendermanMod;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector4f;
import com.mojang.math.Vector3f;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The "HeatDistortion" shader of the original game, written again for Minecraft 1.19.2.
 * A transparent ellipsoid around Slenderman copies the frame (the GrabPass of the original) and draws it back bent by a moving noise.
 * It works on whatever framebuffer is bound at that moment (also with a shader pack), not on the vanilla main target only.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, value = Dist.CLIENT)
public final class OriginalHeatDistortion {
    // ---- the original properties of the shader ----
    private static final float STRENGTH = 0.2F;       // original range 0.1 .. 0.3
    private static final float TRANSPARENCY = 0.05F;  // original range 0.01 .. 0.1
    private static final float TILE_U = 3.0F;         // noise tiling around the body (a whole number, so there is no seam)
    private static final float TILE_V = 2.0F;         // noise tiling from top to bottom

    // ---- measured on the video of the original (30 fps) ----
    private static final float FLICKER_CHANCE = 0.29F;   // the effect is on in ~29 % of the frames, in bursts of 1-3 frames
    private static final long FLICKER_SLOT_NANOS = 33_333_333L;   // one frame of the original
    private static final float WARP_GAIN = 2.5F;         // extra bend of the picture (1.0 = the formula only; raise it for stronger waves)
    private static final float GAIN_R = 1.8F, GAIN_G = 1.7F, GAIN_B = 1.3F;   // in the effect the picture is ~1.7x brighter, less in blue

    // ---- the ellipsoid around Slenderman (blocks) ----
    private static final float RADIUS_XZ = 1.6F;
    private static final float RADIUS_Y = 2.0F;
    private static final double MAX_DISTANCE = 70.0D;
    private static final int SLICES = 32;
    private static final int STACKS = 20;

    private static final ResourceLocation NOISE_TEX = new ResourceLocation(SlendermanMod.ID, "textures/effect/heat_noise.png");

    /** TEST MODE: true = the ellipsoid is drawn as a red transparent ball and the log (latest.log) says what happens. Set false when done. */
    private static final boolean DEBUG = false;
    private static long lastLog;

    // ---- the MASK version (the one that is used now): a rectangle in front of Slenderman, drawn on the screen ----
    /** false = the old ellipsoid drawn in the world is off (it did not show with shader packs); true = bring it back. */
    private static final boolean WORLD_STAGE = false;
    // The rectangle is a PHYSICAL film that stands in the world in front of Slenderman (facing the player): it gets smaller with the distance
    // and is seen from the side in perspective. Wide (much wider than he is) and higher than he is (more than a block above his head).
    private static final float FILM_HALF_WIDTH = 3.2F;     // blocks to each side of the middle (6.4 blocks wide)
    private static final float FILM_BELOW = 0.4F;          // blocks below his feet
    private static final float FILM_ABOVE = 1.4F;          // blocks above his head
    private static final float NEAR_CLIP = 0.1F;           // blocks: the film is cut here when the player stands inside it
    private static final float MASK_MID_UP = 0.30F;        // blocks: the middle of the rectangle is a little above the middle of his body
    private static final float MASK_FRONT = 1.5F;          // blocks in front of him: only used for "is it hidden by blocks"
    // how the effect grows when he comes closer: far = mostly the bending of the picture, near = also the flashes of brightness and contrast
    private static final float RAMP_FAR = 30.0F;           // blocks: from here the brightness / contrast / white blocks start to grow
    private static final float RAMP_NEAR = 3.0F;           // blocks: from here the effect is at full strength (the brightness too)
    private static final float BRIGHT_FAR = 20.0F;         // blocks: the flashes of brightness / contrast start here (smooth fade in; the bending and the ghost start from RAMP_FAR as before)
    private static final float FAR_WARP = 0.55F;           // the bending far away (share of the full bending)
    private static final float FAR_MIX = 0.60F;            // how strongly the bent copy lies over the picture far away
    /** true = drawn at the very end of the interface (the hand and everything on the screen bends, the camera frame too); false = before the interface. */
    private static final boolean MASK_AT_END = false;
    private static final float MASK_MIX = 0.82F;           // how strongly the bent copy lies over the picture when he is near (the rest is the normal picture: the ghost)
    private static final float MASK_COLUMNS = 0.045F;      // wavy columns, in screen widths
    private static final float MASK_SLABS = 0.060F;        // pushed blocks
    private static final float MASK_BEND = 0.030F;         // slow bend
    private static final float MASK_SOFT = 0.04F;          // soft edge of the rectangle (0 = hard)
    private static final float MASK_BRIGHT_R = 1.75F, MASK_BRIGHT_G = 1.75F, MASK_BRIGHT_B = 1.40F;   // brighter picture (from the screenshots: x1.5 on average)
    private static final float MASK_CONTRAST = 1.65F;      // harder picture: the light parts burn out
    /** TEST: true = the rectangle is a red transparent plate (you see where it stands). */
    private static final boolean MASK_DEBUG = false;
    private static double lastFov = 70.0D;

    private static ShaderInstance maskShader;

    private static ShaderInstance shader;
    private static RenderTarget grab;

    private OriginalHeatDistortion() {}

    @Mod.EventBusSubscriber(modid = SlendermanMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registry {
        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) {
            try {
                event.registerShader(
                        new ShaderInstance(event.getResourceManager(), new ResourceLocation(SlendermanMod.ID, "original_heat"),
                                DefaultVertexFormat.POSITION_COLOR_TEX),
                        instance -> { shader = instance; if (DEBUG) System.out.println("[SlenderHeat] shader loaded"); });
            } catch (Throwable t) {
                System.out.println("[SlenderHeat] shader FAILED to load");
                t.printStackTrace();
                shader = null;
            }
            try {
                event.registerShader(
                        new ShaderInstance(event.getResourceManager(), new ResourceLocation(SlendermanMod.ID, "mask_heat"),
                                DefaultVertexFormat.POSITION_COLOR_TEX),
                        instance -> { maskShader = instance; System.out.println("[SlenderHeat] mask shader loaded"); });
            } catch (Throwable t) {
                System.out.println("[SlenderHeat] mask shader FAILED to load");
                t.printStackTrace();
                maskShader = null;
            }
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (!WORLD_STAGE || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || shader == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        SlendermanEntity target = closest(mc);
        if (target == null) return;
        if (DEBUG && System.currentTimeMillis() - lastLog > 3000L) {
            lastLog = System.currentTimeMillis();
            System.out.println("[SlenderHeat] drawing, distance " + Math.round(target.distanceTo(mc.player)) + ", fbo " + 0);
        }
        if (!DEBUG && !flickerOn()) return;
        try {
            draw(mc, event, target);
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    /** on / off in steps of one frame of the original, random, ~29 % on. */
    private static boolean flickerOn() {
        long slot = System.nanoTime() / FLICKER_SLOT_NANOS;
        long h = slot * 0x9E3779B97F4A7C15L;
        h ^= (h >>> 29);
        h *= 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 32);
        return ((h & 0xFFFFL) / 65536.0F) < FLICKER_CHANCE;
    }

    private static SlendermanEntity closest(Minecraft mc) {
        SlendermanEntity best = null;
        double bestSq = MAX_DISTANCE * MAX_DISTANCE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof SlendermanEntity s) {
                if (s.isInvisible() || s.isTeleportHidden() || s.isWatcher() || !s.isAlive() || s.getDeathPhase() >= 2) continue;
                double d = s.distanceToSqr(mc.player);
                if (d < bestSq) { bestSq = d; best = s; }
            }
        }
        return best;
    }

    private static void draw(Minecraft mc, RenderLevelStageEvent event, SlendermanEntity target) {
        // the same way as the version that worked with shader packs: the main target, the matrices of the game stay untouched,
        // the pose of the camera is applied to the vertices here
        RenderTarget main = mc.getMainRenderTarget();
        int w = main.width, h = main.height;
        if (w <= 0 || h <= 0) return;

        if (grab == null) {
            grab = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            grab.setFilterMode(GL11.GL_LINEAR);
        } else if (grab.width != w || grab.height != h) {
            grab.resize(w, h, Minecraft.ON_OSX);
        }

        // GrabPass: copy the frame
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, grab.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        main.bindWrite(false);

        Vec3 cam = event.getCamera().getPosition();
        Vec3 pos = target.getPosition(event.getPartialTick());
        float cx = (float) (pos.x - cam.x);
        float cy = (float) (pos.y + target.getBbHeight() * 0.5D - cam.y);
        float cz = (float) (pos.z - cam.z);
        float time = (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000.0F;
        Matrix4f m = event.getPoseStack().last().pose();

        try {
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();                 // seen from inside too (when Slenderman is very close)
            RenderSystem.colorMask(true, true, true, false);

            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, grab.getColorTextureId());
            RenderSystem.setShaderTexture(1, NOISE_TEX);
            shader.safeGetUniform("ScreenSize").set((float) w, (float) h);
            shader.safeGetUniform("Params").set(STRENGTH, TRANSPARENCY, time, DEBUG ? 1.0F : 0.0F);
            shader.safeGetUniform("Tiling").set(TILE_U, TILE_V);
            shader.safeGetUniform("Gain").set(GAIN_R, GAIN_G, GAIN_B, WARP_GAIN);

            BufferBuilder b = Tesselator.getInstance().getBuilder();
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
            for (int j = 0; j < STACKS; j++) {
                float v0 = (float) j / STACKS, v1 = (float) (j + 1) / STACKS;
                double p0 = Math.PI * v0, p1 = Math.PI * v1;
                for (int i = 0; i < SLICES; i++) {
                    float u0 = (float) i / SLICES, u1 = (float) (i + 1) / SLICES;
                    double t0 = 2.0D * Math.PI * u0, t1 = 2.0D * Math.PI * u1;
                    vert(b, m, cx, cy, cz, p0, t0, u0, v0);
                    vert(b, m, cx, cy, cz, p0, t1, u1, v0);
                    vert(b, m, cx, cy, cz, p1, t1, u1, v1);
                    vert(b, m, cx, cy, cz, p1, t0, u0, v1);
                }
            }
            Tesselator.getInstance().end();
        } finally {
            main.bindWrite(false);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    /** a vertex of the ellipsoid; the normal (in the space of the camera) travels in the colour. */
    private static void vert(BufferBuilder b, Matrix4f m, float cx, float cy, float cz, double phi, double theta, float u, float v) {
        float sp = (float) Math.sin(phi), cp = (float) Math.cos(phi);
        float sx = sp * (float) Math.cos(theta), sy = cp, sz = sp * (float) Math.sin(theta);
        float nx = sx / RADIUS_XZ, ny = sy / RADIUS_Y, nz = sz / RADIUS_XZ;
        float inv = 1.0F / (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        Vector4f n = new Vector4f(nx * inv, ny * inv, nz * inv, 0.0F);
        n.transform(m);
        b.vertex(m, cx + sx * RADIUS_XZ, cy + sy * RADIUS_Y, cz + sz * RADIUS_XZ)
                .color(Mth.clamp(n.x() * 0.5F + 0.5F, 0.0F, 1.0F), Mth.clamp(n.y() * 0.5F + 0.5F, 0.0F, 1.0F),
                        Mth.clamp(n.z() * 0.5F + 0.5F, 0.0F, 1.0F), 1.0F)
                .uv(u, v).endVertex();
    }

    // =====================================================================================================
    // MASK VERSION: a flat rectangle stands in front of Slenderman. It is drawn on the screen after the world and before the interface
    // (the same place where the death picture and the camera copy the frame: it works with shader packs too).
    // =====================================================================================================

    /** the field of view that the game uses for the picture (so the rectangle lands on the right place). */
    @SubscribeEvent
    public static void onFov(EntityViewRenderEvent.FieldOfView e) {
        lastFov = e.getFOV();
    }

    // HIGHEST: the very first of the "before the interface" listeners: the film is in the WORLD, so what is drawn after it (the hand with the
    // flashlight, the camera frame) lies in front of it and is NOT bent
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onGuiPre(RenderGameOverlayEvent.Pre e) {
        if (e.getType() != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!MASK_AT_END) maskFrame(e.getWindow(), e.getMatrixStack(), e.getPartialTicks());
    }

    @SubscribeEvent
    public static void onGuiPost(RenderGameOverlayEvent.Post e) {
        if (e.getType() != RenderGameOverlayEvent.ElementType.ALL) return;
        if (MASK_AT_END) maskFrame(e.getWindow(), e.getMatrixStack(), e.getPartialTicks());
    }

    private static void maskFrame(com.mojang.blaze3d.platform.Window window, com.mojang.blaze3d.vertex.PoseStack poseStack, float partialTick) {
        if (maskShader == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (DeathSequenceClient.isPortrait()) return;
        SlendermanEntity target = closest(mc);
        if (target == null) return;
        if (!MASK_DEBUG && !flickerOn()) return;
        try {
            drawMask(mc, window, poseStack, partialTick, target);
        } catch (Throwable t) {
            if (System.currentTimeMillis() - lastLog > 5000L) {
                lastLog = System.currentTimeMillis();
                t.printStackTrace();
            }
        }
    }

    private static void drawMask(Minecraft mc, com.mojang.blaze3d.platform.Window window, com.mojang.blaze3d.vertex.PoseStack poseStack, float partialTick, SlendermanEntity target) {
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 eye = cam.getPosition();
        Vec3 pos = target.getPosition(partialTick);

        // is he (or the place in front of him) seen, not hidden by blocks? look at three heights
        double dx = eye.x - pos.x, dz = eye.z - pos.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.05D) return;
        double front = Math.min(MASK_FRONT, len * 0.45D);
        double cxw = pos.x + dx / len * front, czw = pos.z + dz / len * front;
        boolean seen = false;
        for (int i = 0; i < 3 && !seen; i++) {
            double yy = pos.y + target.getBbHeight() * (0.25D + 0.3D * i);
            Vec3 pt = new Vec3(cxw, yy, czw);
            ClipContext cc = new ClipContext(eye, pt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
            if (mc.level.clip(cc).getType() == HitResult.Type.MISS) seen = true;
        }
        if (!seen) return;

        // where he is (for the distance only)
        Vector3f look = cam.getLookVector(), up = cam.getUpVector(), left = cam.getLeftVector();
        double rx = pos.x - eye.x, ry = pos.y + target.getBbHeight() * 0.5D + MASK_MID_UP - eye.y, rz = pos.z - eye.z;

        // the 4 corners of the film in the world: a vertical plane in front of him (towards the player), turned to face the player
        double sx = dz / len, sz = -dx / len;                       // sideways direction of the plane (horizontal, across the view)
        double yLow = pos.y - FILM_BELOW, yHigh = pos.y + target.getBbHeight() + FILM_ABOVE;
        double[][] corner = {
                {cxw - sx * FILM_HALF_WIDTH, yLow, czw - sz * FILM_HALF_WIDTH, 0, 1},
                {cxw + sx * FILM_HALF_WIDTH, yLow, czw + sz * FILM_HALF_WIDTH, 1, 1},
                {cxw + sx * FILM_HALF_WIDTH, yHigh, czw + sz * FILM_HALF_WIDTH, 1, 0},
                {cxw - sx * FILM_HALF_WIDTH, yHigh, czw - sz * FILM_HALF_WIDTH, 0, 0}};
        // into the space of the camera (x right, y up, z forward): vx, vy, vz, u, v
        double[][] view = new double[4][5];
        for (int i = 0; i < 4; i++) {
            double ax = corner[i][0] - eye.x, ay = corner[i][1] - eye.y, az = corner[i][2] - eye.z;
            view[i][0] = -(ax * left.x() + ay * left.y() + az * left.z());
            view[i][1] = ax * up.x() + ay * up.y() + az * up.z();
            view[i][2] = ax * look.x() + ay * look.y() + az * look.z();
            view[i][3] = corner[i][3];
            view[i][4] = corner[i][4];
        }
        // cut at the near plane (Sutherland-Hodgman): the player may stand right at the film
        java.util.ArrayList<double[]> poly = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double[] c0 = view[i], c1 = view[(i + 1) % 4];
            boolean in0 = c0[2] >= NEAR_CLIP, in1 = c1[2] >= NEAR_CLIP;
            if (in0) poly.add(c0);
            if (in0 != in1) {
                double tt = (NEAR_CLIP - c0[2]) / (c1[2] - c0[2]);
                poly.add(new double[]{c0[0] + (c1[0] - c0[0]) * tt, c0[1] + (c1[1] - c0[1]) * tt, NEAR_CLIP,
                        c0[3] + (c1[3] - c0[3]) * tt, c0[4] + (c1[4] - c0[4]) * tt});
            }
        }
        if (poly.size() < 3) return;                                // the film is behind us

        int guiW = window.getGuiScaledWidth(), guiH = window.getGuiScaledHeight();
        float tanHalf = (float) Math.tan(Math.toRadians(lastFov) * 0.5D);
        float aspect = (float) guiW / (float) guiH;
        float[][] scr = new float[poly.size()][4];                  // x, y on the screen, u, v
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < scr.length; i++) {
            double[] c = poly.get(i);
            scr[i][0] = (float) ((c[0] / (c[2] * tanHalf * aspect) * 0.5D + 0.5D) * guiW);
            scr[i][1] = (float) ((0.5D - c[1] / (c[2] * tanHalf) * 0.5D) * guiH);
            scr[i][2] = (float) c[3];
            scr[i][3] = (float) c[4];
            minX = Math.min(minX, scr[i][0]); maxX = Math.max(maxX, scr[i][0]);
            minY = Math.min(minY, scr[i][1]); maxY = Math.max(maxY, scr[i][1]);
        }
        if (maxX < 0 || minX > guiW || maxY < 0 || minY > guiH) return;   // out of the picture

        // how close he is: 0 = far, 1 = near
        float dist = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        float k = Mth.clamp((RAMP_FAR - dist) / (RAMP_FAR - RAMP_NEAR), 0F, 1F);
        k = k * k * (3F - 2F * k);
        float warp = Mth.lerp(k, FAR_WARP, 1.0F);
        float mix = Mth.lerp(k, FAR_MIX, MASK_MIX);
        float bk = Mth.clamp((BRIGHT_FAR - dist) / (BRIGHT_FAR - RAMP_NEAR), 0F, 1F);
        float gainK = bk * bk * (3F - 2F * bk);                    // brightness: smooth fade in from BRIGHT_FAR, full at RAMP_NEAR, smooth fade out when he is farther
        float bright = 1.0F + (MASK_BRIGHT_R - 1.0F) * gainK, brightG = 1.0F + (MASK_BRIGHT_G - 1.0F) * gainK, brightB = 1.0F + (MASK_BRIGHT_B - 1.0F) * gainK;
        float contrast = 1.0F + (MASK_CONTRAST - 1.0F) * gainK;

        RenderTarget main = mc.getMainRenderTarget();
        int tw = main.width, th = main.height;
        if (tw <= 0 || th <= 0) return;
        if (grab == null) {
            grab = new TextureTarget(tw, th, false, Minecraft.ON_OSX);
            grab.setFilterMode(GL11.GL_LINEAR);
        } else if (grab.width != tw || grab.height != th) {
            grab.resize(tw, th, Minecraft.ON_OSX);
        }
        // copy of the frame (the world is finished, the interface is not drawn yet)
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, grab.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, tw, th, 0, 0, tw, th, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        main.bindWrite(false);

        long slot = System.nanoTime() / FLICKER_SLOT_NANOS;
        long hash = slot * 0x9E3779B97F4A7C15L;
        hash ^= (hash >>> 31);
        float seed = ((hash >>> 8) & 0xFFFL) / 4096.0F * 8.0F;          // every flash looks different
        float time = (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000.0F;

        Matrix4f m = poseStack.last().pose();
        try {
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.colorMask(true, true, true, false);

            RenderSystem.setShader(() -> maskShader);
            RenderSystem.setShaderTexture(0, grab.getColorTextureId());
            RenderSystem.setShaderTexture(1, NOISE_TEX);
            maskShader.safeGetUniform("ScreenSize").set((float) tw, (float) th);
            maskShader.safeGetUniform("Params").set(time, seed, MASK_DEBUG ? 1.0F : 0.0F, mix);
            maskShader.safeGetUniform("Gain").set(bright, brightG, brightB, contrast);
            maskShader.safeGetUniform("Ramp").set(gainK, k, 0.0F, 0.0F);
            maskShader.safeGetUniform("Warp").set(MASK_COLUMNS * warp, MASK_SLABS * warp, MASK_BEND * warp, MASK_SOFT);

            BufferBuilder b = Tesselator.getInstance().getBuilder();
            b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
            for (int i = 1; i + 1 < scr.length; i++) {
                b.vertex(m, scr[0][0], scr[0][1], 0F).color(1F, 1F, 1F, 1F).uv(scr[0][2], scr[0][3]).endVertex();
                b.vertex(m, scr[i][0], scr[i][1], 0F).color(1F, 1F, 1F, 1F).uv(scr[i][2], scr[i][3]).endVertex();
                b.vertex(m, scr[i + 1][0], scr[i + 1][1], 0F).color(1F, 1F, 1F, 1F).uv(scr[i + 1][2], scr[i + 1][3]).endVertex();
            }
            Tesselator.getInstance().end();
        } finally {
            main.bindWrite(false);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }
}
