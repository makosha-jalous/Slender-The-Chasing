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
    private static final ResourceLocation[] PICTURES = {
            new ResourceLocation(SlendermanMod.ID, "textures/gui/achievement_free.png"),
            new ResourceLocation(SlendermanMod.ID, "textures/gui/achievement_sign.png")};
    /** the texts by kind: 0 = "I'm free", 1 = the Oakside sign ("achievement2" keys). */
    private static final String[] TITLE = {"gui.slenderman.achievement.title", "gui.slenderman.achievement2.title"};
    private static final String[] XP = {"gui.slenderman.achievement.xp", "gui.slenderman.achievement2.xp"};
    private static int kind = 0;
    private static final long SLIDE_MS = 500L, HOLD_MS = 5000L;
    private static final int CARD_H = 64, MARGIN = 8;
    private static long startMs = 0L;

    private FreeAchievement() {}

    public static void start(int which) {
        kind = which == 1 ? 1 : 0;
        startMs = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        // the big achievement has the challenge fanfare, the simple one the ordinary toast sound
        mc.getSoundManager().play(SimpleSoundInstance.forUI(kind == 0 ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.UI_TOAST_IN, 1.0F, 1.0F));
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
        int CARD_W = kind == 0 ? 236 : 300;
        int x = (width - CARD_W) / 2;
        int y = Math.round(-CARD_H + (CARD_H + MARGIN) * k);

        // the card: a dark panel with a thin teal frame
        GuiCompat.fill(ps, x - 1, y - 1, x + CARD_W + 1, y + CARD_H + 1, 0xFF2A4A55);
        GuiCompat.fill(ps, x, y, x + CARD_W, y + CARD_H, 0xF0070B10);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.setShaderTexture(0, PICTURES[kind]);
        GuiCompat.blit(ps, x, y, CARD_H, CARD_H, 0F, 0F, 256, 256, 256, 256);
        RenderSystem.disableBlend();

        Font font = Minecraft.getInstance().font;
        int tx = x + CARD_H + 10;
        graphics.drawString(font, Component.translatable("gui.slenderman.achievement.header"), tx, y + 9, 0xFFE8C14B, false);
        ps.pushPose();
        ps.translate(tx, y + 24, 0.0F);
        Component title = Component.translatable(TITLE[kind]);
        float fit = Math.min(1.6F, (CARD_W - CARD_H - 18) / (float) Math.max(1, font.width(title)));   // a long title gets smaller
        ps.scale(fit, fit, 1.0F);
        graphics.drawString(font, title, 0, 0, 0xFFFFFFFF, false);
        ps.popPose();
        graphics.drawString(font, Component.translatable(XP[kind]), tx, y + 46, 0xFF7CE06A, false);
    }
}
