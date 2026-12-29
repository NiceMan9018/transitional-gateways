package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.SecondaryLevelFeed;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.SecondaryLevelSink;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.SecondaryLevelSpec;
import javax.annotation.Nullable;
import net.minecraft.world.level.ChunkPos;

/**
 * Aetherion feed for one far-side dimension, filled by Gateways' payloads. The server decides what
 * to stream (from its own copy of the camera), so focus changes need no request.
 */
final class NetworkFeed implements SecondaryLevelFeed {
    private final SecondaryLevelSpec spec;
    @Nullable
    private volatile SecondaryLevelSink sink;
    private final int serial;
    long chunksReceived;
    long blockUpdatesReceived;

    NetworkFeed(SecondaryLevelSpec spec, int serial) {
        this.serial = serial;
        this.spec = spec;
    }

    @Override
    public SecondaryLevelSpec spec() {
        return spec;
    }

    @Override
    public void attach(SecondaryLevelSink sink) {
        this.sink = sink;
    }

    @Override
    public void updateFocus(ChunkPos center, int radius) {
    }

    /** Whole chunks from the player's own server: the level can become the player's world on arrival. */
    @Override
    public boolean promotable() {
        return true;
    }

    @Override
    public void promoted() {
        GatewayClient.promoted(serial);
    }

    @Override
    public void detach() {
        sink = null;
    }

    @Nullable
    SecondaryLevelSink sink() {
        return sink;
    }
}
