package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * ECHO of a big room (NEW): the footsteps of the player, the screamer (dramatic1a/b/c) get an echo, but only in a BIG room made of HARD material
 * (a cave, a stone hall): in a simple house, in the open and in a forest there is none.
 *
 * How the room is found (4 times a second): about 20 rays from the head (round, a bit up and straight up), 32 blocks long.
 *  - size: the average distance to the walls (the echo starts about 7 blocks and is full at 16);
 *  - material: stone, deepslate, bricks, metal, glass and the like are HARD (they carry the echo); wool, wood, leaves, grass, moss, carpets absorb it;
 *  - closed: the rays that get out (the sky, the open) do not count; with less than about 55 % of the rays hitting a wall there is no echo.
 * The echo itself = the same sound, played again a bit later, 4 times, quieter and a bit lower each time (the delay grows with the size of the room).
 * (There is no real reverb in Minecraft; this is the simple way that works the same with every shader pack and every version.)
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, value = Dist.CLIENT)
public final class RoomEcho {
    private RoomEcho() {}

    public static final boolean ENABLED = true;
    private static final float RAY_LENGTH = 32F;
    private static final float SIZE_FROM = 7F, SIZE_FULL = 16F;       // blocks (the average distance to the walls)
    private static final float HARD_FROM = 0.35F, HARD_FULL = 0.70F;  // the average hardness of the walls (0 = soft, 1 = stone)
    private static final float CLOSED_FROM = 0.55F, CLOSED_FULL = 0.85F; // the share of the rays that hit something
    private static final float[] TAP_VOLUME = {0.45F, 0.32F, 0.22F, 0.14F};
    private static final float[] TAP_PITCH = {0.98F, 0.95F, 0.92F, 0.89F};
    private static final float[] TAP_DELAY_MUL = {1.0F, 2.0F, 3.2F, 4.6F};
    private static final float MIN_AMOUNT = 0.06F;                    // below this there is no echo at all

    private static float amount;          // 0..1 (smoothed)
    private static float roomSize = 10F;  // blocks: the average distance to the walls (for the delay)
    private static int sinceScan = 99;

    /** an echo copy of a sound (the mark: it is never echoed again). */
    private static final class EchoSound extends AbstractSoundInstance {
        EchoSound(SoundInstance o, float volume, float pitch) {
            super(o.getLocation(), o.getSource(), RandomSource.create());
            this.volume = volume;
            this.pitch = pitch;
            this.x = o.getX(); this.y = o.getY(); this.z = o.getZ();
            this.looping = false;
            this.delay = 0;
            this.attenuation = o.getAttenuation();
            this.relative = o.isRelative();
        }
    }

    private static final class Pending {
        final int due; final EchoSound sound;
        Pending(int due, EchoSound sound) { this.due = due; this.sound = sound; }
    }
    private static final List<Pending> PENDING = new ArrayList<>();
    private static int clock;

    /** the "hardness" of a surface for the echo: 1 = stone and the like, 0 = wool, wood, leaves... */
    private static float hardness(BlockState st) {
        SoundType t = st.getSoundType();
        if (t == SoundType.STONE || t == SoundType.DEEPSLATE || t == SoundType.DEEPSLATE_BRICKS || t == SoundType.DEEPSLATE_TILES
                || t == SoundType.POLISHED_DEEPSLATE || t == SoundType.NETHER_BRICKS || t == SoundType.BASALT || t == SoundType.TUFF
                || t == SoundType.CALCITE || t == SoundType.METAL || t == SoundType.COPPER || t == SoundType.ANVIL || t == SoundType.NETHERITE_BLOCK
                || t == SoundType.BONE_BLOCK || t == SoundType.ANCIENT_DEBRIS || t == SoundType.AMETHYST || t == SoundType.CHAIN) return 1.0F;
        if (t == SoundType.GLASS || t == SoundType.NETHERRACK || t == SoundType.NETHER_ORE || t == SoundType.GILDED_BLACKSTONE) return 0.8F;
        if (t == SoundType.WOOL || t == SoundType.WOOD || t == SoundType.NETHER_WOOD || t == SoundType.BAMBOO_WOOD || t == SoundType.BAMBOO
                || t == SoundType.GRASS || t == SoundType.MOSS || t == SoundType.AZALEA_LEAVES || t == SoundType.AZALEA || t == SoundType.FLOWERING_AZALEA
                || t == SoundType.WEEPING_VINES || t == SoundType.TWISTING_VINES || t == SoundType.VINE || t == SoundType.CROP || t == SoundType.SWEET_BERRY_BUSH
                || t == SoundType.HANGING_ROOTS || t == SoundType.ROOTS || t == SoundType.FUNGUS || t == SoundType.SCAFFOLDING || t == SoundType.LADDER
                || t == SoundType.SNOW || t == SoundType.POWDER_SNOW || t == SoundType.SLIME_BLOCK || t == SoundType.HONEY_BLOCK || t == SoundType.CAVE_VINES) return 0.0F;
        String n = st.getBlock().getDescriptionId();                    // leaves, carpets... by name
        if (n.contains("leaves") || n.contains("carpet") || n.contains("planks") || n.contains("log") || n.contains("wool") || n.contains("hay")) return 0.0F;
        return 0.3F;                                                    // earth, sand, gravel...: absorbs a part
    }

