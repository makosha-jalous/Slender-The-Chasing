package com.example.slenderman;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

/**
 * Test modes of a player (set with the /slender commands):
 *  - god:   the sanity is never lost, Slenderman cannot hurt or kill (no death scene);
 *  - watch: Slenderman only watches from far away (50-60+ blocks), nothing is lost, he vanishes when the player comes closer.
 * The flags live in the part of the player data that survives death ("PlayerPersisted").
 */
public final class SlenderModes {
    private static final String ROOT = "PlayerPersisted";
    private static final String GOD = "slenderman_god";
    private static final String WATCH = "slenderman_watch";

    private SlenderModes() {}

    private static CompoundTag tag(Player player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(ROOT)) data.put(ROOT, new CompoundTag());
        return data.getCompound(ROOT);
    }

    public static boolean isGod(Player player) { return tag(player).getBoolean(GOD); }

    /** the automatic watch (SlenderAutoWatch): the game time when it ends, 0 = none. */
    private static final String AUTO_END = "slenderman_autowatch_end";

    /** the manual watch (/slender watch) OR the automatic one that is running now. */
    public static boolean isWatch(Player player) { return tag(player).getBoolean(WATCH) || isAutoWatch(player); }

    /** only the manual /slender watch. */
    public static boolean isManualWatch(Player player) { return tag(player).getBoolean(WATCH); }

    public static boolean isAutoWatch(Player player) {
        long end = tag(player).getLong(AUTO_END);
        return end > 0L && player.level().getGameTime() < end;
    }

    public static void startAutoWatch(Player player, long ticks) { tag(player).putLong(AUTO_END, player.level().getGameTime() + ticks); }

    public static void clearAutoWatch(Player player) { tag(player).remove(AUTO_END); }

    public static void setGod(Player player, boolean on) { tag(player).putBoolean(GOD, on); }

    /** switching the watch on or off by hand also ends an automatic one. */
    public static void setWatch(Player player, boolean on) {
        tag(player).putBoolean(WATCH, on);
        if (!on) clearAutoWatch(player);
    }
}
