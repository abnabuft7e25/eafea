package com.example.blackhole;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class BlackHoleRemoteItem extends Item {

    public BlackHoleRemoteItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return InteractionResult.FAIL;
        }
        BlockPos target = findTarget(level, player);
        if (!(level instanceof ServerLevel serverLevel)) {
            BlackHoleManager.notifyClient(target); // the sky effect is drawn on the client
            return InteractionResult.SUCCESS;
        }
        if (!BlackHoleManager.start(serverLevel, target)) {
            return InteractionResult.FAIL; // a black hole is still running
        }
        return InteractionResult.SUCCESS;
    }

    private static BlockPos findTarget(Level level, Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(200));
        BlockHitResult hit = level.clip(
                new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getBlockPos();
        }
        BlockPos ahead = BlockPos.containing(end.x, end.y, end.z);
        int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, ahead.getX(), ahead.getZ()) - 1;
        return new BlockPos(ahead.getX(), ground, ahead.getZ());
    }
}
