package com.NiceMan9018.TransitionalGateways.transitional_gateways.network;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Every payload Gateways sends. Chunk, light and block-entity data reuse vanilla's own packet
 * codecs, so what reaches the client is byte-for-byte what vanilla would send for its own world;
 * each payload only adds which dimension it belongs to.
 */
public final class GatewayPayloads {
    private GatewayPayloads() {
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(TransitionalGateways.MODID, name));
    }

    private static final StreamCodec<ByteBuf, BlockState> BLOCK_STATE = ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY);

    // ------------------------------------------------------------------ server → client

    /**
     * One linked gateway near the player, with what the client needs to build the far side's level.
     *
     * @param biomeZoomSeed {@code BiomeManager.obfuscateSeed} of the target level, as vanilla sends at login
     */
    public record GatewayInfo(UUID id, GatewayFrame frame, GatewayFrame target, ResourceKey<DimensionType> targetType,
                              long biomeZoomSeed, boolean targetFlat) {
        public static final StreamCodec<ByteBuf, GatewayInfo> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, GatewayInfo::id,
                GatewayFrame.STREAM_CODEC, GatewayInfo::frame,
                GatewayFrame.STREAM_CODEC, GatewayInfo::target,
                ResourceKey.streamCodec(Registries.DIMENSION_TYPE), GatewayInfo::targetType,
                ByteBufCodecs.VAR_LONG, GatewayInfo::biomeZoomSeed,
                ByteBufCodecs.BOOL, GatewayInfo::targetFlat,
                GatewayInfo::new);
    }

    /** The gateways near the player, replacing whatever the client knew before. */
    public record Sync(List<GatewayInfo> gateways) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = payloadType("sync");
        public static final StreamCodec<ByteBuf, Sync> STREAM_CODEC = GatewayInfo.STREAM_CODEC
                .apply(ByteBufCodecs.list(64)).map(Sync::new, Sync::gateways);

        @Override
        public Type<Sync> type() {
            return TYPE;
        }
    }

    /**
     * The player is about to be taken through a gateway: the way back, as the next {@link Sync} has it. Sent before the change
     * of place, so that the first frame there can show the world they left, however late the rest comes.
     */
    public record Leaving(GatewayInfo back) implements CustomPacketPayload {
        public static final Type<Leaving> TYPE = payloadType("leaving");
        public static final StreamCodec<ByteBuf, Leaving> STREAM_CODEC = GatewayInfo.STREAM_CODEC.map(Leaving::new, Leaving::back);

        @Override
        public Type<Leaving> type() {
            return TYPE;
        }
    }

    /** The player has just been taken through this gateway; follows the change of place at once. */
    public record Crossed(UUID gateway) implements CustomPacketPayload {
        public static final Type<Crossed> TYPE = payloadType("crossed");
        public static final StreamCodec<ByteBuf, Crossed> STREAM_CODEC = net.minecraft.core.UUIDUtil.STREAM_CODEC
                .map(Crossed::new, Crossed::gateway);

        @Override
        public Type<Crossed> type() {
            return TYPE;
        }
    }

    /**
     * The player is being taken through this gateway to another place in the same dimension. Between dimensions the
     * respawn packet says so. Everything after it is about a world that has nothing yet but what the view had.
     */
    public record Entering(UUID gateway) implements CustomPacketPayload {
        public static final Type<Entering> TYPE = payloadType("entering");
        public static final StreamCodec<ByteBuf, Entering> STREAM_CODEC = net.minecraft.core.UUIDUtil.STREAM_CODEC
                .map(Entering::new, Entering::gateway);

        @Override
        public Type<Entering> type() {
            return TYPE;
        }
    }

    /** Client to server, in answer to {@link Crossed}: the view that is the player's world now, or 0 if none was there. */
    public record Arrived(int serial) implements CustomPacketPayload {
        public static final Type<Arrived> TYPE = payloadType("arrived");
        public static final StreamCodec<ByteBuf, Arrived> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(Arrived::new, Arrived::serial);

        @Override
        public Type<Arrived> type() {
            return TYPE;
        }
    }

    /** Client to server: this many chunks of views have arrived since the last time (see ViewStreamer). */
    public record ChunksArrived(int count) implements CustomPacketPayload {
        public static final Type<ChunksArrived> TYPE = payloadType("chunks_arrived");
        public static final StreamCodec<ByteBuf, ChunksArrived> STREAM_CODEC = ByteBufCodecs.VAR_INT
                .map(ChunksArrived::new, ChunksArrived::count);

        @Override
        public Type<ChunksArrived> type() {
            return TYPE;
        }
    }

    // Everything below names the view it is for by the serial the client gave it (ViewRequest.Entry).

    /** A full chunk (blocks, block entities, heightmaps, light) of the far side. */
    public record ViewChunk(int view, ClientboundLevelChunkWithLightPacket chunk) implements CustomPacketPayload {
        public static final Type<ViewChunk> TYPE = payloadType("view_chunk");
        public static final StreamCodec<RegistryFriendlyByteBuf, ViewChunk> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ViewChunk::view,
                ClientboundLevelChunkWithLightPacket.STREAM_CODEC, ViewChunk::chunk,
                ViewChunk::new);

        @Override
        public Type<ViewChunk> type() {
            return TYPE;
        }
    }

    public record ViewUnload(int view, int x, int z) implements CustomPacketPayload {
        public static final Type<ViewUnload> TYPE = payloadType("view_unload");
        public static final StreamCodec<ByteBuf, ViewUnload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ViewUnload::view,
                ByteBufCodecs.VAR_INT, ViewUnload::x,
                ByteBufCodecs.VAR_INT, ViewUnload::z,
                ViewUnload::new);

        @Override
        public Type<ViewUnload> type() {
            return TYPE;
        }
    }

    /** Block changes of one server tick in the chunks of one view. */
    public record ViewBlocks(int view, List<BlockPos> positions, List<BlockState> states) implements CustomPacketPayload {
        public static final Type<ViewBlocks> TYPE = payloadType("view_blocks");
        public static final StreamCodec<ByteBuf, ViewBlocks> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ViewBlocks::view,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(4096)), ViewBlocks::positions,
                BLOCK_STATE.apply(ByteBufCodecs.list(4096)), ViewBlocks::states,
                ViewBlocks::new);

        @Override
        public Type<ViewBlocks> type() {
            return TYPE;
        }
    }

    public record ViewLight(int view, int x, int z, ClientboundLightUpdatePacketData light) implements CustomPacketPayload {
        public static final Type<ViewLight> TYPE = payloadType("view_light");
        public static final StreamCodec<FriendlyByteBuf, ViewLight> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.view);
                    buf.writeVarInt(payload.x);
                    buf.writeVarInt(payload.z);
                    payload.light.write(buf);
                },
                buf -> {
                    int view = buf.readVarInt();
                    int x = buf.readVarInt();
                    int z = buf.readVarInt();
                    return new ViewLight(view, x, z, new ClientboundLightUpdatePacketData(buf, x, z));
                });

        @Override
        public Type<ViewLight> type() {
            return TYPE;
        }
    }

    public record ViewBlockEntity(int view, ClientboundBlockEntityDataPacket packet) implements CustomPacketPayload {
        public static final Type<ViewBlockEntity> TYPE = payloadType("view_block_entity");
        public static final StreamCodec<RegistryFriendlyByteBuf, ViewBlockEntity> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ViewBlockEntity::view,
                ClientboundBlockEntityDataPacket.STREAM_CODEC, ViewBlockEntity::packet,
                ViewBlockEntity::new);

        @Override
        public Type<ViewBlockEntity> type() {
            return TYPE;
        }
    }

    /** Vanilla's own entity packets for the far side, in the order the server's tracker made them. */
    public record ViewEntities(int view, List<Packet<? super ClientGamePacketListener>> packets)
            implements CustomPacketPayload {
        public static final Type<ViewEntities> TYPE = payloadType("view_entities");
        public static final StreamCodec<RegistryFriendlyByteBuf, ViewEntities> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.view);
                    buf.writeVarInt(payload.packets.size());
                    StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec = PacketCodec.of(buf);
                    for (Packet<? super ClientGamePacketListener> packet : payload.packets) {
                        codec.encode(buf, packet);
                    }
                },
                buf -> {
                    int view = buf.readVarInt();
                    int count = buf.readVarInt();
                    StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec = PacketCodec.of(buf);
                    List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(Math.min(count, 1024));
                    for (int i = 0; i < count; i++) {
                        packets.add(codec.decode(buf));
                    }
                    return new ViewEntities(view, packets);
                });

        @Override
        public Type<ViewEntities> type() {
            return TYPE;
        }
    }

    /** Vanilla's codec for game packets, bound to a connection's registries; the last one is kept. */
    private record PacketCodec(RegistryAccess registries, ConnectionType connection,
                               StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec) {
        private static volatile PacketCodec last;

        static StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> of(RegistryFriendlyByteBuf buf) {
            PacketCodec known = last;
            if (known == null || known.registries != buf.registryAccess() || known.connection != buf.getConnectionType()) {
                known = new PacketCodec(buf.registryAccess(), buf.getConnectionType(), GameProtocols.CLIENTBOUND_TEMPLATE
                        .bind(RegistryFriendlyByteBuf.decorator(buf.registryAccess(), buf.getConnectionType())).codec());
                last = known;
            }
            return known.codec;
        }
    }

    public record ViewWorldState(int view, long gameTime, long dayTime, float rain, float thunder)
            implements CustomPacketPayload {
        public static final Type<ViewWorldState> TYPE = payloadType("view_world_state");
        public static final StreamCodec<ByteBuf, ViewWorldState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ViewWorldState::view,
                ByteBufCodecs.VAR_LONG, ViewWorldState::gameTime,
                ByteBufCodecs.VAR_LONG, ViewWorldState::dayTime,
                ByteBufCodecs.FLOAT, ViewWorldState::rain,
                ByteBufCodecs.FLOAT, ViewWorldState::thunder,
                ViewWorldState::new);

        @Override
        public Type<ViewWorldState> type() {
            return TYPE;
        }
    }

    // ------------------------------------------------------------------ client → server

    /**
     * The gateways the client is drawing (at most {@link #MAX}). The server streams the far side of
     * each one it can validate, from a camera position it computes itself; the client never chooses
     * which chunks it is sent.
     *
     * @param viewDistance how many chunks far the client wants to see
     */
    public record ViewRequest(List<Entry> views, int viewDistance) implements CustomPacketPayload {
        /**
         * @param serial names this view; differs each time the client opens one, as a new one starts empty
         * @param from   0, or: it starts with the world the player left when the view of this serial became theirs
         * @param around the camera is on the far side itself, or may be in a moment: all that is around it, not only what shows through the opening
         */
        public record Entry(UUID gateway, int serial, int from, boolean around) {
            static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, Entry::gateway, ByteBufCodecs.VAR_INT, Entry::serial, ByteBufCodecs.VAR_INT, Entry::from,
                    ByteBufCodecs.BOOL, Entry::around, Entry::new);
        }

        /** Aetherion draws no more portals than this; {@code GatewayConfig} limits the number further. */
        public static final int MAX = 7;
        public static final Type<ViewRequest> TYPE = payloadType("view_request");
        public static final StreamCodec<ByteBuf, ViewRequest> STREAM_CODEC = StreamCodec.composite(
                Entry.STREAM_CODEC.apply(ByteBufCodecs.list(MAX)), ViewRequest::views,
                ByteBufCodecs.VAR_INT, ViewRequest::viewDistance, ViewRequest::new);

        @Override
        public Type<ViewRequest> type() {
            return TYPE;
        }
    }
}
