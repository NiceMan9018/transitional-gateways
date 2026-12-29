package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.AbstractArrowAccessor;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.ServerGamePacketListenerAccessor;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * Everything but walking players through gateways: mobs, items, vehicles with their riders, projectiles.
 * Each server tick the movement of entities near a gateway is tested against its surface, like
 * {@link GatewayTravel} does for players. Projectiles are also tested before they move, as one tick can
 * take them through the opening and into whatever stands behind it. Vanilla's own dimension change does
 * the move, so its rules hold: no Ender Dragon, Wither or fishing hook. Server thread only.
 */
public final class EntityTravel {
    /** Entities this close to an opening are followed. */
    private static final double NEAR = 4.0;
    /** A longer step is a teleport, not movement. */
    private static final double MAX_STEP = 10.0;
    private static final double PAST_SURFACE = 0.01;
    private static final int TICKET_RADIUS = 3;

    /**
     * Where entities near gateways were last tick, by entity id. Their own old position will not do:
     * a vehicle steered by a player is moved by that player's packets, which overwrite it.
     */
    private static Int2ObjectOpenHashMap<Vec3> last = new Int2ObjectOpenHashMap<>();

    /** Counter for the self-test. */
    public static long travels;

    private EntityTravel() {
    }

    static void reset() {
        last.clear();
    }

    static void tick(MinecraftServer server) {
        GatewayData data = GatewayData.get(server);
        if (data.all().isEmpty()) {
            last.clear();
            return;
        }
        Int2ObjectOpenHashMap<Vec3> now = new Int2ObjectOpenHashMap<>();
        IntOpenHashSet moved = new IntOpenHashSet();
        for (GatewayData.Gateway gateway : List.copyOf(data.all())) {
            GatewayFrame frame = gateway.frame();
            ServerLevel level = server.getLevel(frame.dimension());
            if (level == null || !frame.isEntrance()) {
                continue;
            }
            for (Entity entity : level.getEntities((Entity) null, opening(frame).inflate(NEAR), EntityTravel::mayTravel)) {
                if (moved.contains(entity.getId()) || TridentReturn.returning(entity)) {
                    continue;
                }
                Vec3 to = entity.position();
                Vec3 from = last.get(entity.getId());
                if (from == null) {
                    from = new Vec3(entity.xo, entity.yo, entity.zo);
                }
                if (from.distanceToSqr(to) <= MAX_STEP * MAX_STEP
                        && frame.crossing(from, to, entity instanceof Projectile ? 0.0 : Math.min(1.0, entity.getBbHeight())) != null) {
                    Entity arrived = travel(data, gateway, entity, to);
                    if (arrived != null) {
                        moved.add(arrived.getId());
                        now.put(arrived.getId(), arrived.position());
                        continue;
                    }
                }
                now.put(entity.getId(), to);
            }
        }
        last = now;
    }

    /**
     * Before a projectile's tick: if this tick's movement leads through a gateway with nothing in the
     * way, it goes on from the partner's surface.
     *
     * @return true when the projectile was replaced by one in another level, so this one must not tick
     */
    static boolean beforeTick(Projectile projectile) {
        if (!(projectile.level() instanceof ServerLevel level) || !mayTravel(projectile)) {
            return false;
        }
        if (TridentReturn.returning(projectile)) {
            return TridentReturn.beforeTick((net.minecraft.world.entity.projectile.ThrownTrident) projectile, level);
        }
        if (projectile instanceof AbstractArrow && ((AbstractArrowAccessor) projectile).gateways$inGround()) {
            return false;
        }
        GatewayData data = GatewayData.get(level.getServer());
        if (!data.hasGatewaysIn(level.dimension())) {
            return false;
        }
        Vec3 from = projectile.position();
        Vec3 to = from.add(projectile.getDeltaMovement());
        for (GatewayData.Gateway gateway : data.in(level.dimension())) {
            Vec3 hit = gateway.frame().crossing(from, to, 0.0);
            if (hit == null || blocked(level, projectile, from, hit)) {
                continue;
            }
            Vec3 direction = projectile.getDeltaMovement().normalize();
            Entity arrived = travel(data, gateway, projectile, hit.add(direction.scale(PAST_SURFACE)));
            if (arrived != null) {
                last.remove(arrived.getId());
                return arrived != projectile;
            }
        }
        return false;
    }

    private static boolean blocked(ServerLevel level, Projectile projectile, Vec3 from, Vec3 hit) {
        if (level.clip(new ClipContext(from, hit, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, projectile)).getType()
                != HitResult.Type.MISS) {
            return true;
        }
        AABB path = projectile.getBoundingBox().expandTowards(hit.subtract(from)).inflate(1.0);
        Entity owner = projectile.getOwner();
        return ProjectileUtil.getEntityHitResult(level, projectile, from, hit, path,
                e -> e.canBeHitByProjectile() && (owner == null || !owner.isPassengerOfSameVehicle(e))) != null;
    }

