package com.example.slenderman.client;

import com.example.slenderman.SlendermanEntity;
import com.example.slenderman.SlendermanMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The looping "roaming" sound that comes from Slenderman himself (CLIENT ONLY).
 *
 * - it is positional: it sits on the entity and starts to be heard from 20 blocks away, quietly,
 *   and gets louder the closer you get (linear fade, silent at 20 blocks);
 * - it plays while he is in the player's field of view (and not hidden behind blocks) AND also when he stands
 *   right behind / next to the player, closer than NEAR_RANGE;
 *   it fades in when he comes into view and fades out when you look away and he is not close, or he vanishes.
 */
public class SlendermanRoamingSound extends AbstractTickableSoundInstance {
    /** range of the sound in blocks. The engine's range is 16 * volume at the moment the sound starts. */
    private static final float RANGE = 60.0F;
    private static final float START_VOLUME = RANGE / 16.0F;
    /** how loud the roaming is: 1.0 = as it is, 0.5 = half as loud, 0.0 = silent. Change this number to set the volume. */
    private static final float ROAMING_VOLUME = 0.5F;
    /** the pitch (tone) of the roaming: 1.0 = as it is, 2.0 = twice as high (one octave up, the highest possible). It also plays faster. */
    private static final float ROAMING_PITCH = 1.0F;
    /** how much of the screen counts as "in view" (dot product with the view direction, 0.5 = 60 degrees to each side). */
    private static final double VIEW_COS = 0.5D;
    /** closer than this (blocks, centre to centre) he is heard even when he is not in view, e.g. right behind you. */
    private static final double NEAR_RANGE = 1.7D;

    /**
     * The sound category of the screamers (dramatic1a/b/c): they are NOT cut off by the black screen of the death scene,
     * every other category is (see DeathSequenceClient).
     */
    public static final SoundSource SCREAM_SOURCE = SoundSource.VOICE;
    /** the screamer that was played last (the death scene checks if it is still running). */
    public static SoundInstance lastScream;

    private final SlendermanEntity entity;
    private float fade = 0.0F;
    /** client ticks of the pulse that are still left: the volume is open while > 0 (1 tick = 50 ms, the nearest to the 60 ms). */
    private static final int PULSE_TICKS = 1;
    private int pulseTicks = 0;

    /** "on the tail": opens the (otherwise muted) loop for a moment. */
    public void pulse() {
        this.pulseTicks = PULSE_TICKS;
    }

    public SlendermanRoamingSound(SlendermanEntity entity) {
        super(SlendermanMod.ROAMING.get(), SoundSource.HOSTILE, RandomSource.create());
        this.entity = entity;
        this.looping = true;
        this.delay = 0;
        this.volume = START_VOLUME;
        this.pitch = ROAMING_PITCH;
        this.relative = false;
        this.attenuation = SoundInstance.Attenuation.LINEAR;
        this.followEntity();
    }

    private void followEntity() {
        this.x = entity.getX();
        this.y = entity.getY() + 2.0D;
        this.z = entity.getZ();
    }

    @Override
    public void tick() {
        if (entity.isRemoved() || entity.getDeathPhase() >= 2 || entity.isWatcher()) {
            this.stop();
            return;
        }
        this.followEntity();
        // right behind a MOVING player ("on the tail", not in view): the loop runs on, but it is muted; only a pulse opens it for ~60 ms
        if (entity.isOnTail() && !isVisible(entity)) {
            this.fade = this.pulseTicks > 0 ? 1.0F : 0.0F;
            if (this.pulseTicks > 0) this.pulseTicks--;
            this.volume = Math.max(this.fade * ROAMING_VOLUME, 0.0001F);
            return;
        }
        this.pulseTicks = 0;
        boolean visible = isAudible(entity);
        // fade in over about 1 second, fade out a bit faster
        this.fade += Mth.clamp((visible ? 1.0F : 0.0F) - this.fade, -0.10F, 0.05F);
        // never exactly 0, otherwise the engine would stop the loop
        this.volume = Math.max(this.fade * ROAMING_VOLUME, 0.0001F);
    }

