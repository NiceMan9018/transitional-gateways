package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import java.util.Optional;
import java.util.function.BiPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;

/** Lit Nether portals as gateway frames: the opening keeps its portal blocks, corners do not count. */
public final class NetherFrames {
    private static final int MIN_WIDTH = 2;
    private static final int MIN_HEIGHT = 3;

    /** Set by the client: whether it knows the portal block there as part of a linked pair. */
    @Nullable
    public static BiPredicate<Level, BlockPos> linkedOnClient;

    private NetherFrames() {
    }

    /**
     * Whether a block may be in an opening: one that is not a full cube, such as rails, a carpet or a torch. No fluids and
     * no fire. In a Nether portal it takes the place of a portal block, which comes back when it is gone.
     */
    public static boolean fits(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty() && !(state.getBlock() instanceof Portal)
                && !(state.getBlock() instanceof BaseFireBlock) && !state.is(Blocks.MOVING_PISTON)
                && !state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static boolean fills(BlockState state, BlockState portal) {
        return state == portal || fits(state);
    }

    /** Whether the portal is still whole. Its chunks must be loaded. */
    public static boolean intact(Level level, GatewayFrame frame) {
        BlockState portal = portal(frame);
        return frame.interior().stream().allMatch(pos -> fills(level.getBlockState(pos), portal)) && bordered(level, frame);
    }

    public static BlockState portal(GatewayFrame frame) {
        return Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, frame.axis());
    }

    private static boolean bordered(Level level, GatewayFrame frame) {
        return frame.border().stream().allMatch(edge -> frame.isCorner(edge) || level.getBlockState(edge).isPortalFrame(level, edge));
    }

    /** The whole portal the block at {@code pos} belongs to. Its chunks must be loaded. */
    public static Optional<GatewayFrame> detect(Level level, BlockPos pos) {
        BlockState portal = level.getBlockState(pos);
        if (!portal.is(Blocks.NETHER_PORTAL)) {
            return Optional.empty();
        }
        Direction.Axis axis = portal.getValue(NetherPortalBlock.AXIS);
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        BlockPos min = pos;
        for (int i = 0; i < GatewayFrame.MAX_SIZE && fills(level.getBlockState(min.below()), portal); i++) {
            min = min.below();
        }
        for (int i = 0; i < GatewayFrame.MAX_SIZE && fills(level.getBlockState(min.relative(along, -1)), portal); i++) {
            min = min.relative(along, -1);
        }
        int width = 1;
        while (width <= GatewayFrame.MAX_SIZE && fills(level.getBlockState(min.relative(along, width)), portal)) {
            width++;
        }
        int height = 1;
        while (height <= GatewayFrame.MAX_SIZE && fills(level.getBlockState(min.above(height)), portal)) {
            height++;
        }
        if (width < MIN_WIDTH || height < MIN_HEIGHT || width > GatewayFrame.MAX_SIZE || height > GatewayFrame.MAX_SIZE) {
            return Optional.empty();
        }
        GatewayFrame frame = new GatewayFrame(level.dimension(), min.immutable(), axis, width, height, GatewayFrame.Kind.NETHER);
        return intact(level, frame) ? Optional.of(frame) : Optional.empty();
    }
}
