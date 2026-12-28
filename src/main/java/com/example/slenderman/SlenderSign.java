package com.example.slenderman;

import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * The server side of the Oakside Park sign: placing it (command), taking it (the presentation on the client), the achievement.
 * Order: the player takes the sign -> "pending" flag + the client shows the picture -> the click on the screen -> the client says
 * "done" -> the achievement "sign" (50 XP) and its card. If the player leaves during the picture, the achievement comes at the next login.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderSign {
    private static final String PENDING = "slenderman_sign_pending";
    private static final ResourceLocation ADVANCEMENT = new ResourceLocation(SlendermanMod.ID, "sign");
    /** /slender sign set|remove look at signs within this many blocks of the player. */
    private static final double SEARCH = 96.0D;

    private SlenderSign() {}

    /** the player has taken the sign. */
    public static void collect(ServerPlayer player) {
        if (isDone(player)) return;
        player.getPersistentData().putBoolean(PENDING, true);
        SlenderNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SignShowMessage());
    }

    /** the client closed the picture. */
    public static void shown(ServerPlayer player) {
        if (!player.getPersistentData().getBoolean(PENDING)) return;
        player.getPersistentData().remove(PENDING);
        award(player);
    }

    private static boolean isDone(ServerPlayer player) {
        Advancement adv = player.server.getAdvancements().getAdvancement(ADVANCEMENT);
        return adv != null && player.getAdvancements().getOrStartProgress(adv).isDone();
    }

    private static void award(ServerPlayer player) {
        Advancement adv = player.server.getAdvancements().getAdvancement(ADVANCEMENT);
        if (adv == null) return;
        AdvancementProgress progress = player.getAdvancements().getOrStartProgress(adv);
        if (progress.isDone()) return;
        for (String criterion : progress.getRemainingCriteria()) player.getAdvancements().award(adv, criterion);
        SlenderNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new FreeAchievementMessage(1));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && player.getPersistentData().getBoolean(PENDING)) {
            player.getPersistentData().remove(PENDING);
            award(player);
        }
    }

    // ---------------------------------------------------------------- the command

    /** /slender sign set: the sign hangs on the wall the player looks at (6 blocks), the middle of it at the point he looks at. Returns 0 when it did not work. */
    public static int place(ServerPlayer player) {
        HitResult hit = player.pick(6.0D, 1.0F, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return -1;
        Direction face = block.getDirection();
        if (!face.getAxis().isHorizontal()) return -2;
        removeAround(player);
        Vec3 at = block.getLocation();
        SlenderSignEntity sign = new SlenderSignEntity(SlendermanMod.SIGN.get(), player.level);
        sign.setup(face);
        sign.setPos(at.x + face.getStepX() * SlenderSignEntity.OFFSET, at.y, at.z + face.getStepZ() * SlenderSignEntity.OFFSET);
        player.level.addFreshEntity(sign);
        // inside a Slender forest: tell where the sign is relative to the forest (this goes into the mod: data/slenderman/forest_sign.txt)
        if (player.level instanceof net.minecraft.server.level.ServerLevel sl) {
            for (ForestData.Inst inst : ForestData.get(sl).insts.values()) {
                double[] rel = ForestMap.relative(inst.origin, sign.getX(), sign.getY(), sign.getZ());
                if (rel != null) {
                    String line = String.format(java.util.Locale.ROOT, "%.3f %.3f %.3f %s", rel[0], rel[1], rel[2], face.getName().toUpperCase(java.util.Locale.ROOT));
                    player.sendMessage(new net.minecraft.network.chat.TranslatableComponent("slenderman.sign.relative", line), net.minecraft.Util.NIL_UUID);
                    break;
                }
            }
        }
        return 1;
    }

    /** removes every loaded sign near the player; returns how many. */
    public static int removeAround(ServerPlayer player) {
        AABB box = player.getBoundingBox().inflate(SEARCH);
        int n = 0;
        for (SlenderSignEntity old : player.level.getEntitiesOfClass(SlenderSignEntity.class, box)) {
            old.discard();
            n++;
        }
        return n;
    }
}
