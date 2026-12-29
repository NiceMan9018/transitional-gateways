package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.BoatAccessor;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The vehicle the player goes through a gateway in, from the moment it crosses until they sit in it on the other
 * side. The server makes a new one there, where it saw the old one cross and standing still, and the player gets it
 * some ticks after they arrive. Until then a stand-in is shown on the far side and the player goes on with it; the
 * real one then takes over its place, direction and speed, which the server checks as any movement. If someone else
 * steers, it glides from there to where the server has it.
 */
final class CarriedVehicle {
    /** Farther than this from where the server put it, its place is the one that counts. */
    private static final double MAX_AHEAD = 8.0;
    private static int standIns;

    private final EntityType<?> type;
    @Nullable
    private final List<SynchedEntityData.DataValue<?>> data;
    private Vec3 position = Vec3.ZERO;
    private Vec3 oldPosition = Vec3.ZERO;
    private Vec3 motion = Vec3.ZERO;
    private float yaw;
    private float oldYaw;
    private float turn;
    /** From the vehicle to its driver's feet. */
    private Vec3 seat = Vec3.ZERO;
    private float driverYaw;
    private float driverPitch;
    @Nullable
    private Entity standIn;

    CarriedVehicle(Entity vehicle, LocalPlayer driver) {
        type = vehicle.getType();
        data = vehicle.getEntityData().getNonDefaultValues();
        follow(vehicle, driver);
    }

    /** Whether the player is the one who decides where their vehicle goes. */
    static boolean steers(LocalPlayer player) {
        Entity vehicle = player.getRootVehicle();
        return vehicle != player && player.getVehicle() == vehicle && vehicle.isControlledByLocalInstance();
    }

    void follow(Entity vehicle, LocalPlayer driver) {
        position = vehicle.position();
        oldPosition = new Vec3(vehicle.xo, vehicle.yo, vehicle.zo);
        motion = vehicle.isControlledByLocalInstance() ? vehicle.getDeltaMovement() : position.subtract(oldPosition);
        yaw = vehicle.getYRot();
        oldYaw = vehicle.yRotO;
        turn = vehicle instanceof BoatAccessor boat ? boat.gateways$deltaRotation() : 0.0F;
        seat = driver.position().subtract(position);
        look(driver);
    }

    private void look(LocalPlayer driver) {
        driverYaw = driver.getYRot();
        driverPitch = driver.getXRot();
    }

    /** A tick without a vehicle: the driver goes on as if they still sat in it. */
    void drift(LocalPlayer driver) {
        look(driver);
        advance(driver.level());
        carry(driver);
    }

    private void advance(Level level) {
        oldPosition = position;
        oldYaw = yaw;
        Vec3 step = Entity.collideBoundingBox(null, motion, type.getDimensions().makeBoundingBox(position), level, List.of());
        position = position.add(step);
        // Against a wall it stops; pressed onto the ground, as animals always are, it goes on.
        motion = new Vec3(step.x == motion.x ? motion.x : 0.0, motion.y, step.z == motion.z ? motion.z : 0.0);
        yaw += turn;
    }

    private void carry(LocalPlayer driver) {
        driver.setPos(position.add(seat));
        Vec3 old = oldPosition.add(seat);
        driver.xo = driver.xOld = old.x;
        driver.yo = driver.yOld = old.y;
        driver.zo = driver.zOld = old.z;
        driver.setDeltaMovement(Vec3.ZERO);
        driver.resetFallDistance();
    }

    boolean isOf(Entity vehicle) {
        return vehicle.getType() == type;
    }

    /**
     * A vehicle steered by someone else is shown a little behind where it is, so the server's answer can come before
     * it has reached the surface here. Then it still has to come out of the exit: from behind it if that is open,
     * or else it starts right before it.
     *
     * @param exit the far end; this vehicle has arrived there already
     * @return whether it comes from behind
     */
    boolean emerge(GatewayFrame exit, LocalPlayer rider) {
        Vec3 eye = position.add(seat).add(0.0, rider.getEyeHeight(), 0.0);
        double along = eye.subtract(exit.center()).dot(exit.normal());
        Vec3 ahead = exit.normal().scale(-along - Math.signum(along) * 0.1);
        // A Nether portal's own blocks are not drawn just after arriving, see ClientPortals.
        boolean clear = !exit.hasPortalBlocks() || exit.kind() == GatewayFrame.Kind.NETHER && ClientPortals.isHidden(exit);
        if (clear && !rider.level().getBlockCollisions(null, type.getDimensions().makeBoundingBox(position)
                .expandTowards(ahead).expandTowards(0.0, 1.5, 0.0).deflate(1.0E-3)).iterator().hasNext()) {
            return true;
        }
        position = position.add(ahead);
        oldPosition = oldPosition.add(ahead);
        carry(rider);
        return false;
    }

