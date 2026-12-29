package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.PlayerChunkSenderAccessor;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.network.PacketDistributor;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.ChunkMapAccessor;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.EventHooks;

/**
 * What a player's game still has of both worlds when they walk through a gateway: the chunks of the view they walked
 * into, which is now their world, and those of the world they left, which is now the view back. Neither is sent
 * again, only what changed since. The client says which view it went on with ({@link #onArrived}); until then
 * no chunks go out, and without that answer everything is sent as in vanilla. Server thread only.
 */
public final class HeldChunks {
    private static final int ANSWER_TICKS = 60;
    private static final int KEEP_TICKS = 200;
    /** Between two rounds of light. */
    private static final int LIGHT_TICKS = 10;
    /** The same once {@link #KEEP_TICKS} are over: it ends with a round in which nothing changed, also next to a clock. */
    private static final int LIGHT_TICKS_LATE = 2;

    static final class Held {
        final ResourceKey<Level> dimension;
        final LongOpenHashSet chunks;
        final LongOpenHashSet changed = new LongOpenHashSet();
        final LongOpenHashSet light = new LongOpenHashSet();

        Held(ResourceKey<Level> dimension, LongOpenHashSet chunks) {
            this.dimension = dimension;
            this.chunks = chunks;
        }

        private void record(ResourceKey<Level> level, BlockPos pos) {
            long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            if (level == dimension && chunks.contains(chunk)) {
                changed.add(pos.asLong());
                light.add(chunk);
            }
        }
    }

    private static final class Crossing {
        final ResourceKey<Level> target;
        /** The views into the new world, by serial; the client's answer picks one. */
        final Map<Integer, Held> views;
        Held left;
        int serial;
        boolean answered;
        int age;
        /** Chunks whose light goes out at age {@link #lightAt}, or later: when {@link #settled} is done. */
        final LongOpenHashSet light = new LongOpenHashSet();
        int lightAt;
        /** Done when the server has worked out the light of all changes up to {@link #settledTo}. */
        @Nullable
        CompletableFuture<?> settled;
        int settledTo;
        /** When a block last changed in each chunk of the new world, by {@link #age}. */
        final Long2IntOpenHashMap changedAt = new Long2IntOpenHashMap();

        Crossing(ResourceKey<Level> target, Map<Integer, Held> views, Held left) {
            this.target = target;
            this.views = views;
            this.left = left;
        }
    }

    private static final Map<UUID, Crossing> crossings = new HashMap<>();
    /**
     * The chunks of their own world each player was really sent. Vanilla does not know: one that is still being
     * generated is within a player's range, but neither sent nor waiting to be.
     */
    private static final Map<UUID, LongOpenHashSet> sent = new HashMap<>();
    /** Chunks not sent again after a crossing (self-test). */
    public static long chunksSpared;

    private HeldChunks() {
    }

    static void onSent(ServerPlayer player, ChunkPos pos) {
        sent.computeIfAbsent(player.getUUID(), id -> new LongOpenHashSet()).add(pos.toLong());
    }

    static void onDropped(ServerPlayer player, ChunkPos pos) {
        LongOpenHashSet chunks = sent.get(player.getUUID());
        if (chunks != null) {
            chunks.remove(pos.toLong());
        }
    }

    /** Right before the player changes dimension through a gateway. */
    static void leaving(ServerPlayer player, ServerLevel target) {
        Map<Integer, Held> views = ViewStreamer.handOver(player, target);
        if (views.isEmpty()) {
            crossings.remove(player.getUUID());
            return;
        }
        leaving(player, target, views);
    }

