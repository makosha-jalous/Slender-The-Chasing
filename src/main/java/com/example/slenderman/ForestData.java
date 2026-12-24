package com.example.slenderman;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the Slender forests of the overworld remember (saved with the world): the places that were decided, the forests, who is bound to one. */
public class ForestData extends SavedData {
    private static final String NAME = "slenderman_forest";
    /** no forest in this cell of the grid. */
    public static final long NONE = Long.MIN_VALUE;

    public static final class Inst {
        public final BlockPos origin;
        public int epoch;
        public final Set<Long> placed = new HashSet<>();
        public final Set<Integer> spawned = new HashSet<>();
        Inst(BlockPos origin) { this.origin = origin; }
        public long id() { return this.origin.asLong(); }
    }

    public final Map<Long, Long> cells = new HashMap<>();
    public final Map<Long, Inst> insts = new HashMap<>();
    public final Map<UUID, Long> bound = new HashMap<>();

    public static ForestData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(ForestData::load, ForestData::new, NAME);
    }

    public Inst add(BlockPos origin) {
        Inst i = new Inst(origin);
        this.insts.put(i.id(), i);
        this.setDirty();
        return i;
    }

    public static ForestData load(CompoundTag tag) {
        ForestData d = new ForestData();
        ListTag cs = tag.getList("cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cs.size(); i++) d.cells.put(cs.getCompound(i).getLong("k"), cs.getCompound(i).getLong("o"));
        ListTag is = tag.getList("insts", Tag.TAG_COMPOUND);
        for (int i = 0; i < is.size(); i++) {
            CompoundTag t = is.getCompound(i);
            Inst n = new Inst(new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z")));
            n.epoch = t.getInt("epoch");
            for (long l : t.getLongArray("placed")) n.placed.add(l);
            for (int s : t.getIntArray("spawned")) n.spawned.add(s);
            d.insts.put(n.id(), n);
        }
        ListTag bs = tag.getList("bound", Tag.TAG_COMPOUND);
        for (int i = 0; i < bs.size(); i++) d.bound.put(NbtUtils.loadUUID(bs.getCompound(i).get("u")), bs.getCompound(i).getLong("i"));
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag cs = new ListTag();
        for (Map.Entry<Long, Long> e : this.cells.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("k", e.getKey());
            t.putLong("o", e.getValue());
            cs.add(t);
        }
        tag.put("cells", cs);
        ListTag is = new ListTag();
        for (Inst n : this.insts.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", n.origin.getX());
            t.putInt("y", n.origin.getY());
            t.putInt("z", n.origin.getZ());
            t.putInt("epoch", n.epoch);
            t.putLongArray("placed", n.placed.stream().mapToLong(Long::longValue).toArray());
            t.putIntArray("spawned", n.spawned.stream().mapToInt(Integer::intValue).toArray());
            is.add(t);
        }
        tag.put("insts", is);
        ListTag bs = new ListTag();
        for (Map.Entry<UUID, Long> e : this.bound.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.put("u", NbtUtils.createUUID(e.getKey()));
            t.putLong("i", e.getValue());
            bs.add(t);
        }
        tag.put("bound", bs);
        return tag;
    }
}
