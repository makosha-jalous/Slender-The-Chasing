package com.example.slenderman;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Puts the pencil drawings into the world. Every chunk of the overworld is looked at ONCE (when it is first loaded; the chunks
 * that are already done are remembered in the save of the world), and with some chance gets:
 *   - a black group on rock (caves, big cliffs; on walls or on the floor): Slenderman alone, or with one tree picture in his upper left / upper right corner,
 *     or with two (one in an upper corner, the other in the opposite lower corner); very rarely on the wall of a house;
 *   - a white scribble on a dark surface (wall or floor);
 *   - a tree picture alone on rock.
 * The drawings are simply there when you come: they do not appear before your eyes. Hit one and it is gone.
 */
@Mod.EventBusSubscriber(modid = SlendermanMod.ID)
public class SlenderDecalGen {
    // ---- how often (per chunk) ----
    private static final float CHANCE_GROUP = 0.07F;
    private static final float CHANCE_WHITE = 0.07F;
    private static final float CHANCE_TREES = 0.04F;
    private static final float CHANCE_HOUSE = 0.004F;
    /** how many random places are tried for one picture. */
    private static final int TRIES = 120;

    // ---------------------------------------------------------------- what the pictures may lie on

    private static boolean isRock(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.STONE_ORE_REPLACEABLES) || s.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.COBBLED_DEEPSLATE)
                || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.CALCITE) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BASALT) || s.is(Blocks.BLACKSTONE);
    }

    /** blocks that are dark by themselves (the white scribble is seen on them well). */
    private static boolean isDarkBlock(BlockState s) {
        return s.is(Blocks.DEEPSLATE) || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT)
                || s.is(Blocks.OBSIDIAN) || s.is(Blocks.COAL_BLOCK) || s.is(Blocks.TUFF) || s.is(Blocks.DARK_OAK_PLANKS)
                || s.is(Blocks.DEEPSLATE_BRICKS) || s.is(Blocks.POLISHED_DEEPSLATE) || s.is(Blocks.DEEPSLATE_TILES);
    }

    private static boolean isHouseWall(BlockState s) {
        return s.is(BlockTags.PLANKS) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.STONE_BRICKS);
    }

    // ---------------------------------------------------------------- the list of chunks that are done

    public static class DecalData extends SavedData {
        final LongOpenHashSet done = new LongOpenHashSet();

        static DecalData load(CompoundTag tag) {
            DecalData d = new DecalData();
            for (long l : tag.getLongArray("Done")) d.done.add(l);
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("Done", this.done.toLongArray());
            return tag;
        }
    }

    private static DecalData data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(DecalData::load, DecalData::new, "slender_decals");
    }

    // ---------------------------------------------------------------- events

    private static final class Pending {
        final ServerLevel level;
        final ChunkPos pos;
        final int dueTick;
        Pending(ServerLevel level, ChunkPos pos, int dueTick) { this.level = level; this.pos = pos; this.dueTick = dueTick; }
    }

    private static final ArrayDeque<Pending> QUEUE = new ArrayDeque<>();
    private static int serverTick;

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getWorld() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (data(level).done.contains(chunk.getPos().toLong())) return;
        // not at once: a moment later, when the chunk is fully part of the world (entities can be added then)
        QUEUE.add(new Pending(level, chunk.getPos(), serverTick + 40));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        serverTick++;
        int budget = 2;
        while (budget > 0 && !QUEUE.isEmpty() && QUEUE.peek().dueTick <= serverTick) {
            Pending p = QUEUE.poll();
            budget--;
            try {
                if (p.level.getChunkSource().getChunkNow(p.pos.x, p.pos.z) == null) continue;   // unloaded again: it will be queued at the next load
                DecalData d = data(p.level);
                if (!d.done.add(p.pos.toLong())) continue;
                d.setDirty();
                java.util.Random r = new java.util.Random(p.level.getSeed() ^ (p.pos.toLong() * 341873128712L));
                generate(p.level, p.pos, r, false);
            } catch (Throwable t) {
                t.printStackTrace();
            }
        }
    }

    /** Test command: /slenderdecals regen [radius]  puts drawings into the chunks around you right now (one of each kind per chunk, where it fits). */
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("slenderdecals")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("regen").executes(c -> regen(c.getSource().getPlayerOrException(), 2))
                        .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 6))
                                .executes(c -> regen(c.getSource().getPlayerOrException(),
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "radius"))))));
    }

    private static int regen(ServerPlayer player, int radius) {
        ServerLevel level = player.getLevel();
        ChunkPos mid = player.chunkPosition();
        int total = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                ChunkPos cp = new ChunkPos(mid.x + dx, mid.z + dz);
                if (level.getChunkSource().getChunkNow(cp.x, cp.z) == null) continue;
                total += generate(level, cp, level.random, true);
            }
        }
        player.sendMessage(new net.minecraft.network.chat.TextComponent("Drawings placed: " + total), net.minecraft.Util.NIL_UUID);
        return total;
    }

    // ---------------------------------------------------------------- generation

    /** @return how many drawings were placed. force = one try of each kind for sure (test). */
    static int generate(ServerLevel level, ChunkPos cp, java.util.Random r, boolean force) {
        int n = 0;
        if (force || r.nextFloat() < CHANCE_GROUP) n += group(level, cp, r, false);
        if (force || r.nextFloat() < CHANCE_WHITE) n += white(level, cp, r);
        if (force || r.nextFloat() < CHANCE_TREES) n += trees(level, cp, r);
        if (r.nextFloat() < CHANCE_HOUSE) n += group(level, cp, r, true);
        return n;
    }

    private static final Direction[] SIDES = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    /** a random place on the surface of a block in this chunk: a block that the predicate likes and a free air block in front of one of its sides. */
    private static Spot probe(ServerLevel level, ChunkPos cp, java.util.Random r, Predicate<BlockState> surface, boolean floorToo) {
        int x = cp.getMinBlockX() + 1 + r.nextInt(14);
        int z = cp.getMinBlockZ() + 1 + r.nextInt(14);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 3;
        int bottom = level.getMinBuildHeight() + 3;
        if (top <= bottom) return null;
        int y = bottom + r.nextInt(top - bottom);
        BlockPos p = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(p);
        if (!surface.test(s)) return null;
        Direction d;
        if (floorToo && r.nextInt(5) < 2) d = Direction.UP;
        else d = SIDES[r.nextInt(4)];
        BlockPos front = p.relative(d);
        BlockState f = level.getBlockState(front);
        if (!f.getCollisionShape(level, front).isEmpty() || !f.getFluidState().isEmpty()) return null;
        return new Spot(p, d);
    }

    private static final class Spot {
        final BlockPos support;
        final Direction face;
        Spot(BlockPos support, Direction face) { this.support = support; this.face = face; }
    }

    private static float randomHeight(java.util.Random r) {
        return SlenderDecalEntity.MIN_HEIGHT + r.nextFloat() * (SlenderDecalEntity.MAX_HEIGHT - SlenderDecalEntity.MIN_HEIGHT);
    }

    /** one piece of a group. */
    private static final class Piece {
        final int variant;
        final Vec3 centre;
        final float height;
        final boolean flip;
        Piece(int variant, Vec3 centre, float height, boolean flip) { this.variant = variant; this.centre = centre; this.height = height; this.flip = flip; }
    }

    private static boolean free(ServerLevel level, Direction face, int spin, Piece p) {
        double w = p.height * SlenderDecalEntity.ASPECT[p.variant];
        Direction[] ax = SlenderDecalEntity.axes(face, spin);
        double hx = (Math.abs(ax[0].getStepX()) * w + Math.abs(ax[1].getStepX()) * p.height) * 0.5D;
        double hy = (Math.abs(ax[0].getStepY()) * w + Math.abs(ax[1].getStepY()) * p.height) * 0.5D;
        double hz = (Math.abs(ax[0].getStepZ()) * w + Math.abs(ax[1].getStepZ()) * p.height) * 0.5D;
        AABB box = new AABB(p.centre.x - hx, p.centre.y - hy, p.centre.z - hz, p.centre.x + hx, p.centre.y + hy, p.centre.z + hz).inflate(0.05D);
        return level.getEntitiesOfClass(SlenderDecalEntity.class, box).isEmpty();
    }

    private static Vec3 shift(Vec3 c, Direction dir, double amount) {
        return c.add(dir.getStepX() * amount, dir.getStepY() * amount, dir.getStepZ() * amount);
    }

    /** Slenderman alone / with one tree picture in an upper corner / with two (upper corner + opposite lower corner), on rock (or, very rarely, a house wall). */
    private static int group(ServerLevel level, ChunkPos cp, java.util.Random r, boolean house) {
        Predicate<BlockState> pred = house ? SlenderDecalGen::isHouseWall : SlenderDecalGen::isRock;
        for (int t = 0; t < TRIES; t++) {
            Spot s = probe(level, cp, r, pred, !house);   // Slenderman and the trees can also lie on the floor
            if (s == null) continue;
            if (house) {
                BlockPos front = s.support.relative(s.face);
                if (level.canSeeSky(front) || front.getY() < level.getSeaLevel() - 6) continue;   // not under a roof / not underground
            }
            Direction face = s.face;
            int spin = face.getAxis().isVertical() ? r.nextInt(4) : 0;   // floor: the whole group is turned the same way
            Direction[] ax = SlenderDecalEntity.axes(face, spin);
            Direction right = ax[0], up = ax[1];
            float hs = randomHeight(r);
            float ws = hs * SlenderDecalEntity.ASPECT[SlenderDecalEntity.SLENDER];
            Vec3 c = SlenderDecalEntity.faceCentre(s.support, face, SlenderDecalEntity.OFFSET);
            c = shift(shift(c, right, r.nextFloat() - 0.5D), up, r.nextFloat() - 0.5D);
            ChunkPos limit = cp;
            if (!SlenderDecalEntity.fits(level, face, c, ws, hs, spin, limit, pred, true)) continue;
            Piece main = new Piece(SlenderDecalEntity.SLENDER, c, hs, false);
            if (!free(level, face, spin, main)) continue;

            List<Piece> pieces = new ArrayList<>();
            pieces.add(main);
            int roll = r.nextInt(100);
            int treeCount = roll < 35 ? 0 : (roll < 70 ? 1 : 2);
            double side = r.nextBoolean() ? 1.0D : -1.0D;
            for (int i = 0; i < treeCount; i++) {
                int variant = r.nextBoolean() ? SlenderDecalEntity.TREE_A : SlenderDecalEntity.TREE_B;
                float ht = randomHeight(r);
                float wt = ht * SlenderDecalEntity.ASPECT[variant];
                double sgn = i == 0 ? side : -side;                       // first tree: upper corner; second: the opposite side, lower corner
                double offR = sgn * (ws * 0.5D + wt * 0.5D * 0.8D);
                double offU = i == 0 ? (hs * 0.5D + 0.35D - ht * 0.5D) : -(hs * 0.5D + 0.35D - ht * 0.5D);
                Vec3 tc = shift(shift(c, right, offR), up, offU);
                tc = shift(tc, face, 0.004D * (i + 1));                   // a hair apart, so overlapping pictures do not flicker
                Piece tree = new Piece(variant, tc, ht, r.nextBoolean());
                if (SlenderDecalEntity.fits(level, face, tc, wt, ht, spin, limit, pred, true) && free(level, face, spin, tree)) pieces.add(tree);
            }
            for (Piece p : pieces) SlenderDecalEntity.spawn(level, p.variant, face, p.centre, p.height, spin, p.flip);
            return pieces.size();
        }
        return 0;
    }

    /** the white scribble on a dark wall or floor. */
    private static int white(ServerLevel level, ChunkPos cp, java.util.Random r) {
        Predicate<BlockState> pred = s -> isDarkBlock(s) || isRock(s);
        for (int t = 0; t < TRIES; t++) {
            Spot s = probe(level, cp, r, pred, true);
            if (s == null) continue;
            BlockState state = level.getBlockState(s.support);
            BlockPos front = s.support.relative(s.face);
            // not a dark block: only where it is dark around (a cave)
            if (!isDarkBlock(state) && level.getMaxLocalRawBrightness(front) > 6) continue;
            Direction face = s.face;
            int spin = face.getAxis().isVertical() ? r.nextInt(4) : 0;
            float h = randomHeight(r);
            float w = h * SlenderDecalEntity.ASPECT[SlenderDecalEntity.WHITE];
            Direction[] ax = SlenderDecalEntity.axes(face, spin);
            Vec3 c = SlenderDecalEntity.faceCentre(s.support, face, SlenderDecalEntity.OFFSET);
            c = shift(shift(c, ax[0], r.nextFloat() - 0.5D), ax[1], r.nextFloat() - 0.5D);
            if (!SlenderDecalEntity.fits(level, face, c, w, h, spin, cp, pred, true)) continue;
            Piece piece = new Piece(SlenderDecalEntity.WHITE, c, h, false);
            if (!free(level, face, spin, piece)) continue;
            SlenderDecalEntity.spawn(level, SlenderDecalEntity.WHITE, face, c, h, spin, r.nextBoolean());
            return 1;
        }
        return 0;
    }

    /** a tree picture alone on rock. */
    private static int trees(ServerLevel level, ChunkPos cp, java.util.Random r) {
        Predicate<BlockState> pred = SlenderDecalGen::isRock;
        for (int t = 0; t < TRIES; t++) {
            Spot s = probe(level, cp, r, pred, true);
            if (s == null) continue;
            Direction face = s.face;
            int spin = face.getAxis().isVertical() ? r.nextInt(4) : 0;
            Direction[] ax = SlenderDecalEntity.axes(face, spin);
            int variant = r.nextBoolean() ? SlenderDecalEntity.TREE_A : SlenderDecalEntity.TREE_B;
            float h = randomHeight(r);
            float w = h * SlenderDecalEntity.ASPECT[variant];
            Vec3 c = SlenderDecalEntity.faceCentre(s.support, face, SlenderDecalEntity.OFFSET);
            c = shift(shift(c, ax[0], r.nextFloat() - 0.5D), ax[1], r.nextFloat() - 0.5D);
            if (!SlenderDecalEntity.fits(level, face, c, w, h, spin, cp, pred, true)) continue;
            Piece piece = new Piece(variant, c, h, false);
            if (!free(level, face, spin, piece)) continue;
            SlenderDecalEntity.spawn(level, variant, face, c, h, spin, r.nextBoolean());
            return 1;
        }
        return 0;
    }
}
