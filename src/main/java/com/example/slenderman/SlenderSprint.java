package com.example.slenderman;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * SPRINT (NEW). It is armed by a screamer sound (the dramatic sounds, closer than 8 blocks). From then on the FIRST time the player
 * runs, the run becomes a sprint: faster than the run by the same step as the run is faster than the walk. The sprint lasts until the
 * player stops (or lets go of the run key). The next run after that is the ordinary run again, until the next screamer.
 *
 * The sprint is ONE speed modifier on the player (MOVEMENT_SPEED, a "transient" one, never saved). Attribute modifiers of the player
 * are sent to his client by the game itself, so the hand (flashlight mod) and the camera (slendercam mod) only look whether the player has
 * the modifier with the id MODIFIER_ID: no packets, no dependence between the mods. The wider field of view comes from the game itself
 * (it follows the speed of the player), the camera mod only limits it.
 *
 * The speed: walking = Slowness II (x0.70), running = Slowness I with the run (x0.85 * 1.3 = 1.105). The sprint = run + (run - walk) = 1.51,
 * i.e. about twice the walk. 1.51 / 1.105 = 1.37, so the modifier is +0.37 of the total. Change SPEED_BONUS if the effects of your game differ.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderSprint {
    private SlenderSprint() { }

    /** the same id is written in the flashlight mod and in the camera mod. */
    public static final UUID MODIFIER_ID = UUID.fromString("5b0d6a1e-3c2f-4a77-9d4e-51e0a7b1c0de");
    /** false = no sprint at all (everything as before). */
    public static final boolean ENABLED = true;
    /** the speed added to the run (a part of the total speed, 0.37 = +37 %). */
    public static final double SPEED_BONUS = 0.37D;
    /** after the screamer the player has this many ticks to start running (15 s); then the sprint is "forgotten". */
    private static final int ARMED_TICKS = 15 * 20;
    /** the sprint ends when the player has not been running for this many ticks (0.3 s: a bump into a wall does not end it at once). */
    private static final int STOP_TICKS = 6;
    /** blocks per tick: slower than this = standing. */
    private static final double MOVING_STEP = 0.04D;

    private static final class State {
        int armed = ARMED_TICKS;
        boolean active;
        int stopped;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    /** called by the screamer (the dramatic sound) of Slenderman. */
    public static void arm(Player player) {
        if (!ENABLED || !(player instanceof ServerPlayer)) return;
        State s = STATES.get(player.getUUID());
        if (s == null) STATES.put(player.getUUID(), new State());
        else if (!s.active) s.armed = ARMED_TICKS;      // a sprint that is already running goes on
    }

    /** stops everything at once (the death, a new life, leaving the game). */
    public static void clear(Player player) {
        if (player == null) return;
        STATES.remove(player.getUUID());
        AttributeInstance a = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (a != null && a.getModifier(MODIFIER_ID) != null) a.removeModifier(MODIFIER_ID);
    }

    /** true on the server and on the client: the player is sprinting now. */
    public static boolean isSprinting(Player player) {
        AttributeInstance a = player.getAttribute(Attributes.MOVEMENT_SPEED);
        return a != null && a.getModifier(MODIFIER_ID) != null;
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.player.level.isClientSide) return;
        Player p = e.player;
        State s = STATES.get(p.getUUID());
        if (s == null) return;
        if (!p.isAlive() || p.isSpectator()) { clear(p); return; }
        double dx = p.getX() - p.xo, dz = p.getZ() - p.zo;
        boolean running = p.isSprinting() && dx * dx + dz * dz > MOVING_STEP * MOVING_STEP;
        AttributeInstance a = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (a == null) return;
        if (!s.active) {
            if (--s.armed <= 0) { STATES.remove(p.getUUID()); return; }
            if (running) {
                s.active = true;
                s.stopped = 0;
                if (a.getModifier(MODIFIER_ID) == null) {
                    a.addTransientModifier(new AttributeModifier(MODIFIER_ID, "slender_sprint", SPEED_BONUS, AttributeModifier.Operation.MULTIPLY_TOTAL));
                }
            }
        } else {
            s.stopped = running ? 0 : s.stopped + 1;
            if (s.stopped >= STOP_TICKS) clear(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) { if (e.getEntity() instanceof Player p) clear(p); }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) { if (e.getEntity() instanceof Player p) clear(p); }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent e) { if (e.getEntity() instanceof Player p) clear(p); }
}
