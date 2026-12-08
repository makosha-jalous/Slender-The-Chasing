package com.example.slenderman;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * One of the drawings as an item (white scribble, Slenderman, two groups of trees). Right click on a surface sticks it there,
 * 2-3 blocks high; if it does not fit there it tries smaller. Only where the whole picture lies on full blocks.
 */
public class SlenderDecalItem extends Item {
    private final int variant;

    public SlenderDecalItem(int variant, Properties properties) {
        super(properties);
        this.variant = variant;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos clicked = context.getClickedPos();
        Direction face = context.getClickedFace();
        Player player = context.getPlayer();
        if (!level.getBlockState(clicked).isFaceSturdy(level, clicked, face)) return InteractionResult.FAIL;

        // the point that was clicked, put on the surface, rounded to quarter blocks
        Vec3 hit = context.getClickLocation();
        double[] c = {hit.x, hit.y, hit.z};
        int[] cb = {clicked.getX(), clicked.getY(), clicked.getZ()};
        int[] n = {face.getStepX(), face.getStepY(), face.getStepZ()};
        for (int i = 0; i < 3; i++) {
            if (n[i] != 0) c[i] = cb[i] + (n[i] > 0 ? 1 : 0) + n[i] * SlenderDecalEntity.OFFSET;
            else c[i] = Math.round(c[i] * 4.0D) / 4.0D;
        }
        Vec3 centre = new Vec3(c[0], c[1], c[2]);

        // floor / ceiling: the top of the picture points the way the player looks
        int spin = 0;
        if (face.getAxis().isVertical() && player != null) {
            Direction look = player.getDirection();
            spin = switch (look) {
                case EAST -> 1;
                case SOUTH -> 2;
                case WEST -> 3;
                default -> 0;
            };
        }
        boolean flip = this.variant >= SlenderDecalEntity.TREE_A && level.random.nextBoolean();

        float first = SlenderDecalEntity.MIN_HEIGHT + level.random.nextFloat() * (SlenderDecalEntity.MAX_HEIGHT - SlenderDecalEntity.MIN_HEIGHT);
        float[] heights = {first, SlenderDecalEntity.MIN_HEIGHT, 1.5F, 1.0F};
        float chosen = 0F;
        for (float h : heights) {
            if (SlenderDecalEntity.fits(level, face, centre, h * SlenderDecalEntity.ASPECT[this.variant], h, spin, null, null, true)) {
                chosen = h;
                break;
            }
        }
        if (chosen == 0F) {
            if (player != null && !level.isClientSide) {
                player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.slenderman.decal_no_room"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            SlenderDecalEntity.spawn(level, this.variant, face, centre, chosen, spin, flip);
            if (player == null || !player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