    /** he is heard when he is in view, or when he is standing right next to / behind the player. */
    public static boolean isAudible(SlendermanEntity e) {
        Player p = Minecraft.getInstance().player;
        if (p == null || e.isInvisible() || !e.isAlive()) return false;
        // the finale: from the first moment of the turn to him the roaming plays, although he stands behind the player's back
        return p.distanceTo(e) <= NEAR_RANGE || e.isOnTail() || FinaleClient.isTurningTo(e) || isVisible(e);
    }

    /** is the entity inside the local player's field of view with a free line of sight? */
    public static boolean isVisible(SlendermanEntity e) {
        Player p = Minecraft.getInstance().player;
        if (p == null || e.isInvisible() || !e.isAlive()) return false;
        Vec3 eye = p.getEyePosition();
        Vec3 view = p.getViewVector(1.0F).normalize();
        for (double h : new double[]{3.6D, 2.0D, 0.6D}) {
            Vec3 pt = new Vec3(e.getX(), e.getY() + h, e.getZ());
            Vec3 to = pt.subtract(eye);
            double len = to.length();
            if (len < 0.5D) return true;
            if (view.dot(to.scale(1.0D / len)) < VIEW_COS) continue;
            BlockHitResult hit = p.level().clip(new ClipContext(eye, pt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(pt) < 0.25D) return true;
        }
        return false;
    }

    /** called every client tick by the entity: starts the sound the first time he comes into view within range. */
    public static void clientTick(SlendermanEntity e) {
        if (e.isWatcher()) return;      // watcher mode: no roaming
        Object existing = e.roamingSound;
        if (existing instanceof SlendermanRoamingSound running && !running.isStopped()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.distanceTo(e) > RANGE) return;
        if (!isAudible(e)) return;
        SlendermanRoamingSound sound = new SlendermanRoamingSound(e);
        e.roamingSound = sound;
        mc.getSoundManager().play(sound);
    }

    /**
     * Plays a screamer / sight sound as a plain 2D sound: it is not placed in the world (no attenuation, centred
     * on the listener), so it never gets quieter and never stays behind when the player runs. Only players who are
     * near him hear it. ids: 1..3 screamers, 10.. far sight sounds, 30.. middle sight sounds.
     */
    public static void playCue(SlendermanEntity e, int id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.distanceTo(e) > 64.0D) return;
        if (id == SlendermanEntity.CUE_TAIL_PULSE) {
            // the "on the tail" pulse: the roaming loop keeps running all the time (muted); the pulse only OPENS its volume for a moment
            // (apply / revert on the same track, like the Static Heavy of the camera), so every pulse is the next piece of the real roaming track
            clientTick(e);                                         // the loop may not exist yet: start it (he is right behind the player)
            if (e.roamingSound instanceof SlendermanRoamingSound loop) loop.pulse();
            return;
        }
        SoundEvent sound = null;
        if (id >= 1 && id <= SlendermanMod.SCREAMS.size()) {
            sound = SlendermanMod.SCREAMS.get(id - 1).get();
        } else if (id >= 10 && id - 10 < SlendermanMod.SIGHTS.size()) {
            sound = SlendermanMod.SIGHTS.get(id - 10).get();
        } else if (id >= 30 && id - 30 < SlendermanMod.MID_SIGHTS.size()) {
            sound = SlendermanMod.MID_SIGHTS.get(id - 30).get();
        }
        if (sound == null) return;
        SimpleSoundInstance scream = new SimpleSoundInstance(sound.getLocation(), SCREAM_SOURCE, 1.0F, 1.0F,
                RandomSource.create(), false, 0, SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
        lastScream = scream;
        mc.getSoundManager().play(scream);
    }
}
