package com.example.slenderman;

import net.minecraft.network.chat.Component;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * THE NIGHT HUNT. At night (and in deep caves) Slenderman may come for a player who has NO pages yet, for a short time,
 * and then he leaves again. Everything is server side; the entity only asks this class (stage(), character(), ...).
 *
 *  - Only: survival, difficulty above Peaceful, the overworld, the player has no pages, no manual /slender watch.
 *  - The dice: every "interval" (a quarter of the real night length, +-20 %) a 35 % roll. "Yes" = a hunt is PENDING: he comes as soon as it is calm.
 *    The first roll is one interval after the night began (or the player joined the night); after a hunt there is a pause of one interval;
 *    no rolls during a hunt; at most 2 hunts per night (caves too).
 *  - The hunt lasts nightLength * (1/20 .. 1/4), but at least 45 s and at most 2 min 30 s. The clock starts at his FIRST appearance and
 *    does not stop while he is paused.
 *  - The stage is fixed for the hunt: the first hunt is stage 2; after escapes (a timeout or the dawn) it is 3, 5 or 7 by weights.
 *  - Calm = no friendly (villager, trader, MCA) within 6 blocks and no hostile mob within 8 that hunts the player (or closer than 4).
 *    A hostile mob within 4 blocks makes him vanish (with the teleport cue); he comes back when it is calm again.
 *  - The end: the time is up (he goes passive) or the dawn (he goes passive and the automatic watch starts). Both count as an escape.
 *  - The night length is measured (game ticks per day tick) so that modded long nights give longer intervals and hunts.
 *  - /slender nighthunt on|off|now [stage]  (see SlenderModeCommands).
 * ENABLED = false switches the whole thing off. Everything else can be changed in the constants below.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class SlenderNightHunt {
    public static final boolean ENABLED = true;

    /** the chance of "yes" at every roll. */
    private static final double CHANCE = 0.35D;
    /** the length of a night in ticks at the normal speed (7 minutes), the intervals and hunts follow it. */
    private static final double BASE_NIGHT_TICKS = 8400.0D;
    /** an interval = this part of the night, +-20 %. */
    private static final double INTERVAL_PART = 0.25D;
    /** a hunt = the night * (HUNT_PART_MIN .. HUNT_PART_MAX), but between MIN and MAX ticks. */
    private static final double HUNT_PART_MIN = 0.05D;
    private static final double HUNT_PART_MAX = 0.25D;
    private static final int HUNT_MIN_TICKS = 20 * 45;
    private static final int HUNT_MAX_TICKS = 20 * 150;
    private static final int MAX_PER_NIGHT = 2;
    /** the chance that he comes "angry": right in front of the face (3-4 blocks) instead of at the normal distance of the stage. */
    private static final double ANGRY_CHANCE = 0.25D;
    /** the radius of the "friendly" check and of the hostile checks (blocks). */
    private static final double FRIEND_RADIUS = 6.0D;
    private static final double HOSTILE_RADIUS = 8.0D;
    private static final double HOSTILE_PAUSE_RADIUS = 4.0D;
    /** a cave: no sky light, below this height, for this long. */
    private static final int CAVE_MAX_Y = 50;
    private static final int CAVE_TICKS = 20 * 60 * 3;
    /** the automatic watch after the dawn: the same 15-20 minutes as SlenderAutoWatch. */
    private static final int WATCH_MIN_TICKS = 20 * 60 * 15;
    private static final int WATCH_RANDOM_TICKS = 20 * 60 * 5;
    /** the night: the day time between these two. */
    private static final long NIGHT_FROM = 13000L;
    private static final long NIGHT_TO = 23000L;

    private static final String ROOT = "PlayerPersisted";
    private static final String OFF_KEY = "slenderman_nighthunt_off";
    private static final String ESCAPES_KEY = "slenderman_hunt_escapes";

    private enum Phase { IDLE, PENDING, ACTIVE, PAUSED }

    private static final class St {
        Phase phase = Phase.IDLE;
        long nextRoll = -1L;
        long pendingEnd;
        long huntEnd;
        long duration;
        boolean appeared;
        int stage;
        int character;          // 1 = normal, 2 = angry
        boolean cue;
        boolean forced;
        long caveSince = -1L;
        long nightIndex = -1L;
        int count;
        long lastFear;
    }

    private static final Map<UUID, St> STATES = new HashMap<>();

    private SlenderNightHunt() {}

    // ------------------------------------------------------------------ what the entity asks

    /** > 0 only while a hunt is running AND not paused: the stage he must behave in. */
    public static int stage(Player player) {
        St st = STATES.get(player.getUUID());
        if (st == null || st.phase != Phase.ACTIVE) return 0;
        return SlenderPages.get(player) > 0 ? 0 : st.stage;
    }

    /** how he comes this time: 1 = normal (any point of the circle), 2 = angry (in front of the face). */
    public static int character(Player player) {
        St st = STATES.get(player.getUUID());
        return st == null || st.character == 0 ? 1 : st.character;
    }

    /** true once after a pause began: the entity shows the teleport jumpscare for it. */
    public static boolean consumeCue(Player player) {
        St st = STATES.get(player.getUUID());
        if (st == null || !st.cue) return false;
        st.cue = false;
        return true;
    }

    /** the entity has materialized: the hunt clock starts (the first time) and the ambient music follows the stage. */
    public static void onAppeared(Player player) {
        St st = STATES.get(player.getUUID());
        if (st == null || st.phase != Phase.ACTIVE) return;
        if (!st.appeared) {
            st.appeared = true;
            st.huntEnd = player.level.getGameTime() + st.duration;
        }
        if (player instanceof ServerPlayer sp) {
            SlenderNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new PagesCollectedMessage(st.stage, false));
        }
    }

    // ------------------------------------------------------------------ the flag and the escapes (they survive death / restarts)

    private static CompoundTag tag(Player player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(ROOT)) data.put(ROOT, new CompoundTag());
        return data.getCompound(ROOT);
    }

    public static boolean isOn(Player player) { return !tag(player).getBoolean(OFF_KEY); }

    public static void setOn(Player player, boolean on) {
        tag(player).putBoolean(OFF_KEY, !on);
        if (!on) abort((ServerPlayer) player);
    }

    private static int escapes(Player player) { return tag(player).getInt(ESCAPES_KEY); }

    private static void setEscapes(Player player, int n) { tag(player).putInt(ESCAPES_KEY, n); }

    /** a new life (death): no hunt, the escapes start from zero. */
    public static void onNewLife(Player player) {
        STATES.remove(player.getUUID());
        setEscapes(player, 0);
    }

    /** the first page: the night hunts are over for this life, the escapes start from zero. */
    public static void onFirstPage(Player player) {
        STATES.remove(player.getUUID());
        setEscapes(player, 0);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STATES.remove(event.getEntity().getUUID());
    }

    // ------------------------------------------------------------------ the length of the night

    /** game ticks per day tick (1.0 = the vanilla speed), measured. */
    private static double ratio = 1.0D;
    private static boolean frozen = false;
    private static ServerLevel sampleLevel;
    private static RatioData ratioData;
    private static long lastGame = -1L;
    private static long lastDay = 0L;
    private static double savedRatio = 1.0D;

    /** the ratio is kept in the world, so a restart does not forget a long night. */
    private static final class RatioData extends SavedData {
        double value = 1.0D;

        static RatioData load(CompoundTag tag) {
            RatioData d = new RatioData();
            d.value = tag.contains("ratio") ? tag.getDouble("ratio") : 1.0D;
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putDouble("ratio", this.value);
            return tag;
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.WorldTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || event.side.isClient()) return;
        if (!(event.world instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        if (level != sampleLevel) {
            sampleLevel = level;
            lastGame = -1L;
            try {
                ratioData = level.getDataStorage().computeIfAbsent(RatioData::load, RatioData::new, "slenderman_night_ratio");
                ratio = Mth.clamp(ratioData.value, 0.1D, 20.0D);
            } catch (Throwable t) {
                ratioData = null;
                ratio = 1.0D;
            }
            savedRatio = ratio;
        }
        long game = level.getGameTime();
        if (game % 20L != 0L) return;
        long day = level.getDayTime();
        frozen = !level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        if (lastGame >= 0L && !frozen) {
            long dg = game - lastGame;
            long dd = day - lastDay;
            if (dg > 0L && dd > 0L) {
                double sample = (double) dg / (double) dd;
                // a jump of the time (sleeping, /time set) gives a silly sample: it is skipped
                if (sample >= 0.1D && sample <= 20.0D) {
                    ratio = ratio * 0.8D + sample * 0.2D;
                    if (ratioData != null && Math.abs(ratio - savedRatio) > 0.02D) {
                        savedRatio = ratio;
                        ratioData.value = ratio;
                        ratioData.setDirty();
                    }
                }
            }
        }
        lastGame = game;
        lastDay = day;
    }

    /** the real length of a night in ticks. */
    private static double nightTicks() { return BASE_NIGHT_TICKS * (frozen ? 1.0D : ratio); }

    private static long interval(Player player) {
        return (long) (nightTicks() * INTERVAL_PART * (0.8D + player.getRandom().nextDouble() * 0.4D));
    }

    private static long huntTicks(Player player) {
        double part = HUNT_PART_MIN + player.getRandom().nextDouble() * (HUNT_PART_MAX - HUNT_PART_MIN);
        return (long) Mth.clamp(nightTicks() * part, HUNT_MIN_TICKS, HUNT_MAX_TICKS);
    }

    private static boolean isNight(Level level) {
        long t = level.getDayTime() % 24000L;
        return t >= NIGHT_FROM && t < NIGHT_TO;
    }

    // ------------------------------------------------------------------ the tick

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || !event.side.isServer()) return;
        if (!(event.player instanceof ServerPlayer player) || player.tickCount % 10 != 0) return;
        try {
            tick(player);
        } catch (Throwable t) {
            org.apache.logging.log4j.LogManager.getLogger("slenderman").warn("night hunt tick failed", t);
            STATES.remove(player.getUUID());
        }
    }

    private static boolean eligible(ServerPlayer p, St st) {
        if (!p.isAlive() || p.isSpectator() || SlenderPages.get(p) > 0 || SlenderModes.isManualWatch(p)) return false;
        if (st.forced) return true;                                   // the test command ignores the rest
        if (!isOn(p)) return false;
        if (p.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) return false;
        if (p.level.getDifficulty() == Difficulty.PEACEFUL) return false;
        return p.level.dimension() == Level.OVERWORLD;
    }

    /** the dark time: the night, or a cave (no sky light, low, for 3 minutes). */
    private static boolean dark(ServerPlayer p, St st, long now) {
        if (st.forced) return true;
        boolean cave = p.getY() < CAVE_MAX_Y && p.level.getBrightness(LightLayer.SKY, p.blockPosition()) == 0;
        if (!cave) st.caveSince = -1L;
        else if (st.caveSince < 0L) st.caveSince = now;
        if (isNight(p.level)) return true;
        return cave && now - st.caveSince >= CAVE_TICKS;
    }

    private static void tick(ServerPlayer p) {
        long now = p.level.getGameTime();
        St st = STATES.get(p.getUUID());
        if (st == null) {
            if (!ENABLED) return;
            st = new St();
            STATES.put(p.getUUID(), st);
        }
        if (!eligible(p, st)) {
            if (st.phase != Phase.IDLE) finish(p, st, false, false, false);
            st.nextRoll = -1L;
            st.caveSince = -1L;
            return;
        }
        boolean dark = dark(p, st, now);

        switch (st.phase) {
            case IDLE -> {
                if (!dark) {
                    st.nextRoll = -1L;
                    return;
                }
                long idx = p.level.getDayTime() / 24000L;
                if (st.nightIndex != idx) {
                    st.nightIndex = idx;
                    st.count = 0;
                }
                if (st.count >= MAX_PER_NIGHT) return;
                if (st.nextRoll < 0L) st.nextRoll = now + interval(p);   // the first roll: one interval after the night began
                if (now < st.nextRoll) return;
                st.nextRoll = now + interval(p);
                if (p.getRandom().nextDouble() >= CHANCE) return;
                st.duration = huntTicks(p);
                st.pendingEnd = now + st.duration;
                st.phase = Phase.PENDING;
            }
            case PENDING -> {
                if (!dark) {
                    st.phase = Phase.IDLE;
                    st.nextRoll = -1L;
                    return;
                }
                if (now >= st.pendingEnd) {                  // it never became calm: skipped
                    st.phase = Phase.IDLE;
                    return;
                }
                if (calm(p)) activate(p, st, now, 0);
            }
            case ACTIVE -> {
                if (!dark) {                                 // the dawn
                    finish(p, st, true, true, true);
                    return;
                }
                if (st.appeared && now >= st.huntEnd) {      // the time is up
                    finish(p, st, true, false, true);
                    return;
                }
                if (hostileClose(p)) {                       // a hostile mob came close: he vanishes with the jumpscare
                    st.phase = Phase.PAUSED;
                    st.cue = true;
                    SlenderPages.sync(p);
                    return;
                }
                fears(p, st, now);
            }
            case PAUSED -> {
                if (!dark) {
                    finish(p, st, true, true, false);
                    return;
                }
                if (st.appeared && now >= st.huntEnd) {
                    finish(p, st, true, false, false);
                    return;
                }
                if (calm(p)) {
                    st.character = p.getRandom().nextDouble() < ANGRY_CHANCE ? 2 : 1;
                    st.phase = Phase.ACTIVE;
                }
            }
            default -> { }
        }
    }

    private static void activate(ServerPlayer p, St st, long now, int forcedStage) {
        st.phase = Phase.ACTIVE;
        st.appeared = false;
        st.cue = false;
        st.count++;
        st.stage = forcedStage > 0 ? forcedStage : pickStage(p);
        st.character = p.getRandom().nextDouble() < ANGRY_CHANCE ? 2 : 1;
        if (st.duration <= 0L) st.duration = huntTicks(p);
        SlenderModes.clearAutoWatch(p);                      // the hunt replaces an automatic watch
        SlendermanEntity fresh = SlenderPages.ensureSlenderman(p);
        if (fresh != null) fresh.setInvisible(true);
    }

    private static int pickStage(Player p) {
        int e = escapes(p);
        if (e <= 0) return 2;
        double r = p.getRandom().nextDouble();
        if (e == 1) return r < 0.55D ? 3 : (r < 0.90D ? 5 : 7);
        return r < 0.25D ? 3 : (r < 0.70D ? 5 : 7);
    }

    /** the hunt ends: escape = counts as an escape, dawn = the automatic watch starts, cue = ... (the entity goes passive silently). */
    private static void finish(ServerPlayer p, St st, boolean escape, boolean dawn, boolean unused) {
        boolean wasForced = st.forced;
        boolean ran = st.phase == Phase.ACTIVE || st.phase == Phase.PAUSED;
        st.phase = Phase.IDLE;
        st.cue = false;
        st.forced = false;
        st.appeared = false;
        if (ran) SlenderPages.sync(p);
        if (!ran || wasForced) return;
        long now = p.level.getGameTime();
        st.nextRoll = now + interval(p);                      // the pause after a hunt: a full interval
        if (escape) setEscapes(p, escapes(p) + 1);
        if (dawn && SlenderPages.get(p) <= 0) {
            SlenderModes.startAutoWatch(p, WATCH_MIN_TICKS + p.getRandom().nextInt(WATCH_RANDOM_TICKS + 1));
            SlenderSanity.reset(p);
            SlenderPages.ensureSlenderman(p);
        }
    }

    private static void abort(ServerPlayer p) {
        St st = STATES.get(p.getUUID());
        if (st != null && st.phase != Phase.IDLE) finish(p, st, false, false, false);
    }

    // ------------------------------------------------------------------ the test command

    /** /slender nighthunt now [stage]: starts a hunt at once (no night, no dice, no calm needed). Returns null if all is well, else the reason. */
    public static Component forceStart(ServerPlayer p, int stage) {
        if (SlenderModes.isManualWatch(p)) return new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.nighthunt.err_watch");
        if (SlenderPages.get(p) > 0) return new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.nighthunt.err_pages");
        St st = STATES.computeIfAbsent(p.getUUID(), k -> new St());
        if (st.phase == Phase.ACTIVE || st.phase == Phase.PAUSED) return new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.nighthunt.err_active");
        st.forced = true;
        st.duration = huntTicks(p);
        activate(p, st, p.level.getGameTime(), stage);
        return null;
    }

    /** a short text for /slender nighthunt. */
    public static Component status(Player p) {
        St st = STATES.get(p.getUUID());
        String phase = st == null ? "IDLE" : st.phase.name();
        return new net.minecraft.network.chat.TranslatableComponent("slenderman.cmd.nighthunt.status",
                new net.minecraft.network.chat.TranslatableComponent(isOn(p) ? "slenderman.cmd.on" : "slenderman.cmd.off"), phase,
                escapes(p), Math.round(nightTicks() / 20.0D));
    }

    // ------------------------------------------------------------------ calm checks

    private static boolean isFriendly(Entity e) {
        if (e instanceof AbstractVillager) return true;
        try {
            return "mca".equals(Registry.ENTITY_TYPE.getKey(e.getType()).getNamespace());
        } catch (Throwable t) {
            return false;
        }
    }

    /** no friendly within 6 blocks, no hostile within 8 that targets the player, none closer than 4. */
    private static boolean calm(ServerPlayer p) {
        AABB box = p.getBoundingBox().inflate(HOSTILE_RADIUS);
        List<Entity> list = p.level.getEntities(p, box, Entity::isAlive);
        for (Entity e : list) {
            double d = e.distanceTo(p);
            if (isFriendly(e) && d <= FRIEND_RADIUS) return false;
            if (e instanceof Enemy && !(e instanceof SlendermanEntity)) {
                if (d < HOSTILE_PAUSE_RADIUS) return false;
                if (d <= HOSTILE_RADIUS && e instanceof Mob m && m.getTarget() == p) return false;
            }
        }
        return true;
    }

    /** any hostile mob within 4 blocks. */
    private static boolean hostileClose(ServerPlayer p) {
        AABB box = p.getBoundingBox().inflate(HOSTILE_PAUSE_RADIUS);
        List<Entity> list = p.level.getEntities(p, box, Entity::isAlive);
        for (Entity e : list) {
            if (e instanceof Enemy && !(e instanceof SlendermanEntity) && e.distanceTo(p) < HOSTILE_PAUSE_RADIUS) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the villagers hide (like at a bell)

    /** every 5 seconds: villagers (and MCA people) near a visible Slenderman get the "heard the bell" memory and hide. */
    private static void fears(ServerPlayer p, St st, long now) {
        if (!st.appeared || now - st.lastFear < 100L) return;
        st.lastFear = now;
        List<SlendermanEntity> slenders = p.level.getEntitiesOfClass(SlendermanEntity.class, p.getBoundingBox().inflate(128.0D));
        for (SlendermanEntity s : slenders) {
            if (s.isInvisible()) continue;
            List<LivingEntity> people = p.level.getEntitiesOfClass(LivingEntity.class, s.getBoundingBox().inflate(40.0D),
                    e -> e.isAlive() && (e instanceof Villager || (!(e instanceof Player) && isMca(e))));
            for (LivingEntity v : people) {
                try {
                    v.getBrain().setMemory(MemoryModuleType.HEARD_BELL_TIME, Long.valueOf(now));
                } catch (Throwable ignored) {
                    // an entity without such a memory: it just does not hide
                }
            }
        }
    }

    private static boolean isMca(Entity e) {
        try {
            return "mca".equals(Registry.ENTITY_TYPE.getKey(e.getType()).getNamespace());
        } catch (Throwable t) {
            return false;
        }
    }
}
