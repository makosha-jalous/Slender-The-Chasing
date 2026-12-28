package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: the achievement "I'm free" was just earned: show its card (the picture, the title, the experience). */
public class FreeAchievementMessage {
    /** 0 = "I'm free", 1 = the Oakside sign. */
    public final int kind;

    public FreeAchievementMessage() { this(0); }

    public FreeAchievementMessage(int kind) { this.kind = kind; }

    public static void encode(FreeAchievementMessage m, FriendlyByteBuf buf) { buf.writeVarInt(m.kind); }

    public static FreeAchievementMessage decode(FriendlyByteBuf buf) { return new FreeAchievementMessage(buf.readVarInt()); }

    public static void handle(FreeAchievementMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.example.slenderman.client.FreeAchievement.start(m.kind)));
        ctx.get().setPacketHandled(true);
    }
}
