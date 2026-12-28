package com.example.slenderman;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.network.NetworkHooks;

/**
 * The big sign of Oakside Park ("OAKSIDE PARK HAS 3 CANOES AVAILABLE FOR RENTAL") that hangs on a wall of the map.
 * It is placed with the command /slender sign set (the wall you are looking at). Right click = take it: it does not go to the
 * inventory, it simply disappears, the client shows the picture of the sign on a black screen, and after that the achievement comes.
 * Only the four wall sides are used. Creative players can break it with a left click (or /slender sign remove).
 */
public class SlenderSignEntity extends Entity {
    private static final EntityDataAccessor<Integer> DATA_FACE = SynchedEntityData.defineId(SlenderSignEntity.class, EntityDataSerializers.INT);

    /** half of the width and of the height of the sign (blocks): the picture is 893 x 350, the same shape. */
    public static final float HALF_W = 0.80F, HALF_H = 0.314F;
    /** how far the sign floats in front of the wall (blocks). */
    public static final double OFFSET = 0.015D;
    /** the white glow starts at this distance (blocks). */
    public static final double GLOW_DIST = 4.0D;
    private static final double HALF_THICK = 0.06D;

    private Direction boxFace;

    public SlenderSignEntity(EntityType<? extends SlenderSignEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_FACE, Direction.SOUTH.get3DDataValue());
    }

    /** call it BEFORE setPos(). */
    public void setup(Direction face) {
        this.entityData.set(DATA_FACE, face.get3DDataValue());
        this.boxFace = face;
        this.setBoundingBox(this.makeBox());
    }

    public Direction getFace() {
        Direction d = Direction.from3DDataValue(this.entityData.get(DATA_FACE));
        return d.getAxis().isHorizontal() ? d : Direction.SOUTH;
    }

    private AABB makeBox() {
        Direction side = this.boxFace == null ? Direction.SOUTH : this.boxFace;
        double hx = side.getAxis() == Direction.Axis.X ? HALF_THICK : HALF_W;
        double hz = side.getAxis() == Direction.Axis.X ? HALF_W : HALF_THICK;
        return new AABB(this.getX() - hx, this.getY() - HALF_H, this.getZ() - hz,
                this.getX() + hx, this.getY() + HALF_H, this.getZ() + hz);
    }

    @Override
    public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        this.setBoundingBox(this.makeBox());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_FACE.equals(key)) {
            this.boxFace = this.getFace();
            this.setBoundingBox(this.makeBox());
        }
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) { return distance < 64.0D * 64.0D; }

    @Override
    public boolean isPickable() { return !this.isRemoved(); }

    @Override
    public void tick() {}

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!this.level().isClientSide && player instanceof ServerPlayer serverPlayer && !this.isRemoved()) {
            this.discard();
            SlenderSign.collect(serverPlayer);
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isRemoved()) return false;
        if (!this.level().isClientSide && source.getEntity() instanceof Player player && player.getAbilities().instabuild) {
            this.discard();
            return true;
        }
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.entityData.set(DATA_FACE, tag.getInt("Face"));
        this.boxFace = this.getFace();
        this.setBoundingBox(this.makeBox());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Face", this.getFace().get3DDataValue());
    }

    @Override
    public Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