    /** The player is on the other side now, in the vehicle or not yet. */
    void arrive(GatewayTransform way, LocalPlayer driver) {
        position = way.position(position);
        oldPosition = way.position(oldPosition);
        motion = way.direction(motion);
        seat = way.direction(seat);
        float turned = way.yaw(0.0F);
        yaw += turned;
        oldYaw += turned;
        driverYaw += turned;
        if (driver.getVehicle() == null) {
            carry(driver);
            face(driver);
        }
    }

    /** They sit in the real one: it goes on from here. */
    void handOver(Entity vehicle, LocalPlayer driver) {
        remove();
        if (vehicle.getType() != type || vehicle.position().distanceToSqr(position) > MAX_AHEAD * MAX_AHEAD
                || vehicle.level().getBlockCollisions(null, vehicle.getBoundingBox().move(position.subtract(vehicle.position())).deflate(1.0E-3))
                        .iterator().hasNext()) {
            return;
        }
        Vec3 server = vehicle.position();
        float serverYaw = vehicle.getYRot();
        place(vehicle, position, oldPosition, yaw, oldYaw);
        if (vehicle.isControlledByLocalInstance()) {
            vehicle.setDeltaMovement(motion);
        } else {
            vehicle.lerpTo(server.x, server.y, server.z, serverYaw, vehicle.getXRot(), 10);
        }
        if (vehicle instanceof BoatAccessor boat) {
            boat.gateways$deltaRotation(turn);
        }
        vehicle.positionRider(driver);
        Vec3 old = driver.position().subtract(position).add(oldPosition);
        driver.xo = driver.xOld = old.x;
        driver.yo = driver.yOld = old.y;
        driver.zo = driver.zOld = old.z;
        face(driver);
    }

    private void face(LocalPlayer driver) {
        driver.setYRot(driverYaw);
        driver.setXRot(driverPitch);
        driver.setYHeadRot(driverYaw);
        driver.setYBodyRot(driverYaw);
        driver.yRotO = driver.yHeadRotO = driver.yBodyRotO = driverYaw;
        driver.xRotO = driverPitch;
        driver.yBob = driver.yBobO = driverYaw;
        driver.xBob = driver.xBobO = driverPitch;
    }

    private static void place(Entity entity, Vec3 position, Vec3 old, float yaw, float oldYaw) {
        entity.setPos(position);
        entity.xo = entity.xOld = old.x;
        entity.yo = entity.yOld = old.y;
        entity.zo = entity.zOld = old.z;
        entity.setYRot(yaw);
        entity.yRotO = oldYaw;
        if (entity instanceof LivingEntity living) {
            living.setYHeadRot(yaw);
            living.setYBodyRot(yaw);
            living.yHeadRotO = living.yBodyRotO = oldYaw;
        }
    }

    /**
     * Shows it in the world on the other side.
     *
     * @param way how to get there from where it is counted, or null when it is there
     */
    void show(@Nullable ClientLevel level, @Nullable GatewayTransform way) {
        if (standIn != null && standIn.level() != level) {
            remove();
        }
        if (level == null) {
            return;
        }
        boolean fresh = standIn == null;
        if (fresh) {
            standIn = type.create(level);
            if (standIn == null) {
                return;
            }
            // The server counts its ids up from zero, so it never uses these.
            standIn.setId(Integer.MIN_VALUE / 2 - standIns++ % 1000);
            standIn.setUUID(UUID.randomUUID());
            if (data != null) {
                standIn.getEntityData().assignValues(data);
            }
        }
        if (way == null) {
            place(standIn, position, oldPosition, yaw, oldYaw);
        } else {
            place(standIn, way.position(position), way.position(oldPosition), way.yaw(yaw), way.yaw(oldYaw));
        }
        if (fresh) {
            level.addEntity(standIn);
        }
    }

    void remove() {
        if (standIn != null && standIn.level() instanceof ClientLevel level && level.getEntity(standIn.getId()) == standIn) {
            level.removeEntity(standIn.getId(), Entity.RemovalReason.DISCARDED);
        }
        standIn = null;
    }
}
