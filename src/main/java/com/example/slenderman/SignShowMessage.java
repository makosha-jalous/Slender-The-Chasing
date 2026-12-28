package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: the player has taken the Oakside sign: show its picture on a black screen. */
public class SignShowMessage {
    public SignShowMessage() {}

    public static void encode(SignShowMessage m, FriendlyByteBuf buf) {}

    public static SignShowMessage decode(FriendlyByteBuf buf) { return new SignShowMessage(); }

    public static void handle(SignShowMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.example.slenderman.client.SignScreen::open));
        ctx.get().setPacketHandled(true);
    }
}
