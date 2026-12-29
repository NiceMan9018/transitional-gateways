package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import javax.annotation.Nullable;
import net.minecraft.util.Mth;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.GatewayConfig;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Streams the far side of the gateways each player is looking through. Server thread only.
 *
 * <p>For each gateway a client asks for, the server checks the gateway exists, is in the player's
 * dimension and is near the player, then computes the virtual camera itself (the player's eye
 * carried through the gateway). Chunks within the view distance the client asked
 * for ({@link GatewayConfig} limits it) are kept loaded by tickets, those within {@link #ENTITY_RADIUS}
 * ticking, so mobs near the gateway move. They are sent nearest first once loaded, and unloaded when the
 * camera moves on. Block changes,
 * block entity data, light, time/weather and entities ({@link EntityStreamer}) follow while the view lasts.
 */
public final class ViewStreamer {
    /** Chunks this near the virtual camera tick their entities; farther ones are only loaded. */
    private static final int ENTITY_RADIUS = 4;
    /** Gateways farther than this from the player are not streamed. */
    public static final double MAX_VIEW_DISTANCE = 64.0;
    private static final int CHUNKS_PER_TICK = 8;
    /** Chunks on their way to one player at once, all views together: more would hold up the rest of a slow connection. */
    public static final int MAX_IN_FLIGHT = 64;
    private static final int UNSEEN_TICKS = 200;
    private static final int TICKET_REFRESH_TICKS = 20;
    private static final int LIGHT_FLUSH_TICKS = 10;
    private static final TicketType<ChunkPos> TICKET = TicketType.create(TransitionalGateways.MODID + ":view",
            Comparator.comparingLong(ChunkPos::toLong), 100);

    private static final class View {
        final UUID gateway;
        final ResourceKey<Level> dimension;
        ChunkPos focus;
        ViewShape shape;
        /** When each chunk was last within the shape: they are kept a while, as players turn and step back. */
        final Long2IntOpenHashMap lastWanted = new Long2IntOpenHashMap();
        /** The middle of the far end. */
        Vec3 exit;
        final LongOpenHashSet sent = new LongOpenHashSet();
        final LongOpenHashSet lightDirty = new LongOpenHashSet();
        /** Sent at the next flush: right after a change the server is still working out the light. */
        final LongOpenHashSet lightSettling = new LongOpenHashSet();
        final int serial;
        final int radius;
        int age;
        final EntityStreamer.Watch entities = new EntityStreamer.Watch();

        View(UUID gateway, ResourceKey<Level> dimension, int serial, int radius) {
            this.serial = serial;
            this.radius = radius;
            this.gateway = gateway;
            this.dimension = dimension;
        }
    }

    private static final Map<UUID, GatewayPayloads.ViewRequest> requests = new HashMap<>();
    private static final Map<UUID, Map<UUID, View>> views = new HashMap<>();
    /** Block positions changed this tick, per dimension that anyone is viewing. */
    private static final Map<ResourceKey<Level>, LongOpenHashSet> changed = new HashMap<>();
    private static final Map<UUID, Integer> inFlight = new HashMap<>();
    private static int tick;

    /** Counters for the self-test. */
    public static long chunksSent;
    public static long blockUpdatesSent;
    public static int mostInFlight;
    public static long nanos;

    private ViewStreamer() {
    }

    public static void onRequest(ServerPlayer player, GatewayPayloads.ViewRequest request) {
        requests.put(player.getUUID(), request); // its codec allows no more than ViewRequest.MAX views
    }

    public static void onChunksArrived(ServerPlayer player, int count) {
        if (count > 0) {
            inFlight.computeIfPresent(player.getUUID(), (id, sent) -> sent > count ? sent - count : null);
        }
    }

    public static void onLogout(ServerPlayer player) {
        HeldChunks.forget(player);
        inFlight.remove(player.getUUID());
        requests.remove(player.getUUID());
        Map<UUID, View> closed = views.remove(player.getUUID());
        if (closed != null) {
            closed.values().forEach(view -> EntityStreamer.close(view.entities));
        }
    }

    public static void onServerStopped() {
        requests.clear();
        inFlight.clear();
        views.clear();
        changed.clear();
        EntityStreamer.reset();
        HeldChunks.reset();
    }

    /** The player walks into {@code target}: what each view into it has sent, once the client is told of all changes so far. */
    static Map<Integer, HeldChunks.Held> handOver(ServerPlayer player, ServerLevel target) {
        Map<Integer, HeldChunks.Held> held = new HashMap<>();
        LongOpenHashSet positions = changed.get(target.dimension());
        for (View view : views.getOrDefault(player.getUUID(), Map.of()).values()) {
            if (view.dimension != target.dimension()) {
                continue;
            }
            if (positions != null) {
                sendChanges(player, target, view, positions);
            }
            HeldChunks.Held of = new HeldChunks.Held(view.dimension, new LongOpenHashSet(view.sent));
            of.light.addAll(view.lightDirty);
            of.light.addAll(view.lightSettling);
            held.put(view.serial, of);
        }
        return held;
    }

    /** As {@link #handOver}, for this gateway only and to another place in the same dimension, where its view would go on otherwise. */
    static Map<Integer, HeldChunks.Held> handOver(ServerPlayer player, ServerLevel level, UUID gateway) {
        View view = views.getOrDefault(player.getUUID(), Map.of()).get(gateway);
        if (view == null || view.dimension != level.dimension()) {
            return Map.of();
        }
        Map<Integer, HeldChunks.Held> held = handOver(player, level);
        held.keySet().removeIf(serial -> serial != view.serial);
        EntityStreamer.close(view.entities);
        views.get(player.getUUID()).remove(gateway);
        requests.computeIfPresent(player.getUUID(), (id, request) -> new GatewayPayloads.ViewRequest(
                request.views().stream().filter(entry -> entry.serial() != view.serial).toList(), request.viewDistance()));
        return held;
    }

    /** From the block-change hook: one map lookup unless someone views this dimension. */
    public static void onBlockChanged(ServerLevel level, BlockPos pos) {
        HeldChunks.onBlockChanged(level, pos);
        LongOpenHashSet set = changed.get(level.dimension());
        if (set != null) {
            set.add(pos.asLong());
        }
    }

    /** Whether anyone looks into this dimension: asked before an effect is put into a packet for them. */
    public static boolean isViewed(ServerLevel level) {
        return changed.containsKey(level.dimension()) && level.getServer().isSameThread();
    }

    /**
     * An effect vanilla only sends to the players near it: also to those who see it through a gateway. Without the
     * sounds, which have packets of their own and are not passed on.
     *
     * @param range how far from the far end it still shows
     * @param only  just for this player, or null for everyone
     */
    public static void onEffect(ServerLevel level, @Nullable ServerPlayer only, double x, double y, double z, double range,
                                Packet<? super ClientGamePacketListener> packet) {
        if (!isViewed(level)) {
            return;
        }
        long chunk = ChunkPos.asLong(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
        for (Map.Entry<UUID, Map<UUID, View>> entry : views.entrySet()) {
            if (only != null && !only.getUUID().equals(entry.getKey())) {
                continue;
            }
            for (View view : entry.getValue().values()) {
                if (view.dimension == level.dimension() && view.sent.contains(chunk) && view.exit.distanceToSqr(x, y, z) < range * range) {
                    EntityStreamer.effect(view.entities, packet);
                }
            }
        }
    }

    public static void tick(MinecraftServer server) {
        long start = System.nanoTime();
        tick++;
        GatewayData data = GatewayData.get(server);
        Map<ResourceKey<Level>, LongOpenHashSet> viewed = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            HeldChunks.tick(player);
            GatewayPayloads.ViewRequest request = requests.get(player.getUUID());
            Map<UUID, Integer> wanted = new HashMap<>();
            Map<UUID, Integer> from = new HashMap<>();
            java.util.Set<UUID> around = new java.util.HashSet<>();
            if (request != null) {
                request.views().stream().limit(GatewayConfig.maxViews()).forEach(entry -> {
                    wanted.put(entry.gateway(), entry.serial());
                    from.put(entry.gateway(), entry.from());
                    if (entry.around()) {
                        around.add(entry.gateway());
                    }
                });
            }
            Map<UUID, View> playerViews = views.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
            playerViews.entrySet().removeIf(entry -> {
                if (Objects.equals(wanted.get(entry.getKey()), entry.getValue().serial)) {
                    return false;
                }
                EntityStreamer.close(entry.getValue().entities);
                return true;
            });
            for (UUID id : wanted.keySet()) {
                GatewayData.Gateway gateway = data.get(id);
                GatewayData.Gateway partner = gateway == null ? null : data.partnerOf(gateway);
                ServerLevel target = partner == null ? null : server.getLevel(partner.frame().dimension());
                if (target == null || gateway.frame().dimension() != player.level().dimension()
                        || player.getEyePosition().distanceTo(gateway.frame().center()) > MAX_VIEW_DISTANCE) {
                    View closed = playerViews.remove(id);
                    if (closed != null) {
                        EntityStreamer.close(closed.entities);
                    }
                    continue;
                }
                View view = playerViews.get(id);
                if (view == null) {
                    view = new View(id, target.dimension(), wanted.get(id), GatewayConfig.streamRadius(GatewayConfig.viewDistance(
                            request.viewDistance(), gateway.frame().axis() == net.minecraft.core.Direction.Axis.Y)));
                    playerViews.put(id, view);
                    HeldChunks.Held left = from.get(id) == 0 ? null : HeldChunks.resume(player, from.get(id), target);
                    if (left != null) {
                        view.sent.addAll(left.chunks);
                        sendChanges(player, target, view, left.changed);
                        view.lightDirty.addAll(left.light);
                    }
                }
                GatewayTransform transform = GatewayTransform.between(gateway.frame(), partner.frame());
                Vec3 camera = transform.position(player.getEyePosition());
                view.exit = partner.frame().center();
                view.shape = new ViewShape(partner.frame(), camera, transform.direction(player.getLookAngle()), around.contains(id));
                stream(player, target, view, new ChunkPos(BlockPos.containing(camera)));
                EntityStreamer.tick(player, target, view.serial, view.entities, view.sent);
                viewed.computeIfAbsent(target.dimension(), k -> new LongOpenHashSet());
            }
        }
        EntityStreamer.endTick();
        flushBlockChanges(server);
        // Only collect changes for dimensions someone views (empty sets, filled by the hook next tick).
        changed.keySet().retainAll(viewed.keySet());
        for (ResourceKey<Level> dimension : viewed.keySet()) {
            changed.computeIfAbsent(dimension, k -> new LongOpenHashSet());
        }
        nanos += System.nanoTime() - start;
    }

    /** Keeps a chunk loaded for some seconds, and those near {@code middle} ticking. */
    static void keep(ServerLevel level, ChunkPos pos, ChunkPos middle) {
        // Distance 2 makes this chunk entity-ticking (level 31), 0 only loads it (level 33).
        level.getChunkSource().addRegionTicket(TICKET, pos, pos.getChessboardDistance(middle) <= ENTITY_RADIUS ? 2 : 0, pos);
    }

    private static void stream(ServerPlayer player, ServerLevel level, View view, ChunkPos focus) {
        view.age++;
        int radius = view.radius;
        boolean moved = !focus.equals(view.focus);
        view.focus = focus;
        if (moved) {
            LongIterator it = view.sent.iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                int x = ChunkPos.getX(key);
                int z = ChunkPos.getZ(key);
                if (Math.max(Math.abs(x - focus.x), Math.abs(z - focus.z)) > radius) {
                    it.remove();
                    view.lastWanted.remove(key);
                    view.lightDirty.remove(key);
                        view.lightSettling.remove(key);
                    PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewUnload(view.serial, x, z));
                }
            }
        }
        boolean refresh = moved || view.age % TICKET_REFRESH_TICKS == 1;
        LongArrayList missing = new LongArrayList();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                long key = ChunkPos.asLong(focus.x + dx, focus.z + dz);
                boolean sent = view.sent.contains(key);
                if (!view.shape.contains(focus.x + dx, focus.z + dz)) {
                    if (sent && view.age - view.lastWanted.computeIfAbsent(key, k -> view.age) > UNSEEN_TICKS) {
                        view.sent.remove(key);
                        view.lastWanted.remove(key);
                        view.lightDirty.remove(key);
                        view.lightSettling.remove(key);
                        PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewUnload(view.serial, focus.x + dx, focus.z + dz));
                    }
                    continue;
                }
                if (sent) {
                    view.lastWanted.put(key, view.age);
                } else {
                    missing.add(key);
                }
                if (refresh || !sent && view.age % 4 == 0) {
                    keep(level, new ChunkPos(key), focus);
                }
            }
        }
        int onTheWay = inFlight.getOrDefault(player.getUUID(), 0);
        int sharing = Math.max(1, views.get(player.getUUID()).size());
        int budget = Math.min(CHUNKS_PER_TICK, (MAX_IN_FLIGHT - onTheWay + sharing - 1) / sharing);
        if (budget > 0 && !missing.isEmpty()) {
            // Those around the exit first.
            ChunkPos exit = view.shape.exit;
            missing.sort((a, b) -> Integer.compare(exit.distanceSquared(a), exit.distanceSquared(b)));
            for (int i = 0; i < missing.size() && budget > 0; i++) {
                long key = missing.getLong(i);
                LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
                if (chunk == null) {
                    continue; // still loading; the ticket brings it in
                }
                view.sent.add(key);
                view.lastWanted.put(key, view.age);
                PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewChunk(view.serial,
                        new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null)));
                chunksSent++;
                onTheWay++;
                budget--;
            }
        }
        if (onTheWay > 0) {
            inFlight.put(player.getUUID(), onTheWay);
            mostInFlight = Math.max(mostInFlight, onTheWay);
        }
        if (view.age % LIGHT_FLUSH_TICKS == 0 && !(view.lightDirty.isEmpty() && view.lightSettling.isEmpty())) {
            LongIterator it = view.lightSettling.iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                ChunkPos pos = new ChunkPos(key);
                PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewLight(view.serial, pos.x, pos.z,
                        new ClientboundLightUpdatePacket(pos, level.getLightEngine(), null, null).getLightData()));
            }
            view.lightSettling.clear();
            view.lightSettling.addAll(view.lightDirty);
            view.lightDirty.clear();
        }
        if (view.age % 20 == 1) {
            // Negative while the sun stands still, or it would move on for a second and jump back.
            long dayTime = new ClientboundSetTimePacket(level.getGameTime(), level.getDayTime(),
                    level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)).getDayTime();
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewWorldState(view.serial, level.getGameTime(),
                    dayTime, level.getRainLevel(1.0F), level.getThunderLevel(1.0F)));
        }
    }

    private static void flushBlockChanges(MinecraftServer server) {
        for (Map.Entry<ResourceKey<Level>, LongOpenHashSet> entry : changed.entrySet()) {
            LongOpenHashSet positions = entry.getValue();
            if (positions.isEmpty()) {
                continue;
            }
            ServerLevel level = server.getLevel(entry.getKey());
            if (level == null) {
                positions.clear();
                continue;
            }
            for (Map.Entry<UUID, Map<UUID, View>> playerEntry : views.entrySet()) {
                ServerPlayer player = server.getPlayerList().getPlayer(playerEntry.getKey());
                if (player == null) {
                    continue;
                }
                for (View view : playerEntry.getValue().values()) {
                    if (view.dimension != entry.getKey()) {
                        continue;
                    }
                    sendChanges(player, level, view, positions);
                }
            }
            positions.clear();
        }
    }

    private static void sendChanges(ServerPlayer player, ServerLevel level, View view, LongOpenHashSet positions) {
        List<BlockPos> blocks = new ArrayList<>();
        List<BlockState> states = new ArrayList<>();
        Iterator<Long> it = positions.iterator();
        while (it.hasNext()) {
            BlockPos pos = BlockPos.of(it.next());
            long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            if (!view.sent.contains(chunk)) {
                continue;
            }
            blocks.add(pos);
            states.add(level.getBlockState(pos));
            view.lightDirty.add(chunk);
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null) {
                Packet<?> packet = blockEntity.getUpdatePacket();
                if (packet instanceof ClientboundBlockEntityDataPacket data) {
                    PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewBlockEntity(view.serial, data));
                }
            }
            if (blocks.size() == 4096) {
                break;
            }
        }
        if (!blocks.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.ViewBlocks(view.serial, blocks, states));
            blockUpdatesSent += blocks.size();
        }
    }
}
