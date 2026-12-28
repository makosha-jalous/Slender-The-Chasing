package com.example.slenderman;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * No mob spawns by itself inside the Slender forest (the whole map, from a little under it to above the tree tops): no animals, no monsters,
 * nothing. Mobs can only be put there by hand (spawn egg, command, dispenser ...): those do not go through this check.
 * Chunk generation is skipped on purpose (the forest is not placed yet then, and the world generator thread must not read the saved data).
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class ForestNoMobs {
    private ForestNoMobs() {}

    @SubscribeEvent
    public static void onCheckSpawn(MobSpawnEvent.PositionCheck event) {
        MobSpawnType type = event.getSpawnType();
        if (type == null) return;
        // only the "by itself" kinds are stopped
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.SPAWNER && type != MobSpawnType.PATROL
                && type != MobSpawnType.REINFORCEMENT && type != MobSpawnType.EVENT && type != MobSpawnType.JOCKEY) return;
        ServerLevelAccessor accessor = event.getLevel();   // 1.20: already a ServerLevelAccessor
        ServerLevel level = accessor.getLevel();
        if (level.dimension() != Level.OVERWORLD) return;
        ForestData data = ForestData.get(level);
        if (data.insts.isEmpty()) return;
        for (ForestData.Inst inst : data.insts.values()) {
            double[] rel = ForestMap.relative(inst.origin, event.getX(), event.getY(), event.getZ());
            if (rel != null && rel[1] >= -ForestMap.SKIRT_DEPTH && rel[1] < ForestMap.H + ForestMap.CLEAR_ABOVE + 8) {
                event.setResult(Event.Result.DENY);
                return;
            }
        }
    }
}