    private static boolean mayTravel(Entity entity) {
        // Riders go with their vehicle; players on foot are GatewayTravel's.
        return !(entity instanceof ServerPlayer) && !(entity instanceof PartEntity<?>) && !entity.isPassenger()
                && !entity.isRemoved() && entity.canUsePortal(true);
    }

    private static AABB opening(GatewayFrame frame) {
        Vec3 half = frame.right().scale(frame.width() / 2.0).add(frame.up().scale(frame.height() / 2.0));
        return new AABB(frame.center().subtract(half), frame.center().add(half));
    }

    /** @return the entity on the other side (a new one in another dimension), or null if it stayed */
    @Nullable
    static Entity travel(GatewayData data, GatewayData.Gateway gateway, Entity entity, Vec3 position) {
        ServerLevel source = (ServerLevel) entity.level();
        GatewayData.Gateway partner = data.partnerOf(gateway);
        ServerLevel target = partner == null ? null : source.getServer().getLevel(partner.frame().dimension());
        if (target == null || target != source && !entity.getSelfAndPassengers().allMatch(e -> e.canChangeDimensions(source, target))) {
            return null;
        }
        GatewayTransform transform = GatewayTransform.between(gateway.frame(), partner.frame());
        Vec3 arrival = transform.position(position);
        BlockPos block = BlockPos.containing(arrival);
        // As vanilla's portals: keeps the arrival chunk loaded and ticking for a while.
        target.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(block), TICKET_RADIUS, block);
        Entity arrived = move(entity, gateway.id(), transform, target, arrival, partner.frame());
        if (arrived != null) {
            arrived.getSelfAndPassengers().forEach(e -> EndPortals.arrived(e, partner.frame()));
            TridentReturn.travelled(arrived);
            EntityStreamer.onArrival();
            travels++;
            for (Entity rider : arrived.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads.Crossed(gateway.id()));
                }
            }
        }
        return arrived;
    }

    /** Vanilla moves riders too, but turns them all to the vehicle's direction; here each keeps its own. */
    @Nullable
    private static Entity move(Entity entity, java.util.UUID gateway, GatewayTransform transform, ServerLevel target, Vec3 position, GatewayFrame destination) {
        List<Entity> riders = new ArrayList<>(entity.getPassengers());
        entity.ejectPassengers();
        boolean sameLevel = target == entity.level();
        Vec3 speed = transform.direction(entity.getDeltaMovement());
        // A projectile's yaw is the direction it flies in, counted the other way round than a mob's.
        float yaw = entity instanceof Projectile ? 2.0F * entity.getYRot() - transform.yaw(entity.getYRot()) : transform.yaw(entity.getYRot());
        float head = transform.yaw(entity.getYHeadRot());
        if (!sameLevel && entity instanceof ServerPlayer player) {
            HeldChunks.leaving(player, target);
        }
        Entity arrived;
        if (sameLevel && entity instanceof ServerPlayer player) {
            arrived = HeldChunks.moveWithin(player, gateway, position, yaw) ? player : null;
        } else {
            arrived = entity.changeDimension(new DimensionTransition(target, position, speed, yaw, entity.getXRot(),
                    DimensionTransition.DO_NOTHING));
        }
        if (arrived == null) {
            riders.forEach(rider -> rider.startRiding(entity, true)); // another mod said no
            return null;
        }
        if (arrived instanceof ServerPlayer player) {
            if (sameLevel) {
                player.setDeltaMovement(speed);
                player.hurtMarked = true;
            }
        } else {
            if (arrived instanceof LivingEntity living) {
                living.setYHeadRot(head);
                living.setYBodyRot(yaw);
            }
            arrived.hasImpulse = true;
        }
        for (Entity rider : riders) {
            Entity other = move(rider, gateway, transform, target, position, destination);
            if (other == null) {
                continue;
            }
            if (EndPortals.carries(arrived, destination)) {
                other.startRiding(arrived, true);
            } else {
                EndPortals.arrived(other, destination);
                EndPortals.dropped(other);
            }
        }
        if (sameLevel && arrived.getControllingPassenger() instanceof ServerPlayer driver) {
            // The driver's client decides where it is, so it must know, and be checked from here on.
            ServerGamePacketListenerAccessor checks = (ServerGamePacketListenerAccessor) driver.connection;
            checks.gateways$vehicleFirstGoodX(arrived.getX());
            checks.gateways$vehicleFirstGoodY(arrived.getY());
            checks.gateways$vehicleFirstGoodZ(arrived.getZ());
            checks.gateways$vehicleLastGoodX(arrived.getX());
            checks.gateways$vehicleLastGoodY(arrived.getY());
            checks.gateways$vehicleLastGoodZ(arrived.getZ());
            driver.connection.send(new ClientboundMoveVehiclePacket(arrived));
        }
        return arrived;
    }
}
