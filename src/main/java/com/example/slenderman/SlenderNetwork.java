package com.example.slenderman;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/** The one network channel of the Slenderman mod (server -> client messages). */
public final class SlenderNetwork {
    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlendermanMod.ID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private SlenderNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, PagesCollectedMessage.class,
                PagesCollectedMessage::encode, PagesCollectedMessage::decode, PagesCollectedMessage::handle);
        CHANNEL.registerMessage(1, SlenderFinaleMessage.class,
                SlenderFinaleMessage::encode, SlenderFinaleMessage::decode, SlenderFinaleMessage::handle);
        CHANNEL.registerMessage(2, SlenderHintMessage.class,
                SlenderHintMessage::encode, SlenderHintMessage::decode, SlenderHintMessage::handle);
        CHANNEL.registerMessage(3, ForestMusicMessage.class,
                ForestMusicMessage::encode, ForestMusicMessage::decode, ForestMusicMessage::handle);
        CHANNEL.registerMessage(4, FreeAchievementMessage.class,
                FreeAchievementMessage::encode, FreeAchievementMessage::decode, FreeAchievementMessage::handle);
        CHANNEL.registerMessage(5, SignShowMessage.class,
                SignShowMessage::encode, SignShowMessage::decode, SignShowMessage::handle);
        CHANNEL.registerMessage(6, SignShownMessage.class,
                SignShownMessage::encode, SignShownMessage::decode, SignShownMessage::handle);
    }
}
