package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.ChunkMapAccessor;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.bundle.PacketAndPayloadAcceptor;
import net.neoforged.neoforge.network.payload.AdvancedAddEntityPayload;

/**
 * Streams the entities of the far side. A view starts on an entity with the packets vanilla pairs a
 * player with, then gets every packet vanilla's tracker broadcasts for it, in order. The viewer does
 * not count as tracking the entity for vanilla (no boss bars, no tracking events). Server thread only.
 */
public final class EntityStreamer {
    /** How often entities coming into or going out of a view are looked for. */
    private static final int SCAN_TICKS = 4;

    /** The entity side of one player's view. */
    static final class Watch {
        private final IntOpenHashSet entities = new IntOpenHashSet();
        private final List<Packet<? super ClientGamePacketListener>> outbox = new ArrayList<>();
        private int age;
    }

    /** Entity id (unique across levels) to the views that show it. */
    private static final Int2ObjectOpenHashMap<List<Watch>> watching = new Int2ObjectOpenHashMap<>();

    /** An entity came through a gateway this tick: look at once, so it does not vanish for some ticks. */
    private static boolean arrivals;

    /** Counter for the self-test. */
    public static long packetsSent;
    public static long effectsSent;

    private EntityStreamer() {
    }

    /** Once per tick and view, after the levels ticked. {@code chunks} are the ones the client has. */
    static void tick(ServerPlayer player, ServerLevel level, int view, Watch watch, LongSet chunks) {
        level.resetEmptyTime(); // a level without players stops ticking its entities after 15 seconds
        if (watch.age++ % SCAN_TICKS == 0 || arrivals) {
            scan(player, level, watch, chunks);
        }
        if (!watch.outbox.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewEntities(view, List.copyOf(watch.outbox)));
            packetsSent += watch.outbox.size();
            watch.outbox.clear();
        }
    }

    static void onArrival() {
        arrivals = true;
    }

    /** After all views were served. */
    static void endTick() {
        arrivals = false;
    }

    private static void scan(ServerPlayer player, ServerLevel level, Watch watch, LongSet chunks) {
        IntOpenHashSet gone = new IntOpenHashSet(watch.entities);
        for (Object value : ((ChunkMapAccessor) level.getChunkSource().chunkMap).gateways$entityMap().values()) {
            EntityTracker tracker = (EntityTracker) value;
            Entity entity = tracker.gateways$entity();
            if (entity == player || entity.isRemoved() || !chunks.contains(entity.chunkPosition().toLong())
                    || !entity.broadcastToPlayer(player)) {
                continue;
            }
            int id = entity.getId();
            gone.remove(id);
            if (watch.entities.add(id)) {
                watching.computeIfAbsent(id, k -> new ArrayList<>(1)).add(watch);
                tracker.gateways$serverEntity().sendPairingData(player, new PacketAndPayloadAcceptor<>(p -> queue(watch, p)));
            }
        }
        if (!gone.isEmpty()) {
            for (IntIterator it = gone.iterator(); it.hasNext(); ) {
                int id = it.nextInt();
                watch.entities.remove(id);
                unwatch(id, watch);
            }
            watch.outbox.add(new ClientboundRemoveEntitiesPacket(new IntArrayList(gone)));
        }
    }

    /** An effect in the world of this view, in order with its entities. */
    static void effect(Watch watch, Packet<? super ClientGamePacketListener> packet) {
        watch.outbox.add(packet);
        effectsSent++;
    }

    /** From {@code TrackedEntityMixin}, for every packet the tracker sends about an entity. */
    public static void onBroadcast(Entity entity, Packet<?> packet) {
        if (watching.isEmpty()) {
            return;
        }
        List<Watch> watches = watching.get(entity.getId());
        if (watches != null) {
            for (Watch watch : watches) {
                queue(watch, packet);
            }
        }
    }

    public static void onRemoved(Entity entity) {
        List<Watch> watches = watching.remove(entity.getId());
        if (watches != null) {
            for (Watch watch : watches) {
                watch.entities.remove(entity.getId());
                watch.outbox.add(new ClientboundRemoveEntitiesPacket(entity.getId()));
            }
        }
    }

    @SuppressWarnings("unchecked") // the tracker only broadcasts packets for the game phase
    private static void queue(Watch watch, Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            bundle.subPackets().forEach(p -> queue(watch, p));
        } else if (packet instanceof ClientboundTakeItemEntityPacket
                || packet instanceof ClientboundCustomPayloadPacket custom && !(custom.payload() instanceof AdvancedAddEntityPayload)) {
            // The pickup effect plays in the player's own world, and other mods' payloads look their entity up there.
        } else {
            watch.outbox.add((Packet<? super ClientGamePacketListener>) packet);
        }
    }

    /** The view ended; its client closes the whole level, so nothing needs to be sent. */
    static void close(Watch watch) {
        for (IntIterator it = watch.entities.iterator(); it.hasNext(); ) {
            unwatch(it.nextInt(), watch);
        }
        watch.entities.clear();
        watch.outbox.clear();
    }

    private static void unwatch(int id, Watch watch) {
        List<Watch> watches = watching.get(id);
        if (watches != null) {
            watches.remove(watch);
            if (watches.isEmpty()) {
                watching.remove(id);
            }
        }
    }

    /** Server stopped: a new one must not see this one's views. */
    static void reset() {
        watching.clear();
    }

    /** For the self-test. */
    public static boolean watches(Entity entity) {
        return watching.containsKey(entity.getId());
    }
}
