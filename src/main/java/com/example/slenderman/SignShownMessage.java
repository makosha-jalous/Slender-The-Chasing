package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** client -> server: the picture of the sign is closed, the achievement may come. (The server checks that the sign was really taken.) */
public class SignShownMessage {
    public SignShownMessage() {}

    public static void encode(SignShownMessage m, FriendlyByteBuf buf) {}

    public static SignShownMessage decode(FriendlyByteBuf buf) { return new SignShownMessage(); }

    public static void handle(SignShownMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) SlenderSign.shown(player);
        });
        ctx.get().setPacketHandled(true);
    }
}
