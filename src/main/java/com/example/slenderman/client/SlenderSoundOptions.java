package com.example.slenderman.client;

import com.example.slenderman.SlendermanMod;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Two switches for the sounds of the mod, only on THIS computer (client commands, they need no operator rights):
 *   /slendersound footsteps on|off   - the steps of the player (the clothing + step pair) and the steps on the leaves around him
 *   /slendersound wind on|off        - the wind
 *   /slendersound                    - shows what is on now
 * Both are ON by default; the choice is remembered in config/slenderman_sounds.txt (lines footsteps=true / wind=false).
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID, value = Dist.CLIENT)
public class SlenderSoundOptions {
    private static boolean footsteps = true;
    private static boolean wind = true;
    private static boolean loaded = false;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("slenderman_sounds.txt");
    }

    private static void load() {
        loaded = true;
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] kv = line.trim().split("=", 2);
                if (kv.length != 2) continue;
                boolean v = !kv[1].trim().equalsIgnoreCase("false");
                if (kv[0].trim().equalsIgnoreCase("footsteps")) footsteps = v;
                else if (kv[0].trim().equalsIgnoreCase("wind")) wind = v;
            }
        } catch (Exception ignored) {
        }
    }

    private static void save() {
        try {
            Files.writeString(file(), "footsteps=" + footsteps + "\nwind=" + wind + "\n", StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    public static boolean footstepsOn() {
        if (!loaded) load();
        return footsteps;
    }

    public static boolean windOn() {
        if (!loaded) load();
        return wind;
    }

    private static String word(boolean on) {
        return on ? "ON" : "OFF";
    }

    private static int show(CommandSourceStack src) {
        src.sendSuccess(Component.literal("Slenderman sounds: footsteps " + word(footstepsOn()) + ", wind " + word(windOn())), false);
        return 1;
    }

    private static int setFootsteps(CommandSourceStack src, boolean on) {
        if (!loaded) load();
        footsteps = on;
        save();
        src.sendSuccess(Component.literal("Slenderman: footsteps " + word(on)), false);
        return 1;
    }

    private static int setWind(CommandSourceStack src, boolean on) {
        if (!loaded) load();
        wind = on;
        save();
        src.sendSuccess(Component.literal("Slenderman: wind " + word(on)), false);
        return 1;
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("slendersound")
                .executes(c -> show(c.getSource()))
                .then(Commands.literal("footsteps")
                        .executes(c -> show(c.getSource()))
                        .then(Commands.literal("on").executes(c -> setFootsteps(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> setFootsteps(c.getSource(), false))))
                .then(Commands.literal("wind")
                        .executes(c -> show(c.getSource()))
                        .then(Commands.literal("on").executes(c -> setWind(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> setWind(c.getSource(), false))));
        event.getDispatcher().register(root);
    }
}
