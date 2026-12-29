package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.PortalShape;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Which of a gateway's two worlds the camera is in. Not always the player's: a third-person camera can be on the other
 * side of the opening, and for a moment around a crossing the player's eye is, while the server or the picture between two
 * ticks lags behind. Then the far world is all around the camera, and the player's own shows back through the opening.
 */
public final class CameraSide {
    /** Nearer to the surface than this it would be cut by the near plane. */
    private static final double NEAR = 0.15;
    /** Reaches to within half a degree of the surface's own plane. */
    private static final double SHEET_SIZE = 64.0;

    private CameraSide() {
    }

    /**
     * What to draw the far world on.
     *
     * @param eye     the player's
     * @param showing whether there is something to see in the opening yet
     */
    static PortalShape shape(GatewayPayloads.GatewayInfo info, Vec3 eye, Vec3 camera, boolean detached, boolean showing) {
        GatewayFrame frame = info.frame();
        boolean pending = ClientCrossing.isThrough(info, eye);
        double off = camera.subtract(frame.center()).dot(frame.normal());
        if (!showing && !pending) {
            return GatewayClient.shape(frame, off >= 0.0);
        }
        boolean through = pending != (detached && frame.crossing(eye, camera, 0.0) != null);
        if (Math.abs(off) < NEAR && (pending || inOpening(frame, camera))) {
            // All directions away from the player's world, on a sheet right before the camera.
            Vec3 far = frame.normal().scale(off >= 0.0 == through ? 1.0 : -1.0);
            return new PortalShape.Rect(camera.add(far.scale(NEAR)), far.scale(-1.0), frame.up(), SHEET_SIZE, SHEET_SIZE);
        }
        PortalShape.Rect surface = GatewayClient.shape(frame, off >= 0.0);
        return through ? new PortalShape.Around(surface) : surface;
    }

    private static boolean inOpening(GatewayFrame frame, Vec3 at) {
        Vec3 offset = at.subtract(frame.center());
        return Math.abs(offset.dot(frame.right())) <= frame.width() / 2.0 && Math.abs(offset.dot(frame.up())) <= frame.height() / 2.0;
    }

    /**
     * Whether a place right beside the eye is in the far world. In the frames between two ticks the eye can still be before the
     * surface while the player is behind it already; and the place can be on the other side of the surface than the eye.
     */
    private static boolean isFar(GatewayPayloads.GatewayInfo info, Vec3 eye, Vec3 at) {
        return ClientCrossing.isThrough(info, at) || !ClientCrossing.isThrough(info, eye) && info.frame().crossing(eye, at, 0.0) != null;
    }

    /**
     * What the third-person camera bumps into on its way back from the eye, which can lead through an opening.
     *
     * @param eye  where it is in this frame
     * @param from right beside it
     */
    public static BlockHitResult clip(BlockGetter level, Vec3 eye, Vec3 from, Vec3 to, ClipContext context, net.minecraft.world.entity.Entity entity) {
        for (GatewayPayloads.GatewayInfo info : GatewayClient.showing()) {
            ClientLevel far = GatewayClient.levelBehind(info.id());
            if (far == null || info.frame().dimension() != entity.level().dimension()) {
                continue;
            }
            boolean fromFar = isFar(info, eye, from);
            Vec3 surface = info.frame().crossing(from, to, 0.0);
            if (surface == null && !fromFar) {
                continue;
            }
            if (surface == null) {
                return clipFar(far, info, from, to, entity);
            }
            BlockHitResult first = fromFar ? clipFar(far, info, from, surface, entity) : clipHere(level, from, surface, entity);
            if (first.getType() != HitResult.Type.MISS) {
                return first;
            }
            return fromFar ? clipHere(level, surface, to, entity) : clipFar(far, info, surface, to, entity);
        }
        return level.clip(context);
    }

    private static BlockHitResult clipHere(BlockGetter level, Vec3 from, Vec3 to, net.minecraft.world.entity.Entity entity) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
    }

    private static BlockHitResult clipFar(ClientLevel far, GatewayPayloads.GatewayInfo info, Vec3 from, Vec3 to, net.minecraft.world.entity.Entity entity) {
        GatewayTransform there = GatewayTransform.between(info.frame(), info.target());
        BlockHitResult hit = clipHere(far, there.position(from), there.position(to), entity);
        Vec3 back = GatewayTransform.between(info.target(), info.frame()).position(hit.getLocation());
        return hit.getType() == HitResult.Type.MISS ? BlockHitResult.miss(back, hit.getDirection(), hit.getBlockPos())
                : new BlockHitResult(back, hit.getDirection(), hit.getBlockPos(), hit.isInside());
    }
}
