package com.example.slenderman;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.function.Predicate;

/**
 * A pencil drawing stuck to a block surface (wall, floor or ceiling): the white scribble, the Slenderman figure or a group of trees.
 *
 * It looks like the pages (SlenderPageEntity) but it is big: 2-3 blocks high, the width follows from the picture.
 * It is only placed where the WHOLE rectangle lies on full blocks and the air in front of it is free, so no edge hangs in the void.
 * Hit it with the hand and it disappears. It does not need Slenderman to be in the world.
 *
 * Synced values: variant (which picture), face (the side of the block), height (blocks), spin (quarter turns, for floor and ceiling), flip (mirrored).
 */
public class SlenderDecalEntity extends Entity {
    public static final int WHITE = 0, SLENDER = 1, TREE_A = 2, TREE_B = 3;
    /** file / item name part of every variant. */
    public static final String[] NAMES = {"white", "slender", "tree_a", "tree_b"};
    /** width / height of every picture (the pictures are cut to the drawn part, so these are the real shapes). */
    public static final float[] ASPECT = {456F / 975F, 145F / 341F, 395F / 506F, 423F / 512F};

    /** the drawing floats this far in front of the block face (blocks): no flickering with the block. */
    public static final double OFFSET = 0.012D;
    /** the biggest and smallest height (blocks). */
    public static final float MIN_HEIGHT = 2.0F, MAX_HEIGHT = 3.0F;
    private static final double HALF_THICK = 0.03D;

