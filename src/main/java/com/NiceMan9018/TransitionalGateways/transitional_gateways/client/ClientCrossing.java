package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The time between the player walking through a gateway and the server's answer, which is as long as the
 * connection is slow. The server decides about the crossing; meanwhile the player keeps moving in the old
 * world, but sees the far one, and on arrival carries on from where they have got to, not from where the
 * server saw them cross. The server checks that last bit as it checks any movement. The same goes for a vehicle
 * they steer ({@link CarriedVehicle}).
 */
final class ClientCrossing {
    /** No answer for this long: the server did not see a crossing, so the old world is shown again. */
    private static final int GIVE_UP_TICKS = 100;
    /** The answer follows the change of place at once; later than this it is not coming. */
    private static final int ANSWER_TICKS = 20;
    /** Farther than this in one tick is a teleport. */
    private static final double JUMP = 4.0;

    @Nullable
    private static ClientCrossing current;
    @Nullable
    private static Level lastLevel;
    private static Vec3 last = Vec3.ZERO;

    private final GatewayPayloads.GatewayInfo gateway;
    private final Level level;
    /** The side the player came from: the sign along the frame's normal. */
    private final double side;
    private Vec3 position;
    /** Where they were a tick before: frames are drawn in between. */
    private Vec3 oldPosition;
    private Vec3 motion;
    private float yaw;
    private float pitch;
    private float oldYaw;
    private float oldPitch;
    private boolean moved;
    private int ticks;
    /** What the player steers through it, if anything. */
    @Nullable
    private CarriedVehicle vehicle;

    private final boolean onFoot;

    /** The vehicle the player is in, wherever that is: if the server takes it through before it gets there here. */
    @Nullable
    private static CarriedVehicle aboard;
    private static int aboardAge;
    private static List<GatewayPayloads.GatewayInfo> aboardNear = List.of();

    /** The far end the player arrives at, until the picture is out of it too: between two ticks the eye is still behind it. */
    @Nullable
    private static GatewayFrame arrivedAt;
    private static double arrivedSide;
    private static int arrivedTicks;

    /** The far end the player still has to come out of, seen from behind: it takes nobody. */
    @Nullable
    private static GatewayFrame emerging;
    private static double emergingSide;
    private static int emergingTicks;

    /** On the other side, but not in their vehicle yet. */
    @Nullable
    private static CarriedVehicle boarding;
    private static int boardingTicks;
    /** The server's vehicle follows as soon as its chunk is there. */
    private static final int BOARDING_TICKS = 40;

    private ClientCrossing(GatewayPayloads.GatewayInfo gateway, LocalPlayer player, Vec3 from) {
        this.gateway = gateway;
        this.level = player.level();
        this.side = Math.signum(along(gateway.frame(), from));
        this.motion = player.getDeltaMovement();
        look(player);
        onFoot = !player.isPassenger();
        if (CarriedVehicle.steers(player)) {
            vehicle = new CarriedVehicle(player.getRootVehicle(), player);
            showVehicle();
        }
    }

    private void showVehicle() {
        if (vehicle != null) {
            vehicle.show(GatewayClient.levelBehind(gateway.id()), GatewayTransform.between(gateway.frame(), gateway.target()));
        }
    }

    private static void end() {
        if (current != null && current.vehicle != null) {
            current.vehicle.remove();
        }
        current = null;
    }

    private static void endBoarding() {
        if (boarding != null) {
            boarding.remove();
            boarding = null;
        }
    }

    /**
     * Whether this eye is really on the far side of the gateway already, or not yet out of it: the player's world changes when
     * the server says so, the picture when the eye is through.
     */
    static boolean isThrough(GatewayPayloads.GatewayInfo gateway, Vec3 eye) {
        ClientCrossing crossing = current;
        if (crossing != null && !crossing.moved && crossing.gateway.id().equals(gateway.id())) {
            return along(gateway.frame(), eye) * crossing.side < 0.0;
        }
        return gateway.frame().equals(arrivedAt) && along(arrivedAt, eye) * arrivedSide < 0.0;
    }

    /** The player is in the world they walked into, but the server has not said yet that it was this gateway. */
    static void onLevelChanged(GatewayPayloads.GatewayInfo back) {
        if (current != null && current.gateway.target().equals(back.frame())) {
            arrive(current.gateway, current.side);
        }
    }

    /** @param side the side of this gateway's frame they went in from */
    private static void arrive(GatewayPayloads.GatewayInfo gateway, double side) {
        Vec3 ahead = GatewayTransform.between(gateway.frame(), gateway.target()).direction(gateway.frame().normal().scale(-side));
        arrivedAt = gateway.target();
        arrivedSide = Math.signum(ahead.dot(arrivedAt.normal()));
        arrivedTicks = 0;
    }

