package com.example.slenderman;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The Slender forest: ONE big map (ForestMap, 304 x 304 blocks) that appears in coniferous (taiga) forests and holds the 8 pages.
 *
 * Not a vanilla structure (those are cut at 128 blocks from the start), it is put into the world by us, chunk by chunk, when
 * the chunk is loaded:
 *  - the world is cut into cells of CELL_CHUNKS x CELL_CHUNKS chunks (about one kilometre); every cell has ONE candidate spot,
 *    decided from the world seed. It becomes a forest if the spot is a taiga and the ground is flat enough
 *    (the heights of the loaded chunks differ by at most FLAT_TOLERANCE blocks, hardly any water);
 *  - /slender forest spawn makes one in the nearest suitable spot around the player (the chunks there have to be loaded).
 *
 * The rules (survival / adventure players only, not for God Mode):
 *  - a player who goes deep into the forest is BOUND to it;
 *  - a bound player outside the forest loses sanity fast and dies;
 *  - a bound player who dies comes back to life somewhere INSIDE the forest and the pages are hung up again at random places;
 *  - the 8th page ends the binding (the escape brings him home: bed or world spawn, SlenderFinale) and re-rolls the pages.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public final class ForestSystem {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final boolean ENABLED = true;
    /** the size of a cell of the grid (chunks): one candidate spot per cell. Bigger = rarer. 64 chunks = 1024 blocks. */
    public static final int CELL_CHUNKS = 64;
    /** the candidate centre is at least this far (chunks) from the edge of its cell, so two forests never touch. */
    public static final int CELL_MARGIN = 10;
    /** the highest and the lowest ground of the 49 test points may differ by this much (blocks). */
    public static final int FLAT_TOLERANCE = 24;
    /** at least this many of the 49 test points must lie in loaded chunks to decide. */
    public static final int MIN_SAMPLES = 20;
    /** natural forests: at least this many of the 9 biome points must be taiga, and at most this share (%) of the ground points may be water. */
    public static final int MIN_TAIGA_POINTS = 3;
    public static final int MAX_WATER_PERCENT = 60;
    /** centres of two forests are at least this far apart (blocks). */
    public static final int MIN_GAP = 340;
    /** how far around the player /slender forest spawn looks (blocks). */
    public static final int SPAWN_SEARCH_RADIUS = 640;
    /** a player is bound when he is this deep (blocks) inside the forest; he is "outside" 4 blocks beyond its edge. */
    public static final int BIND_DEPTH = 6;
    public static final int EDGE_GRACE = 4;
    /** sanity loss per second outside the forest (a bound player): death in a few seconds. */
    public static final float DRAIN_PER_SECOND = 25.0F;
    /** how many chunks of the map are put in per run (every 4 ticks). */
    public static final int CHUNKS_PER_RUN = 3;
    /** the player must be inside this many chunks of a chunk for the chunk to be built (the view distance, more or less). */
    public static final int BUILD_RADIUS_CHUNKS = 14;
    private static final long SALT = 0x51E4D3A9L;

    /** shown (once per attempt to leave) in the place of the pages text. */
    public static final String LEAVE_HINT = "Something is pulling you back.";

    private static int tick;
    private static final Set<UUID> PENDING_RESPAWN = new HashSet<>();
    private static final Set<UUID> DRAINING = new HashSet<>();

    private ForestSystem() {}

    // ------------------------------------------------------------------ events

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        ServerLevel level = server.overworld();
        tick++;
        try {
            ForestData data = ForestData.get(level);
            if (!PENDING_RESPAWN.isEmpty()) processRespawns(server, level, data);
            if (tick % 4 == 0 && !data.insts.isEmpty()) buildNearPlayers(level, data);
            if (tick % 10 == 0 && !data.insts.isEmpty()) applyRules(server, level, data);
            if (tick % 20 == 0 && !data.insts.isEmpty()) pages(level, data);
            if (tick % 100 == 0) discover(level, data);
        } catch (RuntimeException e) {
            LOGGER.error("Slender forest: an error (the forest is skipped this tick)", e);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!ENABLED || event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer p)) return;
        ServerLevel level = p.server.overworld();
        ForestData data = ForestData.get(level);
        Long id = data.bound.get(p.getUUID());
        if (id == null) return;
        if (p.isCreative() || p.isSpectator() || SlenderModes.isGod(p)) {
            data.bound.remove(p.getUUID());
            data.setDirty();
            return;
        }
        ForestData.Inst inst = data.insts.get(id);
        if (inst == null) {
            data.bound.remove(p.getUUID());
            data.setDirty();
            return;
        }
        // a new awakening: the pages are hung up again at other places; he starts inside the forest
        newAwakening(data, inst);
        PENDING_RESPAWN.add(p.getUUID());
    }

    /** the 8th page: the player is free (the escape takes him home), the forest hangs new pages for the next one. */
    public static void onEscape(ServerPlayer p) {
        if (!ENABLED) return;
        ServerLevel level = p.server.overworld();
        ForestData data = ForestData.get(level);
        Long id = data.bound.remove(p.getUUID());
        DRAINING.remove(p.getUUID());
        if (id == null) return;
        data.setDirty();
        ForestData.Inst inst = data.insts.get(id);
        if (inst != null) newAwakening(data, inst);
    }

    /** /slender kill: nobody is bound any more. */
    public static void unbindAll(MinecraftServer server) {
        ForestData data = ForestData.get(server.overworld());
        if (!data.bound.isEmpty()) {
            data.bound.clear();
            data.setDirty();
        }
        DRAINING.clear();
        PENDING_RESPAWN.clear();
    }

    private static void newAwakening(ForestData data, ForestData.Inst inst) {
        inst.epoch++;
        inst.spawned.clear();
        data.setDirty();
    }

    // ------------------------------------------------------------------ building the map

    private static boolean overlapsBox(ForestData.Inst i, ChunkPos cp) {
        return cp.getMaxBlockX() >= i.origin.getX() && cp.getMinBlockX() < i.origin.getX() + ForestMap.W
                && cp.getMaxBlockZ() >= i.origin.getZ() && cp.getMinBlockZ() < i.origin.getZ() + ForestMap.L;
    }

    private static void buildNearPlayers(ServerLevel level, ForestData data) {
        int budget = CHUNKS_PER_RUN;

        for (ServerPlayer p : level.players()) {
            int pcx = p.blockPosition().getX() >> 4;
            int pcz = p.blockPosition().getZ() >> 4;

            for (ForestData.Inst inst : data.insts.values()) {
                int minCx = inst.origin.getX() >> 4;
                int maxCx = (inst.origin.getX() + ForestMap.W - 1) >> 4;
                int minCz = inst.origin.getZ() >> 4;
                int maxCz = (inst.origin.getZ() + ForestMap.L - 1) >> 4;

                // Build the chunks closest to the player first. The previous
                // x-then-z scan started at a corner of the map, so the player
                // could stand in the centre and see empty terrain for a long time.
                List<ChunkPos> candidates = new ArrayList<>();
                int fromX = Math.max(minCx, pcx - BUILD_RADIUS_CHUNKS);
                int toX = Math.min(maxCx, pcx + BUILD_RADIUS_CHUNKS);
                int fromZ = Math.max(minCz, pcz - BUILD_RADIUS_CHUNKS);
                int toZ = Math.min(maxCz, pcz + BUILD_RADIUS_CHUNKS);

                for (int cx = fromX; cx <= toX; cx++) {
                    for (int cz = fromZ; cz <= toZ; cz++) {
                        candidates.add(new ChunkPos(cx, cz));
                    }
                }

                candidates.sort(Comparator.comparingLong(cp -> {
                    long dx = (long) cp.x - pcx;
                    long dz = (long) cp.z - pcz;
                    return dx * dx + dz * dz;
                }));

                for (ChunkPos cp : candidates) {
                    long key = ChunkPos.asLong(cp.x, cp.z);
                    if (inst.placed.contains(key)) continue;

                    // Do not force-load the whole 304x304 map. Only place blocks
                    // in chunks that Minecraft has already loaded around a player.
                    if (level.getChunkSource().getChunkNow(cp.x, cp.z) == null) continue;

                    ForestMap.placeChunk(level, inst.origin, cp, true);
                    inst.placed.add(key);
                    data.setDirty();

                    if (--budget <= 0) return;
                }
            }
        }
    }

    /** makes sure this chunk of the forest is built (the chunk is loaded if it is not): for the respawn inside. */
    private static void ensureBuilt(ServerLevel level, ForestData data, ForestData.Inst inst, int cx, int cz) {
        long key = ChunkPos.asLong(cx, cz);
        if (inst.placed.contains(key)) return;
        level.getChunk(cx, cz);                      // loads or makes it
        ForestMap.placeChunk(level, inst.origin, new ChunkPos(cx, cz), true);
        inst.placed.add(key);
        data.setDirty();
    }

    // ------------------------------------------------------------------ the pages

    private static void pages(ServerLevel level, ForestData data) {
        for (ForestData.Inst inst : data.insts.values()) {
            AABB box = boxOf(inst);
            boolean near = false;
            for (ServerPlayer p : level.players()) {
                if (box.inflate(160.0D, 400.0D, 160.0D).contains(p.position())) { near = true; break; }
            }
            if (!near) continue;
            // pages of an older awakening are taken down (the ones in loaded chunks; the others go when they load)
            for (SlenderPageEntity old : level.getEntitiesOfClass(SlenderPageEntity.class, box,
                    e -> e.getForestId() == inst.id() && e.getForestEpoch() != inst.epoch)) {
                old.discard();
            }
            List<int[]> pick = ForestMap.pickPages(inst.id() * 131L + inst.epoch);
            for (int[] pair : pick) {
                int slotIndex = pair[0];
                if (inst.spawned.contains(slotIndex)) continue;
                ForestMap.Slot slot = ForestMap.slots().get(slotIndex);
                BlockPos frame = inst.origin.offset(slot.x(), slot.y(), slot.z());
                int cx = frame.getX() >> 4, cz = frame.getZ() >> 4;
                if (!inst.placed.contains(ChunkPos.asLong(cx, cz)) || level.getChunkSource().getChunkNow(cx, cz) == null) continue;
                Direction face = slot.face();
                if (face.getAxis().isVertical()) {      // only walls
                    inst.spawned.add(slotIndex);
                    continue;
                }
                BlockPos support = frame.relative(face.getOpposite());
                double dist = 0.5D + SlenderPageEntity.OFFSET;
                double x = support.getX() + 0.5D + face.getStepX() * dist;
                double y = support.getY() + 0.5D;
                double z = support.getZ() + 0.5D + face.getStepZ() * dist;
                SlenderPageEntity sheet = new SlenderPageEntity(SlendermanMod.PAGE.get(), level);
                float tilt = (level.random.nextFloat() * 2.0F - 1.0F) * SlenderPageEntity.MAX_TILT;
                sheet.setup(pair[1], face, tilt);
                sheet.setPos(x, y, z);
                sheet.setForest(inst.id(), inst.epoch);
                level.addFreshEntity(sheet);
                inst.spawned.add(slotIndex);
                data.setDirty();
            }
        }
    }

    private static AABB boxOf(ForestData.Inst i) {
        return new AABB(i.origin.getX(), i.origin.getY() - ForestMap.SKIRT_DEPTH, i.origin.getZ(),
                i.origin.getX() + ForestMap.W, i.origin.getY() + ForestMap.H + ForestMap.CLEAR_ABOVE, i.origin.getZ() + ForestMap.L);
    }

    // ------------------------------------------------------------------ the rules of the forest

    /** inside the forest: x/z inside its square (grown by "grow" blocks), and not far above or below it. */
    private static boolean inside(ForestData.Inst i, Vec3 p, double grow) {
        return p.x >= i.origin.getX() - grow && p.x < i.origin.getX() + ForestMap.W + grow
                && p.z >= i.origin.getZ() - grow && p.z < i.origin.getZ() + ForestMap.L + grow
                && p.y >= i.origin.getY() - 80.0D && p.y <= i.origin.getY() + ForestMap.H + 120.0D;
    }

    private static void applyRules(MinecraftServer server, ServerLevel level, ForestData data) {
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isCreative() || p.isSpectator() || SlenderModes.isGod(p) || SlenderFinale.active(p)) continue;
            Long id = data.bound.get(p.getUUID());
            if (id == null) {
                if (SlenderPages.get(p) >= SlenderPages.TOTAL) continue;
                for (ForestData.Inst inst : data.insts.values()) {
                    if (inside(inst, p.position(), -BIND_DEPTH)) {
                        data.bound.put(p.getUUID(), inst.id());
                        data.setDirty();
                        break;
                    }
                }
                continue;
            }
            ForestData.Inst inst = data.insts.get(id);
            if (inst == null) {
                data.bound.remove(p.getUUID());
                data.setDirty();
                continue;
            }
            if (inside(inst, p.position(), EDGE_GRACE)) {
                DRAINING.remove(p.getUUID());
                continue;
            }
            // outside: the sanity falls fast, then death
            if (DRAINING.add(p.getUUID())) {
                SlenderPages.ensureSlenderman(p);      // he has to exist so the screen shows it
                // the hint in the font of the mod, always in English like the other hints ("Someone is chasing you.")
                SlenderNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new SlenderHintMessage(LEAVE_HINT));
            }
            float now = SlenderSanity.get(p) + DRAIN_PER_SECOND * 0.5F;           // this runs every 10 ticks
            SlenderSanity.set(p, now);
            if (now >= SlenderSanity.MAX) {
                DRAINING.remove(p.getUUID());
                p.hurt(DamageSource.OUT_OF_WORLD, 1000.0F);
            }
        }
    }

    private static void processRespawns(MinecraftServer server, ServerLevel level, ForestData data) {
        List<UUID> done = new ArrayList<>();
        for (UUID u : PENDING_RESPAWN) {
            ServerPlayer p = server.getPlayerList().getPlayer(u);
            Long id = data.bound.get(u);
            ForestData.Inst inst = id == null ? null : data.insts.get(id);
            if (p == null || inst == null) { done.add(u); continue; }
            if (p.isDeadOrDying()) continue;
            Vec3 spot = pickSpot(level, data, inst);
            p.teleportTo(level, spot.x, spot.y, spot.z, level.random.nextFloat() * 360.0F, 0.0F);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0.0F;
            done.add(u);
        }
        PENDING_RESPAWN.removeAll(done);
    }

    /** a random place on the ground inside the forest (not in water, not on a roof of leaves), away from the edge. */
    private static Vec3 pickSpot(ServerLevel level, ForestData data, ForestData.Inst inst) {
        Random r = new Random();
        for (int attempt = 0; attempt < 40; attempt++) {
            int x = inst.origin.getX() + 30 + r.nextInt(ForestMap.W - 60);
            int z = inst.origin.getZ() + 30 + r.nextInt(ForestMap.L - 60);
            ensureBuilt(level, data, inst, x >> 4, z >> 4);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos feet = new BlockPos(x, y, z);
            BlockState below = level.getBlockState(feet.below());
            if (below.getCollisionShape(level, feet.below()).isEmpty() || !below.getFluidState().isEmpty()) continue;
            if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) continue;
            if (!level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) continue;
            return new Vec3(x + 0.5D, y, z + 0.5D);
        }
        int x = inst.origin.getX() + ForestMap.W / 2, z = inst.origin.getZ() + ForestMap.L / 2;
        ensureBuilt(level, data, inst, x >> 4, z >> 4);
        return new Vec3(x + 0.5D, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z + 0.5D);
    }

    // ------------------------------------------------------------------ where forests are

    /** the result of looking at a spot: decided = false means "not enough chunks are loaded yet, ask again later". */
    private record Eval(boolean decided, BlockPos origin) {}

    /** taiga around the centre and flat ground in the loaded chunks under the 304 x 304 square. */
    private static Eval evaluate(ServerLevel level, int centerX, int centerZ, int minTaiga, int tolerance, int maxWaterPercent, int minSamples) {
        int ox = centerX - ForestMap.W / 2, oz = centerZ - ForestMap.L / 2;
        int taiga = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (level.getBiome(new BlockPos(centerX + dx * 100, 64, centerZ + dz * 100)).is(BiomeTags.IS_TAIGA)) taiga++;
            }
        }
        if (taiga < minTaiga) return new Eval(true, null);
        int[] hs = new int[49];
        int n = 0, water = 0;
        for (int i = 0; i < 7; i++) {
            for (int j = 0; j < 7; j++) {
                int x = ox + 8 + i * (ForestMap.W - 16) / 6, z = oz + 8 + j * (ForestMap.L - 16) / 6;
                LevelChunk ch = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (ch == null) continue;
                int top = ch.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (!ch.getBlockState(new BlockPos(x, top - 1, z)).getFluidState().isEmpty()) water++;
                hs[n++] = top;
            }
        }
        if (n < minSamples) return new Eval(false, null);
        if (water * 100 > n * maxWaterPercent) return new Eval(true, null);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) { min = Math.min(min, hs[i]); max = Math.max(max, hs[i]); }
        if (max - min > tolerance) return new Eval(true, null);
        int[] sorted = java.util.Arrays.copyOf(hs, n);
        java.util.Arrays.sort(sorted);
        return new Eval(true, new BlockPos(ox, sorted[n / 2] - ForestMap.SURFACE_REL, oz));
    }

    private static boolean tooClose(ForestData data, int centerX, int centerZ) {
        for (ForestData.Inst i : data.insts.values()) {
            double dx = i.origin.getX() + ForestMap.W / 2.0D - centerX, dz = i.origin.getZ() + ForestMap.L / 2.0D - centerZ;
            if (dx * dx + dz * dz < (double) MIN_GAP * MIN_GAP) return true;
        }
        return false;
    }

    /** every 5 s: for the cells near a player, decide (once) whether a forest is there. One cell per run. */
    private static void discover(ServerLevel level, ForestData data) {
        for (ServerPlayer p : level.players()) {
            int cellX = Math.floorDiv(p.blockPosition().getX() >> 4, CELL_CHUNKS);
            int cellZ = Math.floorDiv(p.blockPosition().getZ() >> 4, CELL_CHUNKS);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int cx = cellX + dx, cz = cellZ + dz;
                    long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
                    if (data.cells.containsKey(key)) continue;
                    Random r = new Random(level.getSeed() ^ (cx * 341873128712L) ^ (cz * 132897987541L) ^ SALT);
                    int chunkX = cx * CELL_CHUNKS + CELL_MARGIN + r.nextInt(CELL_CHUNKS - 2 * CELL_MARGIN);
                    int chunkZ = cz * CELL_CHUNKS + CELL_MARGIN + r.nextInt(CELL_CHUNKS - 2 * CELL_MARGIN);
                    int centerX = chunkX * 16 + 8, centerZ = chunkZ * 16 + 8;
                    double ddx = centerX - p.getX(), ddz = centerZ - p.getZ();
                    if (ddx * ddx + ddz * ddz > 220.0D * 220.0D) continue;        // chunks there are probably not loaded
                    if (tooClose(data, centerX, centerZ)) {
                        data.cells.put(key, ForestData.NONE);
                        data.setDirty();
                        continue;
                    }
                    Eval e = evaluate(level, centerX, centerZ, MIN_TAIGA_POINTS, FLAT_TOLERANCE, MAX_WATER_PERCENT, MIN_SAMPLES);
                    if (!e.decided()) continue;
                    if (e.origin() == null) {
                        data.cells.put(key, ForestData.NONE);
                    } else {
                        data.cells.put(key, e.origin().asLong());
                        data.add(e.origin());
                    }
                    data.setDirty();
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ the commands

    /** /slender forest spawn: a forest in the nearest suitable taiga around the player (in the chunks that are loaded). */
    public record SpawnResult(boolean ok, Component message) {}

    public static SpawnResult commandSpawn(ServerPlayer player) {
        ServerLevel level = player.server.overworld();
        if (player.level != level) return new SpawnResult(false, Component.translatable("slenderman.forest.only_overworld"));
        ForestData data = ForestData.get(level);
        int px = player.blockPosition().getX(), pz = player.blockPosition().getZ();
        for (int radius = 0; radius <= SPAWN_SEARCH_RADIUS; radius += 48) {
            int points = radius == 0 ? 1 : Math.max(8, (int) (2.0D * Math.PI * radius / 48.0D));
            for (int k = 0; k < points; k++) {
                double a = 2.0D * Math.PI * k / points;
                int cx = px + (int) Math.round(Math.cos(a) * radius), cz = pz + (int) Math.round(Math.sin(a) * radius);
                if (tooClose(data, cx, cz)) continue;
                // by hand it is forgiving: any ground (hills, even a lake), as long as there is taiga nearby and a few chunks are loaded
                Eval e = evaluate(level, cx, cz, 1, 10000, 100, 3);
                if (!e.decided() || e.origin() == null) continue;
                try {
                    ForestMap.load();
                } catch (RuntimeException ex) {
                    LOGGER.error("Slender forest: failed to load forest_map.nbt", ex);
                    return new SpawnResult(false, Component.literal(
                            "Forest map could not be loaded. Check logs/latest.log for the exact error."));
                }

                data.add(e.origin());
                LOGGER.info("Slender forest registered at origin {}, {}, {} (command centre {}, {})",
                        e.origin().getX(), e.origin().getY(), e.origin().getZ(), cx, cz);
                return new SpawnResult(true, Component.translatable("slenderman.forest.spawned", cx, cz, (int) Math.round(Math.sqrt((double) (cx - px) * (cx - px) + (double) (cz - pz) * (cz - pz)))));
            }
        }
        return new SpawnResult(false, Component.translatable("slenderman.forest.not_found", SPAWN_SEARCH_RADIUS));
    }

    /** /slender forest locate: the nearest forest that is known. */
    public static Component commandLocate(ServerPlayer player) {
        ServerLevel level = player.server.overworld();
        ForestData data = ForestData.get(level);
        ForestData.Inst best = null;
        double bestD = Double.MAX_VALUE;
        for (ForestData.Inst i : data.insts.values()) {
            double dx = i.origin.getX() + ForestMap.W / 2.0D - player.getX(), dz = i.origin.getZ() + ForestMap.L / 2.0D - player.getZ();
            double d = dx * dx + dz * dz;
            if (d < bestD) { bestD = d; best = i; }
        }
        if (best == null) return Component.translatable("slenderman.forest.locate_none");
        return Component.translatable("slenderman.forest.locate", best.origin.getX() + ForestMap.W / 2, best.origin.getZ() + ForestMap.L / 2, (int) Math.round(Math.sqrt(bestD)));
    }
}