    private static final EntityDataAccessor<Integer> DATA_VARIANT = SynchedEntityData.defineId(SlenderDecalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_FACE = SynchedEntityData.defineId(SlenderDecalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_HEIGHT = SynchedEntityData.defineId(SlenderDecalEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_SPIN = SynchedEntityData.defineId(SlenderDecalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_FLIP = SynchedEntityData.defineId(SlenderDecalEntity.class, EntityDataSerializers.BOOLEAN);

    /** false while the Entity constructor runs (the fields of this class do not exist yet then). */
    private boolean ready;
    private int supportCheck;

    public SlenderDecalEntity(EntityType<? extends SlenderDecalEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_VARIANT, SLENDER);
        this.entityData.define(DATA_FACE, Direction.SOUTH.get3DDataValue());
        this.entityData.define(DATA_HEIGHT, 2.5F);
        this.entityData.define(DATA_SPIN, 0);
        this.entityData.define(DATA_FLIP, false);
    }

    /** Call BEFORE setPos(). */
    public void setup(int variant, Direction face, float height, int spin, boolean flip) {
        this.entityData.set(DATA_VARIANT, Mth.clamp(variant, 0, NAMES.length - 1));
        this.entityData.set(DATA_FACE, face.get3DDataValue());
        this.entityData.set(DATA_HEIGHT, height);
        this.entityData.set(DATA_SPIN, spin & 3);
        this.entityData.set(DATA_FLIP, flip);
        this.ready = true;
        this.setBoundingBox(this.makeBox());
    }

    public int getVariant() { return this.entityData.get(DATA_VARIANT); }
    public Direction getFace() { return Direction.from3DDataValue(this.entityData.get(DATA_FACE)); }
    public float getDecalHeight() { return this.entityData.get(DATA_HEIGHT); }
    public float getDecalWidth() { return this.getDecalHeight() * ASPECT[this.getVariant()]; }
    public int getSpin() { return this.entityData.get(DATA_SPIN); }
    public boolean isFlipped() { return this.entityData.get(DATA_FLIP); }

    // ------------------------------------------------------------------ geometry (shared with the renderer and the generator)

    /**
     * The two directions of the picture on a surface: [0] = to the right, [1] = up (as seen from the front, looking at the surface).
     * Walls: up is up. Floor and ceiling: up is north, then turned by "spin" quarter turns.
     */
    public static Direction[] axes(Direction face, int spin) {
        Direction up = face.getAxis().isHorizontal() ? Direction.UP : Direction.NORTH;
        Direction right = cross(up, face);
        for (int i = 0; i < (spin & 3); i++) {
            up = right;
            right = cross(up, face);
        }
        return new Direction[]{right, up};
    }

    private static Direction cross(Direction a, Direction b) {
        net.minecraft.core.Vec3i c = a.getNormal().cross(b.getNormal());
        Direction d = Direction.fromDelta(c.getX(), c.getY(), c.getZ());
        return d == null ? Direction.EAST : d;
    }

    /** thin box of the picture (also the box that is hit with the hand). */
    private AABB makeBox() {
        if (!this.ready) return new AABB(this.getX() - 0.3D, this.getY() - 0.3D, this.getZ() - 0.3D, this.getX() + 0.3D, this.getY() + 0.3D, this.getZ() + 0.3D);
        Direction face = this.getFace();
        Direction[] ax = axes(face, this.getSpin());
        double w = this.getDecalWidth(), h = this.getDecalHeight();
        double hx = (Math.abs(ax[0].getStepX()) * w + Math.abs(ax[1].getStepX()) * h) * 0.5D;
        double hy = (Math.abs(ax[0].getStepY()) * w + Math.abs(ax[1].getStepY()) * h) * 0.5D;
        double hz = (Math.abs(ax[0].getStepZ()) * w + Math.abs(ax[1].getStepZ()) * h) * 0.5D;
        if (face.getStepX() != 0) hx = HALF_THICK;
        if (face.getStepY() != 0) hy = HALF_THICK;
        if (face.getStepZ() != 0) hz = HALF_THICK;
        return new AABB(this.getX() - hx, this.getY() - hy, this.getZ() - hz, this.getX() + hx, this.getY() + hy, this.getZ() + hz);
    }

    @Override
    public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        this.setBoundingBox(this.makeBox());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        this.ready = true;
        this.setBoundingBox(this.makeBox());
    }

    /**
     * Does a picture of this size fit? The whole rectangle must lie on full block sides (and, if "surface" is given, on blocks that it accepts),
     * and the blocks in front of it must be empty. If "limit" is given, only blocks of that chunk are looked at (the chunk next to it may not be loaded).
     *
     * @param centre the middle of the picture (already a hair in front of the surface)
     */
    public static boolean fits(Level level, Direction face, Vec3 centre, float w, float h, int spin, ChunkPos limit,
                               Predicate<BlockState> surface, boolean checkFront) {
        Direction[] ax = axes(face, spin);
        double[] c = {centre.x, centre.y, centre.z};
        int[] n = {face.getStepX(), face.getStepY(), face.getStepZ()};
        int[] lo = new int[3], hi = new int[3];
        for (int i = 0; i < 3; i++) {
            if (n[i] != 0) {
                int support = Mth.floor(c[i] - n[i] * 0.25D);
                lo[i] = hi[i] = support;
            } else {
                int[] r = {ax[0].getStepX(), ax[0].getStepY(), ax[0].getStepZ()};
                int[] u = {ax[1].getStepX(), ax[1].getStepY(), ax[1].getStepZ()};
                double ext = Math.abs(r[i]) * w + Math.abs(u[i]) * h;
                lo[i] = Mth.floor(c[i] - ext * 0.5D + 0.001D);
                hi[i] = Mth.floor(c[i] + ext * 0.5D - 0.001D);
            }
        }
        for (int x = lo[0]; x <= hi[0]; x++) {
            for (int y = lo[1]; y <= hi[1]; y++) {
                for (int z = lo[2]; z <= hi[2]; z++) {
                    BlockPos support = new BlockPos(x, y, z);
                    BlockPos front = support.relative(face);
                    if (limit != null && (!inChunk(limit, support) || !inChunk(limit, front))) return false;
                    if (y < level.getMinBuildHeight() || front.getY() < level.getMinBuildHeight()
                            || y >= level.getMaxBuildHeight() || front.getY() >= level.getMaxBuildHeight()) return false;
                    BlockState s = level.getBlockState(support);
                    if (!s.isFaceSturdy(level, support, face)) return false;
                    if (surface != null && !surface.test(s)) return false;
                    if (checkFront) {
                        BlockState f = level.getBlockState(front);
                        if (!f.getCollisionShape(level, front).isEmpty() || !f.getFluidState().isEmpty()) return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean inChunk(ChunkPos cp, BlockPos p) {
        return p.getX() >= cp.getMinBlockX() && p.getX() <= cp.getMaxBlockX() && p.getZ() >= cp.getMinBlockZ() && p.getZ() <= cp.getMaxBlockZ();
    }

    /** the middle of the face of a block, "off" blocks in front of it. */
    public static Vec3 faceCentre(BlockPos support, Direction face, double off) {
        double d = 0.5D + off;
        return new Vec3(support.getX() + 0.5D + face.getStepX() * d, support.getY() + 0.5D + face.getStepY() * d, support.getZ() + 0.5D + face.getStepZ() * d);
    }

    /** puts a picture into the world. Returns it (null if the world did not accept it). */
    public static SlenderDecalEntity spawn(Level level, int variant, Direction face, Vec3 centre, float height, int spin, boolean flip) {
        SlenderDecalEntity e = new SlenderDecalEntity(SlendermanMod.DECAL.get(), level);
        e.setup(variant, face, height, spin, flip);
        e.setPos(centre.x, centre.y, centre.z);
        return level.addFreshEntity(e) ? e : null;
    }

    // ------------------------------------------------------------------ behaviour

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) { return distance < 64.0D * 64.0D; }

    @Override
    public boolean isPickable() { return !this.isRemoved(); }

    @Override
    public void tick() {
        // once a second: if the blocks behind the picture are gone, the picture goes too
        if (!this.level().isClientSide && ++this.supportCheck >= 20) {
            this.supportCheck = 0;
            if (!fits(this.level(), this.getFace(), this.position(), this.getDecalWidth(), this.getDecalHeight(), this.getSpin(), null, null, false)) {
                this.discard();
            }
        }
    }

    /** a hit with the hand (or anything a player does) wipes the drawing away. No drop. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isRemoved()) return false;
        if (!this.level().isClientSide && source.getEntity() instanceof Player) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.GRASS_BREAK, SoundSource.BLOCKS, 0.8F, 1.2F);
            this.discard();
            return true;
        }
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.entityData.set(DATA_VARIANT, Mth.clamp(tag.getInt("Variant"), 0, NAMES.length - 1));
        this.entityData.set(DATA_FACE, tag.getInt("Face"));
        this.entityData.set(DATA_HEIGHT, tag.contains("Height") ? tag.getFloat("Height") : 2.5F);
        this.entityData.set(DATA_SPIN, tag.getInt("Spin") & 3);
        this.entityData.set(DATA_FLIP, tag.getBoolean("Flip"));
        this.ready = true;
        this.setBoundingBox(this.makeBox());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Variant", this.getVariant());
        tag.putInt("Face", this.getFace().get3DDataValue());
        tag.putFloat("Height", this.getDecalHeight());
        tag.putInt("Spin", this.getSpin());
        tag.putBoolean("Flip", this.isFlipped());
    }

    @Override
    public Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
