package com.example.slenderman;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Skeletons (and the wandering trader) are afraid of Slenderman: they run away from him (16 blocks) and forget their target. */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderMobFear {
    private SlenderMobFear() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinWorldEvent event) {
        if (event.getWorld().isClientSide()) return;
        if (event.getEntity() instanceof AbstractSkeleton || event.getEntity() instanceof WanderingTrader) {
            PathfinderMob mob = (PathfinderMob) event.getEntity();
            mob.goalSelector.addGoal(1, new FearGoal(mob));
        }
    }

    private static final class FearGoal extends AvoidEntityGoal<SlendermanEntity> {
        FearGoal(PathfinderMob mob) {
            super(mob, SlendermanEntity.class, 16.0F, 1.2D, 1.5D);
        }

        @Override
        public boolean canUse() {
            boolean use = super.canUse();
            if (use && this.toAvoid != null && this.toAvoid.isInvisible()) return false;   // parked far away: no fear
            if (use) this.mob.setTarget(null);
            return use;
        }

        @Override
        public void tick() {
            super.tick();
            this.mob.setTarget(null);
        }
    }
}