    /** Before each frame: the server may just have put the player into their vehicle, somewhere they have long passed. */
    static void frame() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (boarding != null && player != null && player.getVehicle() != null) {
            boarding.handOver(player.getVehicle(), player);
            boarding = null;
            lastLevel = player.level();
            last = player.getRootVehicle().position();
        }
    }

    private static void board(LocalPlayer player) {
        if (++boardingTicks > BOARDING_TICKS || player.input.shiftKeyDown || !player.isAlive()) {
            endBoarding();
            return;
        }
        if (player.getVehicle() == null) {
            boarding.drift(player);
            boarding.show(player.clientLevel, null);
        }
        frame();
    }

    static void tick(LocalPlayer player, List<GatewayPayloads.GatewayInfo> shown) {
        if (boarding != null) {
            board(player);
        }
        if (emerging != null && (++emergingTicks > BOARDING_TICKS || !player.isPassenger() && boarding == null
                || player.level().dimension() != emerging.dimension()
                || along(emerging, player.getEyePosition()) * emergingSide < -0.1 && along(emerging, player.getRootVehicle().position()) * emergingSide < -0.1)) {
            emerging = null;
        }
        if (arrivedAt != null && (++arrivedTicks > BOARDING_TICKS || player.level().dimension() != arrivedAt.dimension()
                || along(arrivedAt, player.getEyePosition()) * arrivedSide > 0.0 && along(arrivedAt, player.getEyePosition(0.0F)) * arrivedSide > 0.0)) {
            arrivedAt = null;
        }
        Entity body = player.getRootVehicle();
        if (body != player && player.getVehicle() == body) {
            if (aboard == null || !aboard.isOf(body)) {
                aboard = new CarriedVehicle(body, player);
            } else {
                aboard.follow(body, player);
            }
            aboardAge = 0;
            aboardNear = shown;
        } else if (++aboardAge > 3) {
            aboard = null;
        }
        Vec3 at = body.position();
        boolean continuous = player.level() == lastLevel && at.distanceToSqr(last) < JUMP * JUMP;
        Vec3 from = last;
        lastLevel = player.level();
        last = at;
        ClientCrossing crossing = current;
        if (crossing != null) {
            crossing.tick(player, body, at, continuous);
        } else if (continuous) {
            detect(player, body, from, at, shown);
        }
    }

    private static void detect(LocalPlayer player, Entity body, Vec3 from, Vec3 at, List<GatewayPayloads.GatewayInfo> shown) {
        if (emerging != null || player.isSpectator()) {
            return;
        }
        for (GatewayPayloads.GatewayInfo gateway : shown) {
            // Not back into the one they are just coming out of: a rounding error would do.
            if (gateway.frame().dimension() == player.level().dimension() && !gateway.frame().equals(arrivedAt)
                    && gateway.frame().crossing(from, at, body == player ? 1.0 : Math.min(1.0, body.getBbHeight())) != null) {
                current = new ClientCrossing(gateway, player, from);
                return;
            }
        }
    }

    private void tick(LocalPlayer player, Entity body, Vec3 at, boolean continuous) {
        ticks++;
        if (!moved && (!continuous || player.level() != level)) {
            moved = true;
            ticks = 0;
        }
        if (moved) {
            if (ticks > ANSWER_TICKS || body != player && vehicle == null) {
                end(); // a vehicle someone else steers is wherever the server says
            }
        } else if (ticks > GIVE_UP_TICKS || along(gateway.frame(), at) * side > 0.0) {
            end(); // or stepped back: then the server's place is as good as any
        } else {
            if (vehicle != null) {
                if (body != player) {
                    vehicle.follow(body, player);
                } else {
                    vehicle.drift(player); // the server has begun to move them
                }
                showVehicle();
            }
            motion = player.getDeltaMovement();
            look(player);
        }
    }

    private void look(LocalPlayer player) {
        position = player.position();
        oldPosition = new Vec3(player.xo, player.yo, player.zo);
        oldYaw = player.yRotO;
        oldPitch = player.xRotO;
        yaw = player.getYRot();
        pitch = player.getXRot();
    }

    private static void goOn(CarriedVehicle vehicle, GatewayPayloads.GatewayInfo gateway, LocalPlayer player, boolean early) {
        endBoarding();
        aboard = null;
        vehicle.arrive(GatewayTransform.between(gateway.frame(), gateway.target()), player);
        if (early && vehicle.emerge(gateway.target(), player)) {
            emerging = gateway.target();
            emergingSide = Math.signum(along(emerging, player.getEyePosition()));
            emergingTicks = 0;
        }
        boarding = vehicle;
        boardingTicks = 0;
        frame();
        if (boarding != null) {
            boarding.show(player.clientLevel, null);
        }
        lastLevel = player.level();
        last = player.getRootVehicle().position();
    }

    /** The player goes on from where Aetherion set them down, which is where they had got to. */
    private boolean kept;
    /** Farther from that than this, the server means it. */
    private static final double KEEP = 8.0;

    /**
     * The server's word on where the player is comes right after the change of worlds, or a frame or two later: taken as it
     * is, the picture would jump back and forth until {@link #onCrossed}. The server gets its answer all the same.
     */
    static void placed(Runnable place) {
        ClientCrossing crossing = current;
        LocalPlayer player = Minecraft.getInstance().player;
        if (crossing == null || player == null || !crossing.onFoot || crossing.vehicle != null || player.isPassenger()
                || player.level() == crossing.level || player.level().dimension() != crossing.gateway.target().dimension()) {
            place.run();
            return;
        }
        Vec3 at = player.position();
        Vec3 before = new Vec3(player.xo, player.yo, player.zo);
        Vec3 going = player.getDeltaMovement();
        float yawNow = player.getYRot();
        float pitchNow = player.getXRot();
        float yawBefore = player.yRotO;
        float pitchBefore = player.xRotO;
        boolean here = GatewayTransform.between(crossing.gateway.frame(), crossing.gateway.target()).position(crossing.position).distanceTo(at) < JUMP;
        place.run();
        if (!here || player.position().distanceTo(at) > KEEP
                || !player.level().noCollision(player, player.getBoundingBox().move(at.subtract(player.position())))) {
            return;
        }
        player.setPos(at);
        player.xo = player.xOld = before.x;
        player.yo = player.yOld = before.y;
        player.zo = player.zOld = before.z;
        player.setDeltaMovement(going);
        player.setYRot(yawNow);
        player.setXRot(pitchNow);
        player.yRotO = yawBefore;
        player.xRotO = pitchBefore;
        crossing.kept = true;
    }

    /** The server has just taken the player through this gateway. */
    static void onCrossed(UUID gateway) {
        ClientCrossing crossing = current;
        current = null;
        LocalPlayer player = Minecraft.getInstance().player;
        if (crossing != null && crossing.gateway.id().equals(gateway)) {
            arrive(crossing.gateway, crossing.side);
        }
        if (player != null && aboard != null && (crossing == null || crossing.vehicle == null && !crossing.onFoot)) {
            for (GatewayPayloads.GatewayInfo info : aboardNear) {
                if (info.id().equals(gateway)) {
                    goOn(aboard, info, player, crossing == null);
                    if (emerging != null) {
                        arrivedAt = emerging;
                        arrivedSide = emergingSide == 0.0 ? 1.0 : -emergingSide;
                        arrivedTicks = 0;
                    }
                    return;
                }
            }
        }
        CarriedVehicle carried = crossing == null ? null : crossing.vehicle;
        if (crossing == null || player == null || !crossing.gateway.id().equals(gateway) || carried == null && player.isPassenger()) {
            if (carried != null) {
                carried.remove();
            }
            return;
        }
        if (crossing.kept) {
            lastLevel = player.level();
            last = player.position();
            return;
        }
        GatewayTransform transform = GatewayTransform.between(crossing.gateway.frame(), crossing.gateway.target());
        if (carried != null) {
            goOn(carried, crossing.gateway, player, false);
            return;
        }
        Vec3 position = transform.position(crossing.position);
        boolean fits = position.distanceToSqr(player.position()) < 64.0
                && player.level().noCollision(player, player.getBoundingBox().move(position.subtract(player.position())));
        if (fits) {
            player.setPos(position);
        }
        player.setDeltaMovement(transform.direction(crossing.motion));
        player.setYRot(transform.yaw(crossing.yaw));
        player.setXRot(crossing.pitch);
        player.setYHeadRot(player.getYRot());
        player.setYBodyRot(player.getYRot());
        player.yHeadRotO = player.getYRot();
        player.yBodyRotO = player.getYRot();
        player.yBob = player.getYRot();
        player.yBobO = player.getYRot();
        player.xBob = player.getXRot();
        player.xBobO = player.getXRot();
        player.setOldPosAndRot();
        if (fits) {
            // Still between the same two ticks: without this the first frame would skip ahead by up to a step.
            Vec3 old = transform.position(crossing.oldPosition);
            player.xo = player.xOld = old.x;
            player.yo = player.yOld = old.y;
            player.zo = player.zOld = old.z;
        }
        player.yRotO = player.getYRot() + crossing.oldYaw - crossing.yaw;
        player.xRotO = crossing.oldPitch;
        lastLevel = player.level();
        last = player.position();
    }

    /** Before each frame: moving on, turning between ticks, and what moved the player after the last tick's look. */
    static void follow(List<GatewayPayloads.GatewayInfo> shown) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (current == null && player != null && player.level() == lastLevel) {
            Entity body = player.getRootVehicle();
            Vec3 at = body.position();
            if (!at.equals(last) && at.distanceToSqr(last) < JUMP * JUMP) {
                detect(player, body, last, at, shown);
                if (current != null) {
                    last = at;
                }
            }
        }
        if (current != null && !current.moved && player != null && player.level() == current.level) {
            current.look(player);
        }
    }

    static void reset() {
        end();
        endBoarding();
        aboard = null;
        emerging = null;
        arrivedAt = null;
        aboardNear = List.of();
        lastLevel = null;
    }

    private static double along(GatewayFrame frame, Vec3 position) {
        return position.subtract(frame.center()).dot(frame.normal());
    }
}