    private static final float[][] DIRS = buildDirs();
    private static float[][] buildDirs() {
        List<float[]> l = new ArrayList<>();
        for (int i = 0; i < 12; i++) {                                  // round, at the level of the head
            double a = i * (Math.PI * 2D / 12D);
            l.add(new float[]{(float) Math.cos(a), 0F, (float) Math.sin(a)});
        }
        for (int i = 0; i < 6; i++) {                                   // round, 40 degrees up
            double a = i * (Math.PI * 2D / 6D) + 0.26D;
            float c = (float) Math.cos(Math.toRadians(40)), s = (float) Math.sin(Math.toRadians(40));
            l.add(new float[]{(float) Math.cos(a) * c, s, (float) Math.sin(a) * c});
        }
        l.add(new float[]{0F, 1F, 0F});                                  // straight up
        l.add(new float[]{0F, -1F, 0F});                                 // straight down (the floor)
        return l.toArray(new float[0][]);
    }

    private static void scan(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        int closed = 0; float sumDist = 0F, sumHard = 0F; int n = DIRS.length;
        for (float[] d : DIRS) {
            Vec3 to = eye.add(d[0] * RAY_LENGTH, d[1] * RAY_LENGTH, d[2] * RAY_LENGTH);
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.MISS) { sumDist += RAY_LENGTH; continue; }
            closed++;
            sumDist += (float) hit.getLocation().distanceTo(eye);
            sumHard += hardness(mc.level.getBlockState(hit.getBlockPos()));
        }
        float meanDist = sumDist / n;
        float hard = closed > 0 ? sumHard / closed : 0F;
        float closedShare = closed / (float) n;
        float target = smooth(meanDist, SIZE_FROM, SIZE_FULL) * smooth(hard, HARD_FROM, HARD_FULL) * smooth(closedShare, CLOSED_FROM, CLOSED_FULL);
        amount += (target - amount) * 0.45F;                            // the room changes smoothly (a door, a corner)
        roomSize += (meanDist - roomSize) * 0.45F;
    }

    private static float smooth(float v, float a, float b) {
        float x = Mth.clamp((v - a) / (b - a), 0F, 1F);
        return x * x * (3F - 2F * x);
    }

    /** how strong the echo is right now (0..1); for the others to read. */
    public static float amount() { return amount; }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        clock++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) { PENDING.clear(); amount = 0F; return; }
        if (++sinceScan >= 5) { sinceScan = 0; if (ENABLED) scan(mc); }
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (clock >= p.due) { it.remove(); mc.getSoundManager().play(p.sound); }
        }
    }

    /** the sounds that get an echo: our footsteps, the vanilla steps that are kept, the screamers. */
    private static boolean wanted(SoundInstance si) {
        String ns = si.getLocation().getNamespace(), path = si.getLocation().getPath();
        if (ns.equals(SlendermanMod.ID)) {
            return path.equals("footstep_clothing") || path.equals("footstep_step") || path.startsWith("dramatic1");
        }
        if (path.startsWith("block.") && path.endsWith(".step")) {
            // a vanilla step that SlenderFootsteps keeps (stone, metal...): echo it too
            return !(SlenderFootsteps.ENABLED && SlenderSoundOptions.footstepsOn()) || SlenderFootsteps.keepsVanilla(path);
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlaySound(PlaySoundEvent e) {
        if (!ENABLED || amount < MIN_AMOUNT) return;
        SoundInstance si = e.getSound();
        if (si == null || si instanceof EchoSound || !wanted(si)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (!si.isRelative()) {                                         // somebody else's step is not ours
            double dx = si.getX() - mc.player.getX(), dy = si.getY() - mc.player.getY(), dz = si.getZ() - mc.player.getZ();
            if (dx * dx + dy * dy + dz * dz > 4.0) return;
        }
        boolean step = si.getLocation().getPath().contains("step") || si.getLocation().getPath().contains("footstep");
        int taps = step ? 3 : 4;
        float base = Mth.clamp(roomSize * 0.8F, 3F, 14F);              // ticks before the first echo (about the way to the wall and back)
        float vol, pitch;
        try {
            si.resolve(mc.getSoundManager());          // the event comes BEFORE the sound is resolved: getVolume / getPitch need it
            vol = si.getVolume();
            pitch = si.getPitch();
        } catch (RuntimeException ex) {
            return;                                    // never break a sound because of the echo
        }
        for (int i = 0; i < taps; i++) {
            int delay = Math.round(base * TAP_DELAY_MUL[i]);
            float v = vol * TAP_VOLUME[i] * amount * (step ? 0.8F : 1F);
            if (v < 0.01F) continue;
            PENDING.add(new Pending(clock + delay, new EchoSound(si, v, pitch * TAP_PITCH[i])));
        }
    }
}