    /**
     * Takes the player through a gateway to another place in the same dimension. If they were shown it, that is their
     * client's world from here on, as if they had changed dimension: it has the view's chunks and entities and no others.
     *
     * @return false if another mod said no
     */
    static boolean moveWithin(ServerPlayer player, UUID gateway, Vec3 position, float yaw) {
        ServerLevel level = player.serverLevel();
        if (player.isRemoved() || !CommonHooks.onTravelToDimension(player, level.dimension())) {
            return false;
        }
        Map<Integer, Held> views = ViewStreamer.handOver(player, level, gateway);
        if (views.isEmpty()) {
            crossings.remove(player.getUUID());
        } else {
            leaving(player, level, views);
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.Entering(gateway));
            LongSet pending = ((PlayerChunkSenderAccessor) player.connection.chunkSender).gateways$pendingChunks();
            player.getChunkTrackingView().forEach(pos -> EventHooks.fireChunkUnWatch(player, pos, level));
            pending.clear();
            player.setChunkTrackingView(ChunkTrackingView.EMPTY); // the next tick finds everything around them missing
            for (Object tracker : ((ChunkMapAccessor) level.getChunkSource().chunkMap).gateways$entityMap().values()) {
                ((EntityTracker) tracker).gateways$forget(player);
            }
            player.server.getPlayerList().sendLevelInfo(player, level);
        }
        player.connection.teleport(position.x, position.y, position.z, yaw, player.getXRot());
        player.connection.resetPosition();
        return true;
    }

    private static void leaving(ServerPlayer player, ServerLevel target, Map<Integer, Held> views) {
        ServerLevel level = player.serverLevel();
        ChunkMap map = level.getChunkSource().chunkMap;
        LongOpenHashSet has = new LongOpenHashSet();
        LongOpenHashSet there = sent.getOrDefault(player.getUUID(), new LongOpenHashSet());
        player.getChunkTrackingView().forEach(pos -> {
            if (there.contains(pos.toLong()) && !player.connection.chunkSender.isPending(pos.toLong())) {
                has.add(pos.toLong());
                // What changed this tick would go out with the next, when the player is gone.
                ChunkHolder holder = ((ChunkMapAccessor) map).gateways$visibleChunk(pos.toLong());
                LevelChunk chunk = holder == null ? null : holder.getTickingChunk();
                if (chunk != null) {
                    holder.broadcastChanges(chunk);
                }
            }
        });
        // Without the player nothing keeps them ticking until the view back opens, and changes in others are not reported.
        has.forEach((long key) -> ViewStreamer.keep(level, new ChunkPos(key), player.chunkPosition()));
        Held left = new Held(level.dimension(), has);
        Crossing before = crossings.put(player.getUUID(), new Crossing(target.dimension(), views, left));
        if (before != null && before.target == level.dimension()) {
            left.light.addAll(before.light); // back again before it was sent
        }
    }

    /** @param serial the view that became the player's world, or 0 when the client started with an empty one */
    public static void onArrived(ServerPlayer player, int serial) {
        Crossing crossing = crossings.get(player.getUUID());
        if (crossing == null || crossing.answered) {
            return;
        }
        crossing.answered = true;
        crossing.serial = serial;
        crossing.views.keySet().removeIf(other -> other != serial);
        if (crossing.views.isEmpty()) {
            crossings.remove(player.getUUID());
        }
    }

    /** The world left through a gateway, when the client opens its view back with it; once. */
    @Nullable
    static Held resume(ServerPlayer player, int serial, ServerLevel level) {
        Crossing crossing = crossings.get(player.getUUID());
        if (crossing == null || !crossing.answered || crossing.serial != serial || crossing.left == null
                || crossing.left.dimension != level.dimension()) {
            return null;
        }
        Held left = crossing.left;
        crossing.left = null;
        return left;
    }

    static void onBlockChanged(ServerLevel level, BlockPos pos) {
        if (crossings.isEmpty()) {
            return;
        }
        for (Crossing crossing : crossings.values()) {
            if (level.dimension() == crossing.target) {
                crossing.changedAt.put(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), crossing.age);
            }
            crossing.views.values().forEach(held -> held.record(level.dimension(), pos));
            if (crossing.left != null) {
                crossing.left.record(level.dimension(), pos);
            }
        }
    }

    static void tick(ServerPlayer player) {
        Crossing crossing = crossings.get(player.getUUID());
        if (crossing == null) {
            return;
        }
        if (player.level().dimension() != crossing.target) {
            crossings.remove(player.getUUID());
            return;
        }
        if (!crossing.light.isEmpty()) {
            if (crossing.settled == null) {
                settle(player.serverLevel(), crossing);
            } else if (crossing.age >= crossing.lightAt && crossing.settled.isDone()) {
                sendLight(player, crossing);
            }
        }
        if (++crossing.age > KEEP_TICKS) {
            crossing.views.clear();
            crossing.left = null;
            if (crossing.light.isEmpty()) {
                crossings.remove(player.getUUID());
            }
        }
    }

    /** Asks the light thread, which can be seconds behind while terrain is being generated, to say when it has caught up. */
    private static void settle(ServerLevel level, Crossing crossing) {
        LongOpenHashSet around = new LongOpenHashSet();
        crossing.light.forEach((long key) -> {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    around.add(ChunkPos.asLong(ChunkPos.getX(key) + x, ChunkPos.getZ(key) + z));
                }
            }
        });
        ThreadedLevelLightEngine engine = level.getChunkSource().getLightEngine();
        crossing.settled = CompletableFuture.allOf(around.longStream()
                .mapToObj(key -> engine.waitForPendingTasks(ChunkPos.getX(key), ChunkPos.getZ(key))).toArray(CompletableFuture[]::new));
        crossing.settledTo = crossing.age;
        crossing.lightAt = crossing.age + (crossing.age > KEEP_TICKS ? LIGHT_TICKS_LATE : LIGHT_TICKS);
    }

    /**
     * A light packet replaces all the light of its chunk on the client, also of a lamp placed so shortly before that the
     * server has not lit it yet, and vanilla sends none after it. So where something has changed since, it goes out again.
     */
    private static void sendLight(ServerPlayer player, Crossing crossing) {
        ServerLevel level = player.serverLevel();
        crossing.light.forEach((long key) -> player.connection.send(
                new ClientboundLightUpdatePacket(new ChunkPos(key), level.getLightEngine(), null, null)));
        crossing.changedAt.values().removeIf((int at) -> at <= crossing.settledTo);
        crossing.light.removeIf((long key) -> !changedAround(crossing, key));
        crossing.settled = null;
        if (!crossing.light.isEmpty()) {
            settle(level, crossing);
        }
    }

    /** Light reaches into the chunks next to its own. */
    private static boolean changedAround(Crossing crossing, long key) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (crossing.changedAt.containsKey(ChunkPos.asLong(ChunkPos.getX(key) + x, ChunkPos.getZ(key) + z))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * From {@code PlayerChunkSenderMixin}, before chunks are sent to the player: takes out those the client has.
     *
     * @return true to send nothing yet
     */
    public static boolean beforeSending(ServerPlayer player, LongSet pending) {
        Crossing crossing = crossings.get(player.getUUID());
        if (crossing == null || player.level().dimension() != crossing.target) {
            return false;
        }
        if (!crossing.answered) {
            return crossing.age < ANSWER_TICKS;
        }
        for (Held held : crossing.views.values()) {
            // The client drops what is out of its range, and must get it anew when they come back.
            held.chunks.removeIf((long key) -> !player.getChunkTrackingView().contains(ChunkPos.getX(key), ChunkPos.getZ(key)));
            spare(player, crossing, held, pending);
        }
        return false;
    }

    private static void spare(ServerPlayer player, Crossing crossing, Held held, LongSet pending) {
        ServerLevel level = player.serverLevel();
        LongOpenHashSet spared = new LongOpenHashSet();
        for (LongIterator it = held.chunks.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            LevelChunk chunk = pending.contains(key) ? level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) : null;
            if (chunk == null) {
                continue;
            }
            it.remove();
            pending.remove(key); // from here on vanilla tells the player about its changes
            spared.add(key);
            if (held.light.remove(key)) {
                crossing.light.add(key);
                crossing.settled = null;
            }
            EventHooks.fireChunkSent(player, chunk, level); // other mods send their own data with it
        }
        if (spared.isEmpty()) {
            return;
        }
        chunksSpared += spared.size();
        for (LongIterator it = held.changed.iterator(); it.hasNext(); ) {
            BlockPos pos = BlockPos.of(it.nextLong());
            if (!spared.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4))) {
                continue;
            }
            it.remove();
            player.connection.send(new ClientboundBlockUpdatePacket(pos, level.getBlockState(pos)));
            BlockEntity blockEntity = level.getBlockEntity(pos);
            Packet<?> data = blockEntity == null ? null : blockEntity.getUpdatePacket();
            if (data != null) {
                player.connection.send(data);
            }
        }
    }

    static void forget(ServerPlayer player) {
        sent.remove(player.getUUID());
        crossings.remove(player.getUUID());
    }

    static void reset() {
        sent.clear();
        crossings.clear();
    }
}
