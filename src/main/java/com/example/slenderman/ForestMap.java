package com.example.slenderman;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The map of the Slender forest (file data/slenderman/forest_map.nbt, made from the world the user built):
 * 304 x 36 x 304 blocks, a palette of block states, the spots where the user hung item frames (page slots, with a "group" =
 * one building) and the wall drawings. It is NOT a vanilla structure: ForestSystem puts it into the world chunk by chunk
 * (placeChunk) when a chunk is loaded, so the size does not matter.
 */
public final class ForestMap {
    public static final int W = 304, H = 36, L = 304;
    /** air is placed this many blocks above the map (natural trees and hills are cut off). */
    public static final int CLEAR_ABOVE = 24;
    /** the map is held up by dirt going down at most this deep (so it never hovers over a valley). */
    public static final int SKIRT_DEPTH = 24;
    /** the map's surface (first free block above the grass) is this high above the origin. */
    public static final int SURFACE_REL = 6;

    /** one page slot: where an item frame hung (relative to the origin), which way it faced, and the building (group) it belongs to. */
    public record Slot(int x, int y, int z, Direction face, int group) {}

    private static boolean loaded;
    private static BlockState[] palette;
    private static byte[] blocks;
    private static final List<Slot> SLOTS = new ArrayList<>();
    private static final List<CompoundTag> DECALS = new ArrayList<>();
    private static int groups;
    /** the Oakside Park sign of the map (data/slenderman/forest_sign.txt: "x y z FACE", relative to the origin); null = the file is not there. */
    private static double[] signPos;
    private static Direction signFace;

    private ForestMap() {}

    public static synchronized void load() {
        if (loaded) return;
        try (InputStream in = ForestMap.class.getResourceAsStream("/data/slenderman/forest_map.nbt")) {
            CompoundTag root = NbtIo.readCompressed(in);
            if (!root.contains("palette") && root.contains("", Tag.TAG_COMPOUND)) root = root.getCompound("");   // a file with one extra level
            if (!root.contains("palette")) throw new IllegalStateException("forest_map.nbt has no palette");
            ListTag pal = root.getList("palette", Tag.TAG_COMPOUND);
            palette = new BlockState[pal.size()];
            for (int i = 0; i < pal.size(); i++) palette[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), pal.getCompound(i));
            blocks = root.getByteArray("blocks");
            ListTag fr = root.getList("frames", Tag.TAG_COMPOUND);
            for (int i = 0; i < fr.size(); i++) {
                CompoundTag t = fr.getCompound(i);
                SLOTS.add(new Slot(t.getInt("x"), t.getInt("y"), t.getInt("z"), Direction.from3DDataValue(t.getByte("face")), t.getInt("group")));
                groups = Math.max(groups, t.getInt("group") + 1);
            }
            ListTag dc = root.getList("decals", Tag.TAG_COMPOUND);
            for (int i = 0; i < dc.size(); i++) DECALS.add(dc.getCompound(i).copy());
            try (InputStream sin = ForestMap.class.getResourceAsStream("/data/slenderman/forest_sign.txt")) {
                if (sin != null) {
                    for (String line : new String(sin.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        String[] w = line.split("\\s+");
                        if (w.length < 4) continue;
                        Direction f = Direction.byName(w[3].toLowerCase());
                        if (f == null || !f.getAxis().isHorizontal()) continue;
                        signPos = new double[]{Double.parseDouble(w[0]), Double.parseDouble(w[1]), Double.parseDouble(w[2])};
                        signFace = f;
                        break;
                    }
                }
            }
            loaded = true;
        } catch (Exception e) {
            throw new IllegalStateException("Slender forest map could not be read", e);
        }
    }

    public static List<Slot> slots() { load(); return SLOTS; }

    public static int groupCount() { load(); return groups; }

