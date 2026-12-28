package com.example.slenderman.client;

import com.example.slenderman.SlenderPageEntity;
import com.example.slenderman.SlendermanMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The first time in a game session that the player walks up to a page and looks straight at it (about 3 blocks), one of the three
 * "point of interest" sounds plays and "I need to stay alert" appears in the UPPER part of the screen (same style and animation as the other texts).
 * Once per entry into the game: leaving the world and coming back allows it again.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, value = Dist.CLIENT)
public final class PageNotice {
    /** how close (blocks, from the eyes to the middle of the sheet) and how straight (half-angle of the view cone, degrees) he must look at the page. */
    private static final double DIST = 3.0D;
    private static final double CONE_COS = Math.cos(Math.toRadians(22.0D));
    public static final String TEXT = "I need to stay alert";

    private static boolean playedThisEntry = false;

    private PageNotice() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || playedThisEntry) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || mc.screen != null) return;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0F).normalize();
        for (Entity en : mc.level.entitiesForRendering()) {
            if (!(en instanceof SlenderPageEntity pg) || pg.isRemoved()) continue;
            Vec3 c = pg.position();
            double d = eye.distanceTo(c);
            if (d > DIST || d < 0.05D) continue;
            if (look.dot(c.subtract(eye).scale(1.0D / d)) < CONE_COS) continue;      // not looking straight at it
            Direction f = pg.getFace();
            Vec3 n = new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
            if (n.dot(eye.subtract(c)) <= 0.0D) continue;                            // the printed side faces us
            Vec3 target = c.add(n.scale(0.03D));
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(target) >= 0.04D) continue;   // a wall between
            playedThisEntry = true;
            int pick = mc.level.random.nextInt(SlendermanMod.POI_SOUNDS.size());
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SlendermanMod.POI_SOUNDS.get(pick).get(), 1.0F, 1.0F));
            PageHud.showTopText(TEXT);
            return;
        }
    }

    /** leaving the world = the next entry into the game: it may play again once. */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggedOutEvent event) {
        playedThisEntry = false;
    }
}
