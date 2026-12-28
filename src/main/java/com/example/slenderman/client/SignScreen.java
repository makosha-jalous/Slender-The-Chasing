package com.example.slenderman.client;

import com.example.slenderman.SignShownMessage;
import com.example.slenderman.SlenderNetwork;
import com.example.slenderman.SlendermanMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The presentation of the Oakside Park sign: black screen, the picture of the sign grows out of the dark in 300 ms and stays
 * until the player clicks; then it fades away in 300 ms, the screen closes and the server gives the achievement.
 * (In a single player game the game is paused while the picture is shown.)
 */
public class SignScreen extends Screen {
    private static final ResourceLocation PICTURE = new ResourceLocation(SlendermanMod.ID, "textures/gui/oakside_sign_show.png");
    private static final long FADE_MS = 300L;
    /** the picture is 896 x 352 */
    private static final float ASPECT = 896F / 352F;

    private long openMs;
    private long closeMs = 0L;

    private SignScreen() {
        super(Component.literal(""));
    }

    /** called from the network message. */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SlendermanMod.PAGE_GRAB.get(), 1.0F, 1.0F));
        mc.setScreen(new SignScreen());
    }

    @Override
    protected void init() {
        if (this.openMs == 0L) this.openMs = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() { return true; }

    @Override
    public boolean shouldCloseOnEsc() { return false; }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (this.closeMs == 0L && System.currentTimeMillis() - this.openMs >= FADE_MS) this.closeMs = System.currentTimeMillis();
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        PoseStack ps = graphics.pose();
        long now = System.currentTimeMillis();
        float alpha;
        if (this.closeMs != 0L) {
            alpha = 1.0F - (now - this.closeMs) / (float) FADE_MS;
            if (alpha <= 0.0F) {
                this.finish();
                return;
            }
        } else {
            alpha = Math.min(1.0F, (now - this.openMs) / (float) FADE_MS);
        }
        GuiCompat.fill(ps, 0, 0, this.width, this.height, 0xFF000000);

        float w = Math.min(this.width * 0.8F, this.height * 0.8F * ASPECT);
        float h = w / ASPECT;
        int iw = Math.round(w), ih = Math.round(h);
        int x = (this.width - iw) / 2, y = (this.height - ih) / 2;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1F, 1F, 1F, alpha * alpha * (3F - 2F * alpha));
        RenderSystem.setShaderTexture(0, PICTURE);
        GuiCompat.blit(ps, x, y, iw, ih, 0F, 0F, 1024, 402, 1024, 402);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    private boolean finished;

    private void finish() {
        if (this.finished) return;
        this.finished = true;
        Minecraft.getInstance().setScreen(null);
        SlenderNetwork.CHANNEL.sendToServer(new SignShownMessage());
    }
}
