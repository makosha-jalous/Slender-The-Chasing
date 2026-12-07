package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: show "Someone is chasing you." in the place of the pages text (no payload). */
public class SlenderHintMessage {
    public SlenderHintMessage() {}

    public static void encode(SlenderHintMessage m, FriendlyByteBuf buf) {}

    public static SlenderHintMessage decode(FriendlyByteBuf buf) {
        return new SlenderHintMessage();
    }

    public static void handle(SlenderHintMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            com.example.slenderman.client.PageHud.showHint();
        }));
        ctx.get().setPacketHandled(true);
    }
}
