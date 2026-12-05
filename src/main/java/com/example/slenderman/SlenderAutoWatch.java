package com.example.slenderman;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Slenderman starts the watch mode HIMSELF, at any time of the day:
 *  - every 15-20 minutes the game rolls a die (CHANCE); on "yes" he goes to watch mode (the same as /slender watch, but a separate
 *    timer: /slender watch off ends it too) and watches for 15-20 minutes, then he is passive again (parked far away, no scream);
 *  - 1-2 minutes after the watch began the text "Someone is chasing you." comes up where "N of 8 Pages Collected" shows. It comes
 *    ONCE per join of the world: it can come again only after the player leaves the world and joins it again;
 *  - the roll is made only while the player has NO pages (with pages the normal hunt runs), see ONLY_WITHOUT_PAGES.
 * Everything can be changed in the constants below; ENABLED = false switches the whole thing off.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderAutoWatch {
    public static final boolean ENABLED = true;
    /** the chance of "yes" at every roll (0.5 = a coin). */
    public static final double CHANCE = 0.5D;
    /** the time between two rolls: 15 minutes + up to 5 more (ticks). */
    private static final int ROLL_MIN_TICKS = 20 * 60 * 15;
    private static final int ROLL_RANDOM_TICKS = 20 * 60 * 5;
    /** how long the automatic watch lasts: 15-20 minutes. */
    private static final int WATCH_MIN_TICKS = 20 * 60 * 15;
    private static final int WATCH_RANDOM_TICKS = 20 * 60 * 5;
    /** the text comes 1-2 minutes after the watch began. */
    private static final int HINT_MIN_TICKS = 20 * 60;
    private static final int HINT_RANDOM_TICKS = 20 * 60;
    /** true: he starts the watch only while the player has no pages. */
    private static final boolean ONLY_WITHOUT_PAGES = true;

    private static final class State {
        long nextRoll = -1L;
        long hintAt = -1L;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    /** the players who have already got the text during this join. */
    private static final Set<UUID> HINT_SHOWN = new HashSet<>();

    private SlenderAutoWatch() {}

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || !event.side.isServer()) return;
        if (!(event.player instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        if (!player.isAlive() || player.isSpectator()) return;
        long now = player.level.getGameTime();
        State st = STATES.computeIfAbsent(player.getUUID(), k -> new State());
        if (st.nextRoll < 0L) st.nextRoll = now + ROLL_MIN_TICKS + player.getRandom().nextInt(ROLL_RANDOM_TICKS + 1);

        // the text (once per join)
        if (st.hintAt >= 0L) {
            if (!SlenderModes.isAutoWatch(player)) {
                st.hintAt = -1L;                                   // the watch was ended before the text came
            } else if (now >= st.hintAt) {
                st.hintAt = -1L;
                if (HINT_SHOWN.add(player.getUUID())) {
                    SlenderNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SlenderHintMessage());
                }
            }
        }

        // the die
        if (now < st.nextRoll) return;
        st.nextRoll = now + ROLL_MIN_TICKS + player.getRandom().nextInt(ROLL_RANDOM_TICKS + 1);
        if (SlenderModes.isWatch(player) || SlenderModes.isGod(player)) return;
        if (ONLY_WITHOUT_PAGES && SlenderPages.get(player) > 0) return;
        if (player.getRandom().nextDouble() >= CHANCE) return;
        SlenderModes.startAutoWatch(player, WATCH_MIN_TICKS + player.getRandom().nextInt(WATCH_RANDOM_TICKS + 1));
        SlenderSanity.reset(player);
        SlenderPages.ensureSlenderman(player);                    // he has to exist to watch
        st.hintAt = now + HINT_MIN_TICKS + player.getRandom().nextInt(HINT_RANDOM_TICKS + 1);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        STATES.remove(id);
        HINT_SHOWN.remove(id);                                    // the next join may show the text again
    }
}