    /**
     * The pages of one "awakening": at most ONE slot per building, TOTAL pages (or fewer if there are fewer buildings).
     * Same seed = same answer, so it needs no saving. Returns pairs {slotIndex, pageNumber}.
     */
    public static List<int[]> pickPages(long seed) {
        load();
        Random r = new Random(seed * 0x9E3779B97F4A7C15L + 0x1234567L);
        List<Integer> order = new ArrayList<>();
        for (int g = 0; g < groups; g++) order.add(g);
        java.util.Collections.shuffle(order, r);
        List<Integer> nums = new ArrayList<>();
        for (int n = 1; n <= SlenderPages.TOTAL; n++) nums.add(n);
        java.util.Collections.shuffle(nums, r);
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < Math.min(SlenderPages.TOTAL, order.size()); i++) {
            int g = order.get(i);
            List<Integer> inGroup = new ArrayList<>();
            for (int s = 0; s < SLOTS.size(); s++) if (SLOTS.get(s).group() == g) inGroup.add(s);
            out.add(new int[]{inGroup.get(r.nextInt(inGroup.size())), nums.get(i)});
        }
        return out;
    }

    /** is this spot (absolute) inside the map at origin? Then the position relative to the origin is returned, else null. */
    public static double[] relative(BlockPos origin, double x, double y, double z) {
        double rx = x - origin.getX(), rz = z - origin.getZ();
        if (rx < 0 || rz < 0 || rx >= W || rz >= L) return null;
        return new double[]{rx, y - origin.getY(), rz};
    }

    /** puts the part of the map that lies in this chunk into the world. Returns nothing; the chunk has to be loaded. */
    public static void placeChunk(ServerLevel level, BlockPos origin, ChunkPos cp, boolean withEntities) {
        load();
        int x0 = Math.max(cp.getMinBlockX(), origin.getX()), x1 = Math.min(cp.getMaxBlockX(), origin.getX() + W - 1);
        int z0 = Math.max(cp.getMinBlockZ(), origin.getZ()), z1 = Math.min(cp.getMaxBlockZ(), origin.getZ() + L - 1);
        if (x0 > x1 || z0 > z1) return;
        int minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                int rx = x - origin.getX(), rz = z - origin.getZ();
                // dirt under the map down to the real ground (not hovering over a valley or a lake)
                for (int y = origin.getY() - 1; y >= origin.getY() - SKIRT_DEPTH && y >= minY; y--) {
                    p.set(x, y, z);
                    BlockState s = level.getBlockState(p);
                    boolean soft = s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced()
                            || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS);
                    if (!soft) break;
                    level.setBlock(p, dirt, 2 | 16);
                }
                for (int ry = 0; ry < H + CLEAR_ABOVE; ry++) {
                    int y = origin.getY() + ry;
                    if (y < minY || y >= maxY) continue;
                    p.set(x, y, z);
                    BlockState want = air;
                    if (ry < H) want = palette[blocks[(ry * L + rz) * W + rx] & 255];
                    BlockState now = level.getBlockState(p);
                    if (now == want) continue;
                    level.setBlock(p, want, 2 | 16);
                }
            }
        }
        if (!withEntities) return;
        for (CompoundTag d : DECALS) {
            ListTag pos = d.getList("Pos", Tag.TAG_DOUBLE);
            double wx = origin.getX() + pos.getDouble(0), wy = origin.getY() + pos.getDouble(1), wz = origin.getZ() + pos.getDouble(2);
            if (wx < cp.getMinBlockX() || wx >= cp.getMinBlockX() + 16 || wz < cp.getMinBlockZ() || wz >= cp.getMinBlockZ() + 16) continue;
            CompoundTag t = d.copy();
            ListTag np = new ListTag();
            np.add(DoubleTag.valueOf(wx));
            np.add(DoubleTag.valueOf(wy));
            np.add(DoubleTag.valueOf(wz));
            t.put("Pos", np);
            t.remove("UUID");
            EntityType.create(t, level).ifPresent(level::addFreshEntity);
        }
        // the big sign of Oakside Park hangs on its wall of the map (once: not again if it is already there or was taken)
        if (signPos != null) {
            double wx = origin.getX() + signPos[0], wy = origin.getY() + signPos[1], wz = origin.getZ() + signPos[2];
            if (wx >= cp.getMinBlockX() && wx < cp.getMinBlockX() + 16 && wz >= cp.getMinBlockZ() && wz < cp.getMinBlockZ() + 16
                    && level.getEntitiesOfClass(SlenderSignEntity.class, new net.minecraft.world.phys.AABB(wx - 1, wy - 1, wz - 1, wx + 1, wy + 1, wz + 1)).isEmpty()) {
                SlenderSignEntity sign = new SlenderSignEntity(SlendermanMod.SIGN.get(), level);
                sign.setup(signFace);
                sign.setPos(wx, wy, wz);
                level.addFreshEntity(sign);
            }
        }
    }
}
