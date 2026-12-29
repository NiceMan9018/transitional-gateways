package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Builds the other end of a portal: vanilla's rules for the place (solid ground, room for the frame, better
 * with room before and behind it, else a platform), for a portal of any size.
 */
final class PortalBuilder {
    private PortalBuilder() {
    }

    /** Chunks around the goal that must be loaded: few, as they may have to be generated first. */
    static int chunkRadius(GatewayFrame like) {
        return like.width() <= 6 ? 1 : 2;
    }

    @Nullable
    static GatewayFrame build(ServerLevel level, BlockPos goal, GatewayFrame like) {
        int width = like.width();
        int height = like.height();
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, like.axis());
        int top = Math.min(level.getMaxBuildHeight(), level.getMinBuildHeight() + level.getLogicalHeight()) - 1;
        BlockPos min = findPlace(level, goal, width, height, along, top, 16 * chunkRadius(like) - width - 2);
        if (min == null) {
            int lowest = Math.max(level.getMinBuildHeight() + 1, 70);
            int highest = top - height - 6;
            if (highest < lowest) {
                lowest = highest = Math.max(level.getMinBuildHeight() + 1, highest);
            }
            if (lowest + height > top) {
                return null;
            }
            BlockPos start = new BlockPos(goal.getX(), Mth.clamp(goal.getY(), lowest, highest), goal.getZ()).relative(along, -(width / 2));
            min = findClearable(level, start, width, height, along, 16 * chunkRadius(like) - width - 2 - width / 2);
            if (min == null) {
                return null;
            }
            Direction across = along.getClockWise();
            for (int depth = -1; depth <= 1; depth++) {
                for (int u = 0; u < width; u++) {
                    for (int v = -1; v < height; v++) {
                        level.setBlockAndUpdate(min.relative(along, u).relative(across, depth).above(v),
                                (v < 0 ? Blocks.OBSIDIAN : Blocks.AIR).defaultBlockState());
                    }
                }
            }
        }
        GatewayFrame frame = new GatewayFrame(level.dimension(), min, like.axis(), width, height, GatewayFrame.Kind.NETHER);
        for (BlockPos pos : frame.border()) {
            level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL);
        }
        BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, like.axis());
        for (BlockPos pos : frame.interior()) {
            level.setBlock(pos, portal, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        return frame;
    }

    @Nullable
    private static BlockPos findPlace(ServerLevel level, BlockPos goal, int width, int height, Direction along, int top, int radius) {
        BlockPos roomy = null;
        BlockPos tight = null;
        double roomyDistance = Double.MAX_VALUE;
        double tightDistance = Double.MAX_VALUE;
        Direction across = along.getClockWise();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int y = level.getMinBuildHeight() + 1; y + height <= top; y++) {
                    cursor.set(goal.getX() + dx, y, goal.getZ() + dz);
                    double distance = goal.distSqr(cursor);
                    if (distance >= roomyDistance || !open(level, cursor) || !level.getBlockState(cursor.below()).isSolid()) {
                        continue;
                    }
                    BlockPos min = cursor.immutable();
                    if (!level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(min.relative(along, width))
                            || !fits(level, min, width, height, along)) {
                        continue;
                    }
                    if (fits(level, min.relative(across), width, height, along) && fits(level, min.relative(across, -1), width, height, along)) {
                        roomy = min;
                        roomyDistance = distance;
                    } else if (distance < tightDistance) {
                        tight = min;
                        tightDistance = distance;
                    }
                }
            }
        }
        return roomy != null ? roomy : tight;
    }

    /** The nearest place where making room destroys no other portal, container or bedrock (vanilla does not look). */
    @Nullable
    private static BlockPos findClearable(ServerLevel level, BlockPos start, int width, int height, Direction along, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos min = start.offset(dx, 0, dz);
                double distance = start.distSqr(min);
                if (distance < bestDistance && level.getWorldBorder().isWithinBounds(min)
                        && level.getWorldBorder().isWithinBounds(min.relative(along, width)) && clearable(level, min, width, height, along)) {
                    best = min;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private static boolean clearable(ServerLevel level, BlockPos min, int width, int height, Direction along) {
        Direction across = along.getClockWise();
        for (int u = -1; u <= width; u++) {
            for (int v = -1; v <= height; v++) {
                for (int depth = -1; depth <= 1; depth++) {
                    BlockPos pos = min.relative(along, u).relative(across, depth).above(v);
                    BlockState state = level.getBlockState(pos);
                    if (state.is(Blocks.NETHER_PORTAL) || state.isPortalFrame(level, pos) || state.is(GatewayBlocks.GATEWAY_FRAME.get())
                            || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0.0F) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean fits(ServerLevel level, BlockPos min, int width, int height, Direction along) {
        for (int u = -1; u <= width; u++) {
            BlockPos column = min.relative(along, u);
            if (!level.getBlockState(column.below()).isSolid()) {
                return false;
            }
            for (int v = 0; v <= height; v++) {
                if (!open(level, column.above(v))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() && state.getFluidState().isEmpty() && !state.is(Blocks.NETHER_PORTAL);
    }
}
