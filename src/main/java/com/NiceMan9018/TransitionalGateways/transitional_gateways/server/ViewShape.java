package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * The chunks of the far side a player needs: those that show through the opening, and {@link #EXIT_CHUNKS} around the
 * exit, for a player who comes through backwards. Right before the portal, facing it, all of them: a step
 * later they can look anywhere.
 */
final class ViewShape {
    static final int EXIT_CHUNKS = 4;
    /** Half a chunk's diagonal, a chunk beside it (without which it is not meshed), and room for the player to move. */
    private static final double MARGIN = 11.4 + 16.0 + 6.0;
    private static final double ENTERING = 8.0;
    /** Nearer than this, a portal the player has their back to is not kept in view. */
    private static final double TURNED = 16.0;

    final ChunkPos exit;
    private final boolean all;
    private final boolean cone;
    private final double x, z;
    /** Unit vectors into the opening, seen from the camera, across its left and right edge. */
    private double leftX, leftZ, rightX, rightZ;

    /**
     * @param camera the player's eye, carried through the gateway
     * @param look   where they look, carried through it too
     * @param around their camera is there itself (third person)
     */
    ViewShape(GatewayFrame frame, Vec3 camera, Vec3 look, boolean around) {
        Vec3 centre = frame.center();
        exit = new ChunkPos(net.minecraft.core.BlockPos.containing(centre));
        x = camera.x;
        z = camera.z;
        Vec3 to = centre.subtract(camera);
        double distance = to.length();
        boolean facing = look.dot(to) > 0.0;
        boolean flat = Math.abs(frame.normal().y) > 0.5;
        all = around || flat || facing && distance < ENTERING;
        cone = facing || distance > TURNED;
        double depth = Math.abs(to.dot(frame.normal()));
        if (all || !cone) {
            return;
        }
        Vec3 normal = to.dot(frame.normal()) < 0.0 ? frame.normal().scale(-1.0) : frame.normal();
        if (depth < 1.0) {
            leftX = rightX = normal.x; // beside the opening: all before it
            leftZ = rightZ = normal.z;
            return;
        }
        Vec3 half = frame.right().scale(frame.width() / 2.0);
        Vec3 a = to.subtract(half);
        Vec3 b = to.add(half);
        double cross = a.x * b.z - a.z * b.x;
        Vec3 first = cross > 0.0 ? a : b;
        Vec3 second = cross > 0.0 ? b : a;
        double l = Math.hypot(first.x, first.z);
        double r = Math.hypot(second.x, second.z);
        leftX = -first.z / l;
        leftZ = first.x / l;
        rightX = second.z / r;
        rightZ = -second.x / r;
    }

    boolean contains(int chunkX, int chunkZ) {
        // One more than is meshed: a section needs the chunks around it.
        if (all || Math.max(Math.abs(chunkX - exit.x), Math.abs(chunkZ - exit.z)) <= EXIT_CHUNKS + 1) {
            return true;
        }
        if (!cone) {
            return false;
        }
        double dx = chunkX * 16 + 8 - x;
        double dz = chunkZ * 16 + 8 - z;
        return dx * leftX + dz * leftZ > -MARGIN && dx * rightX + dz * rightZ > -MARGIN;
    }
}
