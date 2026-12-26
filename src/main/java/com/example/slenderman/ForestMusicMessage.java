package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: the player is in the Slender forest now: play the forest music (Tainted 1, then Tainted 2 in a loop that fades out). */
public class ForestMusicMessage {
    public ForestMusicMessage() {}

    public static void encode(ForestMusicMessage m, FriendlyByteBuf buf) {}

    public static ForestMusicMessage decode(FriendlyByteBuf buf) { return new ForestMusicMessage(); }

    public static void handle(ForestMusicMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.example.slenderman.client.ForestMusic::start));
        ctx.get().setPacketHandled(true);
    }
}
