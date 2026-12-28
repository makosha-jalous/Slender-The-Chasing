package com.example.slenderman;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * /slender god [on|off]    - God Mode: no sanity loss, no damage, no death scene
 * /slender sign <set|remove> - hangs the Oakside Park sign on the wall you look at / removes the signs near you
 * /slender kill            - kills every Slenderman and resets the pages of all players
 * /slender forest <spawn|locate> - the Slender forest (a big map with the 8 pages) in the nearest flat coniferous forest / where it is
 * /slender watch [on|off]  - watcher mode: he only watches from far away, nothing is lost
 * /slender animations <reach|bow|walk|stop> - shows his animations (the reach, the bow, the walk) in front of you
 * (operators only). Without on/off the mode is switched over.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderModeCommands {
    private SlenderModeCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("slender").requires(s -> s.hasPermission(2))
                .then(Commands.literal("god")
                        .executes(c -> god(c, null))
                        .then(Commands.literal("on").executes(c -> god(c, true)))
                        .then(Commands.literal("off").executes(c -> god(c, false))))
                .then(Commands.literal("nighthunt")
                        .executes(c -> nightHunt(c, null, 0))
                        .then(Commands.literal("on").executes(c -> nightHunt(c, true, 0)))
                        .then(Commands.literal("off").executes(c -> nightHunt(c, false, 0)))
                        .then(Commands.literal("now")
                                .executes(c -> nightHuntNow(c, 0))
                                .then(Commands.argument("stage", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 8))
                                        .executes(c -> nightHuntNow(c, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "stage"))))))
                .then(Commands.literal("forest")
                        .then(Commands.literal("spawn").executes(c -> forestSpawn(c)))
                        .then(Commands.literal("locate").executes(c -> forestLocate(c))))
                .then(Commands.literal("sign")
                        .then(Commands.literal("set").executes(SlenderModeCommands::signSet))
                        .then(Commands.literal("remove").executes(SlenderModeCommands::signRemove)))
                .then(Commands.literal("kill").executes(SlenderModeCommands::kill))
                .then(Commands.literal("watch")
                        .executes(c -> watch(c, null))
                        .then(Commands.literal("on").executes(c -> watch(c, true)))
                        .then(Commands.literal("off").executes(c -> watch(c, false)))));
    }

    /** /slender sign set: hangs the Oakside Park sign on the wall you are looking at. */
    private static int signSet(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        int r = SlenderSign.place(player);
        if (r == -1) c.getSource().sendFailure(new net.minecraft.network.chat.TranslatableComponent("slenderman.sign.no_block"));
        else if (r == -2) c.getSource().sendFailure(new net.minecraft.network.chat.TranslatableComponent("slenderman.sign.not_wall"));
        else c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent("slenderman.sign.placed"), true);
        return r > 0 ? 1 : 0;
    }

    /** /slender sign remove: takes away the signs near you. */
    private static int signRemove(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        int n = SlenderSign.removeAround(c.getSource().getPlayerOrException());
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent("slenderman.sign.removed", n), true);
        return n;
    }

    /** /slender animations ...: the nearest Slenderman (within 160 blocks) shows the animation in front of the player. */
    private static int animation(CommandContext<CommandSourceStack> c, int kind, String name) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        SlendermanEntity best = null;
        double bestD = 160.0D * 160.0D;
        for (SlendermanEntity s : player.getLevel().getEntitiesOfClass(SlendermanEntity.class, player.getBoundingBox().inflate(160.0D))) {
            double d = s.distanceToSqr(player);
            if (d < bestD) { bestD = d; best = s; }
        }
        if (best == null) {
            c.getSource().sendFailure(new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.no_slender"));
            return 0;
        }
        if (!best.playDemo(player, kind)) {
            c.getSource().sendFailure(new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.no_room"));
            return 0;
        }
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.animation", name), false);
        return 1;
    }

    private static int god(CommandContext<CommandSourceStack> c, Boolean value) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        boolean on = value != null ? value : !SlenderModes.isGod(player);
        SlenderModes.setGod(player, on);
        if (on) SlenderSanity.reset(player);
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent(on ? "slenderman.cmd.god.on" : "slenderman.cmd.god.off"), false);
        return 1;
    }

    private static int watch(CommandContext<CommandSourceStack> c, Boolean value) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        boolean on = value != null ? value : !SlenderModes.isWatch(player);
        SlenderModes.setWatch(player, on);
        if (on) {
            SlenderSanity.reset(player);
            SlenderPages.ensureSlenderman(player);     // he has to exist to watch
        }
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent(on ? "slenderman.cmd.watch.on" : "slenderman.cmd.watch.off"), false);
        return 1;
    }

    private static int nightHunt(CommandContext<CommandSourceStack> c, Boolean value, int unused) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        if (value != null) SlenderNightHunt.setOn(player, value);
        c.getSource().sendSuccess(SlenderNightHunt.status(player), false);
        return 1;
    }

    private static int nightHuntNow(CommandContext<CommandSourceStack> c, int stage) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component error = SlenderNightHunt.forceStart(player, stage);
        if (error != null) {
            c.getSource().sendFailure(error);
            return 0;
        }
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.nighthunt.started"), false);
        return 1;
    }

    /** /slender forest spawn: the Slender forest in the nearest suitable coniferous forest around you (flat ground, loaded chunks). */
    private static int forestSpawn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        ForestSystem.SpawnResult result = ForestSystem.commandSpawn(player);
        if (result.ok()) c.getSource().sendSuccess(result.message(), true); else c.getSource().sendFailure(result.message());
        return result.ok() ? 1 : 0;
    }

    private static int forestLocate(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        c.getSource().sendSuccess(ForestSystem.commandLocate(c.getSource().getPlayerOrException()), false);
        return 1;
    }

    private static int kill(CommandContext<CommandSourceStack> c) {
        int count = 0;
        for (ServerLevel level : c.getSource().getServer().getAllLevels()) {
            List<SlendermanEntity> all = new ArrayList<>();
            for (SlendermanEntity s : level.getEntities(EntityTypeTest.forClass(SlendermanEntity.class), e -> true)) all.add(s);
            for (SlendermanEntity s : all) {
                s.discard();
                count++;
            }
        }
        // there is no Slenderman any more: the pages are gone too, and nobody is bound to a Slender forest
        ForestSystem.unbindAll(c.getSource().getServer());
        for (ServerPlayer p : c.getSource().getServer().getPlayerList().getPlayers()) {
            SlenderPages.reset(p);
        }
        final int killed = count;
        c.getSource().sendSuccess(new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.kill.done", killed), true);
        return killed;
    }
}
