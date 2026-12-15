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

    /**
     * THE CHOPPED ROAMING (as in the original on the 7th page): while he walks behind / beside the player's back, farther than NEAR_RANGE but closer
     * than CHOP_RANGE, and is not in view, the sound does not play evenly: every step takes him in and out of the zone where it is heard, so it comes
     * in short bursts (about 60 ms, one tick) with random pauses (3-8 ticks), roughly 2-4 times a second. It is the same endless track, only cut into pieces.
     */
    private static final double CHOP_RANGE = 4.5D;
    private static final int CHOP_ON_TICKS = 1;
    private static final int CHOP_OFF_MIN_TICKS = 3;
    private static final int CHOP_OFF_RANDOM_TICKS = 6;
    private static final float CHOP_WALK_ANIM = 0.3F;

    private final SlendermanEntity entity;
    private float fade = 0.0F;
    private boolean gateOn = false;
    private int gateTicks = 0;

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
        if (isChopZone(entity)) {
            if (--this.gateTicks <= 0) {
                this.gateOn = !this.gateOn;
                this.gateTicks = this.gateOn ? CHOP_ON_TICKS + (this.entity.getRandom().nextInt(4) == 0 ? 1 : 0)
                        : CHOP_OFF_MIN_TICKS + this.entity.getRandom().nextInt(CHOP_OFF_RANDOM_TICKS + 1);
            }
            this.fade = this.gateOn ? 1.0F : 0.0F;
            this.volume = Math.max(this.fade * ROAMING_VOLUME, 0.0001F);
            return;
        }
        boolean visible = isAudible(entity);
        // fade in over about 1 second, fade out a bit faster
        this.fade += Mth.clamp((visible ? 1.0F : 0.0F) - this.fade, -0.10F, 0.05F);
        // never exactly 0, otherwise the engine would stop the loop
        this.volume = Math.max(this.fade * ROAMING_VOLUME, 0.0001F);
    }

    /** he walks (not in view) in the zone between the "right behind" distance and CHOP_RANGE: the sound is chopped. */
    public static boolean isChopZone(SlendermanEntity e) {
        Player p = Minecraft.getInstance().player;
        if (p == null || e.isInvisible() || !e.isAlive()) return false;
        double d = p.distanceTo(e);
        if (d <= NEAR_RANGE || d > CHOP_RANGE) return false;
        if (FinaleClient.isTurningTo(e) || e.getWalkAnim(1.0F) < CHOP_WALK_ANIM) return false;
        return !isVisible(e);
    }

    /** he is heard when he is in view, or when he is standing right next to / behind the player. */
    public static boolean isAudible(SlendermanEntity e) {
        Player p = Minecraft.getInstance().player;
        if (p == null || e.isInvisible() || !e.isAlive()) return false;
        // the finale: from the first moment of the turn to him the roaming plays, although he stands behind the player's back
        return p.distanceTo(e) <= NEAR_RANGE || FinaleClient.isTurningTo(e) || isVisible(e) || isChopZone(e);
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
            BlockHitResult hit = p.level.clip(new ClipContext(eye, pt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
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
