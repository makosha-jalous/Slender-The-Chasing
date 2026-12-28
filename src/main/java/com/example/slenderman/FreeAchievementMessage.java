package com.example.slenderman;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> client: the achievement "I'm free" was just earned: show its card (the picture, the title, the experience). */
public class FreeAchievementMessage {
    public FreeAchievementMessage() {}

    public static void encode(FreeAchievementMessage m, FriendlyByteBuf buf) {}

    public static FreeAchievementMessage decode(FriendlyByteBuf buf) { return new FreeAchievementMessage(); }

    public static void handle(FreeAchievementMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.example.slenderman.client.FreeAchievement::start));
        ctx.get().setPacketHandled(true);
    }
}
