package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Lit End portals as gateway frames: three by three portal blocks, whatever stands around them. */
public final class EndFrames {
    public static final int SIZE = 3;
    /**
     * Where they lead, as with Immersive Portals: high above the main island, for a look at it from the portal and a
     * slow fall onto it. Not over its middle, where the way home is: arrivals would drop right into it. The
     * obsidian pillars stand farther out.
     */
    public static final GatewayFrame EXIT = new GatewayFrame(Level.END, new BlockPos(19, 120, -1), Direction.Axis.Y,
            SIZE, SIZE, GatewayFrame.Kind.END_EXIT);

    private EndFrames() {
    }

    /** The whole portal the block at {@code pos} belongs to. Its chunks must be loaded. */
    public static Optional<GatewayFrame> detect(Level level, BlockPos pos) {
        if (!portal(level, pos)) {
            return Optional.empty();
        }
        BlockPos min = pos;
        for (int i = 0; i < SIZE && portal(level, min.west()); i++) {
            min = min.west();
        }
        for (int i = 0; i < SIZE && portal(level, min.north()); i++) {
            min = min.north();
        }
        for (int x = -1; x <= SIZE; x++) {
            for (int z = -1; z <= SIZE; z++) {
                boolean inside = x >= 0 && x < SIZE && z >= 0 && z < SIZE;
                if (portal(level, min.offset(x, 0, z)) != inside) {
                    return Optional.empty(); // another shape: not one that eyes of ender make
                }
            }
        }
        return Optional.of(new GatewayFrame(level.dimension(), min.immutable(), Direction.Axis.Y, SIZE, SIZE, GatewayFrame.Kind.END));
    }

    private static boolean portal(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(Blocks.END_PORTAL);
    }
}
