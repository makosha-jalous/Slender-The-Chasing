package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.client.gui.overlay.ForgeGui;

/**
 * The card of the achievement "I'm free": slides down from the top of the screen, stays, slides back up.
 * The picture is the heroine in the pose of the jump (textures/gui/achievement_free.png).
 */
public final class FreeAchievement {
    private static final ResourceLocation PICTURE = new ResourceLocation(SlendermanMod.ID, "textures/gui/achievement_free.png");
    private static final long SLIDE_MS = 500L, HOLD_MS = 5000L;
    private static final int CARD_W = 236, CARD_H = 64, MARGIN = 8;
    private static long startMs = 0L;

    private FreeAchievement() {}

    public static void start() {
        startMs = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F, 1.0F));
    }

    /** registered as a gui overlay in PageClientSetup. */
    public static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        if (startMs == 0L) return;
        PoseStack ps = graphics.pose();
        long t = System.currentTimeMillis() - startMs;
        if (t > SLIDE_MS * 2 + HOLD_MS) { startMs = 0L; return; }
        float k;                                           // 0 = hidden above the screen, 1 = in place
        if (t < SLIDE_MS) k = t / (float) SLIDE_MS;
        else if (t > SLIDE_MS + HOLD_MS) k = 1.0F - (t - SLIDE_MS - HOLD_MS) / (float) SLIDE_MS;
        else k = 1.0F;
        k = Math.max(0F, Math.min(1F, k));
        k = k * k * (3.0F - 2.0F * k);                     // smooth
        int x = (width - CARD_W) / 2;
        int y = Math.round(-CARD_H + (CARD_H + MARGIN) * k);

        // the card: a dark panel with a thin teal frame
        GuiCompat.fill(ps, x - 1, y - 1, x + CARD_W + 1, y + CARD_H + 1, 0xFF2A4A55);
        GuiCompat.fill(ps, x, y, x + CARD_W, y + CARD_H, 0xF0070B10);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.setShaderTexture(0, PICTURE);
        GuiCompat.blit(ps, x, y, CARD_H, CARD_H, 0F, 0F, 256, 256, 256, 256);
        RenderSystem.disableBlend();

        Font font = Minecraft.getInstance().font;
        int tx = x + CARD_H + 10;
        graphics.drawString(font, Component.translatable("gui.slenderman.achievement.header"), tx, y + 9, 0xFFE8C14B, false);
        ps.pushPose();
        ps.translate(tx, y + 24, 0.0F);
        ps.scale(1.6F, 1.6F, 1.0F);
        graphics.drawString(font, Component.translatable("gui.slenderman.achievement.title"), 0, 0, 0xFFFFFFFF, false);
        ps.popPose();
        graphics.drawString(font, Component.translatable("gui.slenderman.achievement.xp"), tx, y + 46, 0xFF7CE06A, false);
    }
}
