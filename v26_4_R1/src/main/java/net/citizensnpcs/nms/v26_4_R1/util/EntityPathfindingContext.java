package net.citizensnpcs.nms.v26_4_R1.util;

import net.citizensnpcs.nms.v26_4_R1.entity.SlimeController.EntitySlimeNPC;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.level.pathfinder.PathfindingContext;

public class EntityPathfindingContext extends PathfindingContext {
    private final PathTypeCache cache;
    private final CollisionGetter level;
    private final BlockPos mobPosition;
    private final BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

    public EntityPathfindingContext(CollisionGetter var0, LivingEntity var1) {
        super(var0, new EntitySlimeNPC(EntityTypes.SLIME, var1.level()));
        this.level = var0;
        Level var4 = var1.level();
        if (var4 instanceof ServerLevel) {
            this.cache = ((ServerLevel) var4).getPathTypeCache();
        } else {
            this.cache = null;
        }
        this.mobPosition = var1.blockPosition();
    }

    @Override
    public BlockState getBlockState(BlockPos var0) {
        return this.level.getBlockState(var0);
    }

    @Override
    public PathType getPathTypeFromState(int var0, int var1, int var2) {
        BlockPos var3 = this.mutablePos.set(var0, var1, var2);
        return this.cache == null ? getPathTypeFromState(this.level, var3) : this.cache.getOrCompute(this.level, var3);
    }

    @Override
    public CollisionGetter level() {
        return this.level;
    }

    @Override
    public BlockPos mobPosition() {
        return this.mobPosition;
    }

    static PathType getPathTypeFromState(BlockGetter level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        if (blockState == null) {
            return PathType.BLOCKED;
        } else {
            Block block = blockState.getBlock();
            PathType[] var4 = PathType.values();
            int var5 = var4.length;

            for (int var6 = 0; var6 < var5; ++var6) {
                PathType pathType = var4[var6];
                if (pathType.isForState(blockState)) {
                    return pathType;
                }
            }
            FluidState fluidState = blockState.getFluidState();
            if (fluidState.is(FluidTags.LAVA)) {
                return PathType.LAVA;
            } else if (isBurningBlock(blockState)) {
                return PathType.FIRE;
            } else if (block instanceof DoorBlock) {
                DoorBlock door = (DoorBlock) block;
                if ((Boolean) blockState.getValue(DoorBlock.OPEN)) {
                    return PathType.DOOR_OPEN;
                } else {
                    return door.type().canOpenByHand() ? PathType.DOOR_WOOD_CLOSED : PathType.DOOR_IRON_CLOSED;
                }
            } else if (blockState.is(BlockTags.FENCES) || blockState.is(BlockTags.WALLS)
                    || block instanceof FenceGateBlock && !(Boolean) blockState.getValue(FenceGateBlock.OPEN)) {
                return PathType.FENCE;
            } else if (!blockState.isPathfindable(PathComputationType.LAND)) {
                return PathType.BLOCKED;
            } else {
                return fluidState.is(FluidTags.WATER) ? PathType.WATER : PathType.OPEN;
            }
        }
    }

    static boolean isBurningBlock(BlockState var0) {
        return var0.is(BlockTags.FIRE) || var0.is(Blocks.LAVA) || var0.is(Blocks.MAGMA_BLOCK)
                || CampfireBlock.isLitCampfire(var0) || var0.is(Blocks.LAVA_CAULDRON);
    }
}
