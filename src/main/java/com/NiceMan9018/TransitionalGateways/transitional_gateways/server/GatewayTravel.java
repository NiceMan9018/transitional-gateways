package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Walking through a gateway. Each server tick the movement since the last tick is tested against
 * nearby gateway surfaces (the player's own {@code xo} is reset to the current position just before
 * the player ticks, so the last position is tracked here); when it crosses one inside the opening, the player continues on
 * the partner's side with position, facing and speed carried through the transform.
 */
public final class GatewayTravel {
    private static final double NEAR = 8.0;
    private static final int COOLDOWN_TICKS = 5;
    private static final Map<UUID, Long> cooldown = new HashMap<>();
    private record Last(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, Vec3 position) {
    }
    private static final Map<UUID, Last> last = new HashMap<>();

    /** Counter for the self-test. */
    public static long travels;

    private GatewayTravel() {
    }

    public static void tick(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 to = player.position();
        Last previous = last.put(player.getUUID(), new Last(level.dimension(), to));
        GatewayData data = GatewayData.get(level.getServer());
        if (previous == null || previous.dimension() != level.dimension() || !data.hasGatewaysIn(level.dimension())
                || player.isPassenger() || player.isSpectator()) {
            return;
        }
        long now = level.getGameTime();
        Long until = cooldown.get(player.getUUID());
        if (until != null && now < until) {
            return;
        }
        Vec3 from = previous.position();
        if (from.distanceToSqr(to) < 1.0E-8 || from.distanceToSqr(to) > 100.0) {
            return; // standing still, or a teleport rather than movement
        }
        for (GatewayData.Gateway gateway : data.in(level.dimension())) {
            GatewayFrame frame = gateway.frame();
            if (frame.center().distanceToSqr(to) > NEAR * NEAR) {
                continue;
            }
            if (crosses(frame, from, to)) {
                GatewayData.Gateway partner = data.partnerOf(gateway);
                ServerLevel target = partner == null ? null : level.getServer().getLevel(partner.frame().dimension());
                if (target != null) {
                    GatewayServerEvents.leaving(player, partner);
                    if (!travel(player, gateway.id(), frame, partner.frame(), target, to, now)) {
                        return;
                    }
                    GatewayServerEvents.sync(player); // before the answer: the client opens the view back with it
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads.Crossed(gateway.id()));
                    return;
                }
            }
        }
    }

    /** The feet path crosses the surface, and the player's body fits inside the opening there. */
    public static boolean crosses(GatewayFrame frame, Vec3 from, Vec3 to) {
        return frame.crossing(from, to, 1.0) != null;
    }

    /** @return false if another mod kept them here */
    private static boolean travel(ServerPlayer player, UUID gateway, GatewayFrame source, GatewayFrame destination, ServerLevel target,
                               Vec3 feet, long now) {
        GatewayTransform transform = GatewayTransform.between(source, destination);
        Vec3 position = transform.position(feet);
        Vec3 speed = transform.direction(player.getDeltaMovement());
        float yaw = transform.yaw(player.getYRot());
        boolean sameLevel = target == player.serverLevel();
        if (!sameLevel) {
            HeldChunks.leaving(player, target);
            player.changeDimension(new DimensionTransition(target, position, speed, yaw, player.getXRot(), DimensionTransition.DO_NOTHING));
        } else if (!HeldChunks.moveWithin(player, gateway, position, yaw)) {
            return false;
        } else {
            // Not sent to the player: only their own game knows how fast they walk or fall (here it is next to nothing), and carries
            // it over itself. Told this, they would lose half their speed for a moment.
            player.setDeltaMovement(speed);
        }
        EndPortals.arrived(player, destination);
        cooldown.put(player.getUUID(), now + COOLDOWN_TICKS); // every dimension shares the Overworld's game time
        last.put(player.getUUID(), new Last(target.dimension(), position));
        travels++;
        return true;
    }

    public static void forget(ServerPlayer player) {
        cooldown.remove(player.getUUID());
        last.remove(player.getUUID());
    }
}
