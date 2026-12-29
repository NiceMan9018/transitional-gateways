package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.SecondaryLevelSink;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.WorldState;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Client handlers; runs on the client main thread. Data for a view that is closed by now is dropped. */
public final class ClientPayloads {
    private ClientPayloads() {
    }

    public static void sync(GatewayPayloads.Sync payload) {
        GatewayClient.onSync(payload);
    }

    public static void leaving(GatewayPayloads.Leaving payload) {
        GatewayClient.leaving(payload.back());
    }

    public static void entering(GatewayPayloads.Entering payload) {
        GatewayClient.enter(payload.gateway());
    }

    public static void crossed(GatewayPayloads.Crossed payload) {
        GatewayClient.answerCrossing();
        ClientCrossing.onCrossed(payload.gateway());
        GatewayClient.arrived();
    }

    public static void chunk(GatewayPayloads.ViewChunk payload) {
        GatewayClient.chunkArrived(); // wanted or not: the server counts what is on its way
        NetworkFeed feed = GatewayClient.feed(payload.view());
        SecondaryLevelSink sink = sink(feed);
        if (sink != null) {
            sink.acceptChunk(payload.chunk().getX(), payload.chunk().getZ(), payload.chunk().getChunkData(),
                    payload.chunk().getLightData());
            feed.chunksReceived++;
        }
    }

    public static void unload(GatewayPayloads.ViewUnload payload) {
        SecondaryLevelSink sink = sink(payload.view());
        if (sink != null) {
            sink.unloadChunk(payload.x(), payload.z());
        }
    }

    public static void blocks(GatewayPayloads.ViewBlocks payload) {
        NetworkFeed feed = GatewayClient.feed(payload.view());
        SecondaryLevelSink sink = sink(feed);
        if (sink != null) {
            for (int i = 0; i < payload.positions().size(); i++) {
                sink.updateBlock(payload.positions().get(i), payload.states().get(i));
            }
            feed.blockUpdatesReceived += payload.positions().size();
        }
    }

    public static void light(GatewayPayloads.ViewLight payload) {
        SecondaryLevelSink sink = sink(payload.view());
        if (sink != null) {
            sink.updateLight(payload.x(), payload.z(), payload.light());
        }
    }

    public static void blockEntity(GatewayPayloads.ViewBlockEntity payload) {
        SecondaryLevelSink sink = sink(payload.view());
        if (sink != null) {
            sink.updateBlockEntity(payload.packet());
        }
    }

    public static void entities(GatewayPayloads.ViewEntities payload) {
        SecondaryLevelSink sink = sink(payload.view());
        if (sink != null) {
            payload.packets().forEach(sink::acceptEntityPacket);
        }
    }

    public static void worldState(GatewayPayloads.ViewWorldState payload) {
        SecondaryLevelSink sink = sink(payload.view());
        if (sink != null) {
            sink.updateWorldState(new WorldState(payload.gameTime(), payload.dayTime(), payload.rain(), payload.thunder()));
        }
    }

    @Nullable
    private static SecondaryLevelSink sink(int view) {
        return sink(GatewayClient.feed(view));
    }

    @Nullable
    private static SecondaryLevelSink sink(@Nullable NetworkFeed feed) {
        return feed == null ? null : feed.sink();
    }
}
