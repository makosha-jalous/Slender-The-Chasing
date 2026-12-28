package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The music of the Slender forest (CLIENT ONLY). It starts when the player ends up in the forest: "Tainted 1" and, right after it without any
 * gap, "Tainted 2", which goes on in a loop for 30-50 more seconds and fades out smoothly at the end.
 *
 * It is ONE sound file (forest_tainted.ogg = Tainted 1 + Tainted 2 four times, joined sample by sample), so nothing can break between the parts.
 * This class only decides when to stop and fades the volume out over the last FADE_SECONDS.
 *
 * It plays only ONCE per entry into the game: after it has been played it does not start again (not after going out of the forest and back,
 * not after a death in the forest) until the player leaves the world and enters it again and finds the forest again.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, value = Dist.CLIENT)
public class ForestMusic extends AbstractTickableSoundInstance {
    /** how loud the music is: 1.0 = as it is in the file. */
    private static final float VOLUME = 1.0F;
    /** the length of Tainted 1 (the file starts with it). */
    private static final double INTRO_SECONDS = 15.9988D;
    /** Tainted 2 plays this long after the intro (a random number of seconds between the two). */
    private static final int LOOP_MIN_SECONDS = 30;
    private static final int LOOP_MAX_SECONDS = 50;
    /** the smooth fade-out at the very end. */
    private static final double FADE_SECONDS = 8.0D;

    private static ForestMusic current;
    /** true after the music has been played in this entry into the game; cleared when the player leaves the world. */
    private static boolean playedThisEntry = false;

    private final int totalTicks;
    private final int fadeTicks;
    private int age = 0;

    private ForestMusic() {
        super(SlendermanMod.FOREST_TAINTED.get(), SoundSource.AMBIENT, RandomSource.create());
        this.looping = false;
        this.delay = 0;
        this.volume = VOLUME;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.x = 0.0D;
        this.y = 0.0D;
        this.z = 0.0D;
        int loopSeconds = LOOP_MIN_SECONDS + RandomSource.create().nextInt(LOOP_MAX_SECONDS - LOOP_MIN_SECONDS + 1);
        this.totalTicks = (int) Math.round((INTRO_SECONDS + loopSeconds) * 20.0D);
        this.fadeTicks = (int) Math.round(FADE_SECONDS * 20.0D);
    }

    @Override
    public void tick() {
        this.age++;
        int left = this.totalTicks - this.age;
        if (left <= 0) {
            this.stop();
            return;
        }
        if (left < this.fadeTicks) {
            float t = Mth.clamp(left / (float) this.fadeTicks, 0.0F, 1.0F);
            this.volume = Math.max(VOLUME * t * t * (3.0F - 2.0F * t), 0.0001F);     // smoothstep: slow at the start of the fade and at the very end
        }
    }

    /** starts the music, but only the first time in this entry into the game (see the class comment). */
    public static void start() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || playedThisEntry) return;
        playedThisEntry = true;
        current = new ForestMusic();
        mc.getSoundManager().play(current);
    }

    /** leaving the world = the next entry into the game: the music may play again once. */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        playedThisEntry = false;
        current = null;
    }
}
