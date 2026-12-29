package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.NetherPortals;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What a player aims at ends at the surface of a gateway: behind it they see the far side, and must not click
 * on what is hidden there in their own world. What is in front, also in the opening itself, is not affected.
 */
public final class Surfaces {
    /** Set by the client: the openings one sees through in this level. */
    @Nullable
    public static Function<Level, List<GatewayFrame>> onClient;

    private Surfaces() {
    }

    /** @return the hit, or a miss at the surface in front of it */
    public static HitResult stop(Level level, Vec3 eye, HitResult hit) {
        List<GatewayFrame> frames = level instanceof ServerLevel server
                ? GatewayData.get(server.getServer()).in(level.dimension()).stream().map(GatewayData.Gateway::frame).toList()
                : onClient == null ? List.of() : onClient.apply(level);
        Vec3 end = null;
        for (GatewayFrame frame : frames) {
            Vec3 at = frame.axis() == Direction.Axis.Y ? null : frame.crossing(eye, hit.getLocation(), 0.0);
            if (at != null && (end == null || at.distanceToSqr(eye) < end.distanceToSqr(eye))) {
                end = at;
            }
        }
        if (end == null) {
            return hit;
        }
        Vec3 way = end.subtract(eye);
        return BlockHitResult.miss(end, Direction.getNearest(way.x, way.y, way.z), BlockPos.containing(end));
    }

    /** Whether this portal block is part of a linked pair: seen and walked through, and not to be clicked on. */
    public static boolean linked(Level level, BlockPos pos) {
        return level instanceof ServerLevel server ? NetherPortals.handles(server, pos)
                : level.isClientSide && NetherFrames.linkedOnClient != null && NetherFrames.linkedOnClient.test(level, pos);
    }
}
