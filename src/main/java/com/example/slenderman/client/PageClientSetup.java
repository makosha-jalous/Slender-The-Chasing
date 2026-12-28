package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.gui.OverlayRegistry;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client start-up: tells the game how to draw a page and adds the "pages N of 8 collected" overlay. */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class PageClientSetup {

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SlendermanMod.PAGE.get(), SlenderPageRenderer::new);
        event.registerEntityRenderer(SlendermanMod.DECAL.get(), SlenderDecalRenderer::new);
        event.registerEntityRenderer(SlendermanMod.SIGN.get(), SlenderSignRenderer::new);
    }

    @SubscribeEvent
    public static void registerOverlays(FMLClientSetupEvent event) {
        OverlayRegistry.registerOverlayTop("slender_pages", PageHud::render);
        OverlayRegistry.registerOverlayTop("slender_free", FreeAchievement::render);
    }
}
