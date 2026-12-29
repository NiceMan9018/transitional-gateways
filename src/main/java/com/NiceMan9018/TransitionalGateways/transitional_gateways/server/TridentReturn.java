package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.phys.Vec3;

/**
 * Loyalty across gateways. Vanilla steers a returning trident to its owner's coordinates whatever world
 * they are in; here it goes by the gateway that leads there. One that went through a gateway and has no
 * way back any more drops as an item. Server thread only.
 */
public final class TridentReturn {
    /** Set on a trident that has been through a gateway, so that others keep to vanilla's rules. */
    private static final String TRAVELLED = TransitionalGateways.MODID + ":travelled";
    /** A gateway farther away than this is no way back: the trident would leave the loaded chunks. */
    private static final double MAX_DETOUR = 256.0;
    /** It goes through walls and only roughly at its target, so near the middle of the opening is through it. */
    private static final double REACHED = 1.0;

    /** The part of {@link ThrownTrident} that says whether it is on its way back. */
    public interface Returning {
        boolean gateways$returning();
    }

    private TridentReturn() {
    }

    static boolean returning(Entity entity) {
        return entity instanceof ThrownTrident trident && ((Returning) trident).gateways$returning();
    }

    static void travelled(Entity arrived) {
        if (arrived instanceof ThrownTrident) {
            arrived.getPersistentData().putBoolean(TRAVELLED, true);
        }
    }

    /** From {@code ThrownTridentMixin}: where a returning trident flies to. */
    public static Vec3 target(ThrownTrident trident, Entity owner) {
        if (trident.level() instanceof ServerLevel level) {
            GatewayData.Gateway way = way(GatewayData.get(level.getServer()), trident, owner);
            if (way != null) {
                trident.hasImpulse = true; // clients steer it straight to the owner, so tell them each tick
                return way.frame().center();
            }
        }
        return owner.getEyePosition();
    }

    /** @return true when the trident is gone from this level and must not tick */
    static boolean beforeTick(ThrownTrident trident, ServerLevel level) {
        Entity owner = trident.getOwner();
        if (owner == null || !owner.isAlive() || owner.isSpectator()) {
            return false; // vanilla waits or drops it
        }
        GatewayData data = GatewayData.get(level.getServer());
        GatewayData.Gateway way = way(data, trident, owner);
        if (way == null) {
            if (owner.level() == level || !trident.getPersistentData().getBoolean(TRAVELLED)) {
                return false;
            }
            if (trident.pickup == AbstractArrow.Pickup.ALLOWED) {
                trident.spawnAtLocation(trident.getPickupItemStackOrigin().copy(), 0.1F);
            }
            trident.discard();
            return true;
        }
        Vec3 center = way.frame().center();
        Vec3 from = trident.position();
        Vec3 step = trident.getDeltaMovement();
        double length = step.lengthSqr();
        double t = length < 1.0E-8 ? 0.0 : Math.clamp(center.subtract(from).dot(step) / length, 0.0, 1.0);
        if (from.add(step.scale(t)).distanceToSqr(center) > REACHED * REACHED) {
            return false;
        }
        Entity arrived = EntityTravel.travel(data, way, trident, center);
        return arrived != null && arrived != trident;
    }

    /** The gateway by which it is nearest to the owner, or null for straight there (or no way at all). */
    @Nullable
    private static GatewayData.Gateway way(GatewayData data, ThrownTrident trident, Entity owner) {
        Vec3 from = trident.position();
        double shortest = owner.level() == trident.level() ? from.distanceTo(owner.getEyePosition()) : Double.MAX_VALUE;
        GatewayData.Gateway best = null;
        for (GatewayData.Gateway gateway : data.in(trident.level().dimension())) {
            GatewayData.Gateway partner = data.partnerOf(gateway);
            double there = gateway.frame().center().distanceTo(from);
            if (partner == null || partner.frame().dimension() != owner.level().dimension() || there > MAX_DETOUR) {
                continue;
            }
            double all = there + partner.frame().center().distanceTo(owner.getEyePosition());
            if (all < shortest) {
                shortest = all;
                best = gateway;
            }
        }
        return best;
    }
}
