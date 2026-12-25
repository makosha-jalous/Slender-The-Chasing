package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: show a hint in the place of the pages text, in the font of the mod (empty text = "Someone is chasing you."). */
public class SlenderHintMessage {
    private final String text;

    public SlenderHintMessage() { this(""); }

    /** a hint with its own text (English, like all the hints of the mod). */
    public SlenderHintMessage(String text) { this.text = text; }

    public static void encode(SlenderHintMessage m, FriendlyByteBuf buf) { buf.writeUtf(m.text, 200); }

    public static SlenderHintMessage decode(FriendlyByteBuf buf) {
        return new SlenderHintMessage(buf.readUtf(200));
    }

    public static void handle(SlenderHintMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (m.text.isEmpty()) com.example.slenderman.client.PageHud.showHint();
            else com.example.slenderman.client.PageHud.showText(m.text);
        }));
        ctx.get().setPacketHandled(true);
    }
}
