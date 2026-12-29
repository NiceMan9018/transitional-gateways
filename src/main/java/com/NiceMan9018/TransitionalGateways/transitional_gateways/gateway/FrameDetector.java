package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * Finds the gateway opening a frame block belongs to: an in-plane flood fill of air next to the
 * clicked block, which must form a filled rectangle (1–21 wide, 2–21 high) whose four sides are all
 * gateway frame blocks. Corners are optional, as with Nether portals.
 */
public final class FrameDetector {
    private FrameDetector() {
    }

    public static Optional<GatewayFrame> detect(Level level, BlockPos frameBlock) {
        if (!isFrame(level, frameBlock)) {
            return Optional.empty();
        }
        for (Direction.Axis axis : new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z}) {
            Direction along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            for (Direction step : new Direction[] {along, along.getOpposite(), Direction.UP, Direction.DOWN}) {
                BlockPos start = frameBlock.relative(step);
                if (level.isEmptyBlock(start)) {
                    Optional<GatewayFrame> frame = fill(level, start, axis);
                    if (frame.isPresent()) {
                        return frame;
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<GatewayFrame> fill(Level level, BlockPos start, Direction.Axis axis) {
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        int minU = Integer.MAX_VALUE, maxU = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            int u = axis == Direction.Axis.X ? pos.getX() : pos.getZ();
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
            minY = Math.min(minY, pos.getY());
            maxY = Math.max(maxY, pos.getY());
            if (maxU - minU >= GatewayFrame.MAX_SIZE || maxY - minY >= GatewayFrame.MAX_SIZE) {
                return Optional.empty(); // leaks into the open
            }
            for (Direction d : new Direction[] {along, along.getOpposite(), Direction.UP, Direction.DOWN}) {
                BlockPos next = pos.relative(d);
                if (!seen.contains(next.asLong()) && level.isEmptyBlock(next)) {
                    seen.add(next.asLong());
                    queue.add(next);
                }
            }
        }
        int width = maxU - minU + 1;
        int height = maxY - minY + 1;
        if (height < 2 || seen.size() != width * height) {
            return Optional.empty(); // not a filled rectangle
        }
        BlockPos min = axis == Direction.Axis.X
                ? new BlockPos(minU, minY, start.getZ())
                : new BlockPos(start.getX(), minY, minU);
        GatewayFrame frame = new GatewayFrame(level.dimension(), min, axis, width, height);
        Direction alongDir = along;
        for (int u = 0; u < width; u++) {
            if (!isFrame(level, min.relative(alongDir, u).below()) || !isFrame(level, min.relative(alongDir, u).above(height))) {
                return Optional.empty();
            }
        }
        for (int v = 0; v < height; v++) {
            if (!isFrame(level, min.relative(alongDir.getOpposite()).above(v)) || !isFrame(level, min.relative(alongDir, width).above(v))) {
                return Optional.empty();
            }
        }
        return Optional.of(frame);
    }

    private static boolean isFrame(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(GatewayBlocks.GATEWAY_FRAME.get());
    }
}
