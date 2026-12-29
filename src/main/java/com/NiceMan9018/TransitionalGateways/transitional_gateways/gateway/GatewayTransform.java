package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;

/**
 * Maps space around one gateway onto space around its partner: the centres coincide and the
 * surfaces line up, so walking through either face continues on the matching face of the partner
 * (the rotation takes this frame's normal onto the partner's). Used identically by the server
 * (teleport, which chunks to stream) and the client (where the camera looks from), so both agree.
 *
 * @param angle rotation about +Y in radians, same convention as JOML's {@code rotateY}
 */
public record GatewayTransform(Vec3 from, Vec3 to, double angle) {

    public static GatewayTransform between(GatewayFrame source, GatewayFrame target) {
        Vec3 a = source.normal();
        Vec3 b = target.normal();
        double angle = Math.atan2(b.x, b.z) - Math.atan2(a.x, a.z);
        return new GatewayTransform(source.center(), target.center(), angle);
    }

    public Vec3 position(Vec3 p) {
        return to.add(direction(p.subtract(from)));
    }

    public Vec3 direction(Vec3 v) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        return new Vec3(v.x * cos + v.z * sin, v.y, -v.x * sin + v.z * cos);
    }

    /** Minecraft yaw (degrees) after passing through. Yaw 0 faces +Z, 90 faces −X. */
    public float yaw(float yaw) {
        return yaw - (float) Math.toDegrees(angle);
    }

    /** The same transform as a matrix, for Aetherion's {@code PortalTransform}. */
    public Matrix4d matrix() {
        return new Matrix4d().translation(to.x, to.y, to.z).rotateY(angle).translate(-from.x, -from.y, -from.z);
    }
}
