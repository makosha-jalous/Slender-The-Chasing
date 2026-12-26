package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * The music of the Slender forest (CLIENT ONLY). It starts when the player ends up in the forest: "Tainted 1" and, right after it without any
 * gap, "Tainted 2", which goes on in a loop for 30-50 more seconds and fades out smoothly at the end.
 *
 * It is ONE sound file (forest_tainted.ogg = Tainted 1 + Tainted 2 four times, joined sample by sample), so nothing can break between the parts.
 * This class only decides when to stop and fades the volume out over the last FADE_SECONDS.
 */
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

    /** starts the music, unless it is still playing (going in and out of the forest does not restart it). */
    public static void start() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (current != null && !current.isStopped()) return;
        current = new ForestMusic();
        mc.getSoundManager().play(current);
    }
}
