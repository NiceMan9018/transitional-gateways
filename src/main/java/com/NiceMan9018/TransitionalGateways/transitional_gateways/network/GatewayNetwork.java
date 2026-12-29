package com.NiceMan9018.TransitionalGateways.transitional_gateways.network;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.ViewStreamer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers the payloads. Client handlers are called through lambdas so the client classes are only
 * loaded when a payload actually arrives on a client.
 */
public final class GatewayNetwork {
    private GatewayNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("9");
        registrar.playToClient(GatewayPayloads.Sync.TYPE, GatewayPayloads.Sync.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.sync(payload));
        registrar.playToClient(GatewayPayloads.Leaving.TYPE, GatewayPayloads.Leaving.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.leaving(payload));
        registrar.playToClient(GatewayPayloads.Crossed.TYPE, GatewayPayloads.Crossed.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.crossed(payload));
        registrar.playToClient(GatewayPayloads.Entering.TYPE, GatewayPayloads.Entering.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.entering(payload));
        registrar.playToClient(GatewayPayloads.ViewChunk.TYPE, GatewayPayloads.ViewChunk.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.chunk(payload));
        registrar.playToClient(GatewayPayloads.ViewUnload.TYPE, GatewayPayloads.ViewUnload.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.unload(payload));
        registrar.playToClient(GatewayPayloads.ViewBlocks.TYPE, GatewayPayloads.ViewBlocks.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.blocks(payload));
        registrar.playToClient(GatewayPayloads.ViewLight.TYPE, GatewayPayloads.ViewLight.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.light(payload));
        registrar.playToClient(GatewayPayloads.ViewBlockEntity.TYPE, GatewayPayloads.ViewBlockEntity.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.blockEntity(payload));
        registrar.playToClient(GatewayPayloads.ViewEntities.TYPE, GatewayPayloads.ViewEntities.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.entities(payload));
        registrar.playToClient(GatewayPayloads.ViewWorldState.TYPE, GatewayPayloads.ViewWorldState.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPayloads.worldState(payload));
        registrar.playToServer(GatewayPayloads.ChunksArrived.TYPE, GatewayPayloads.ChunksArrived.STREAM_CODEC,
                (payload, context) -> ViewStreamer.onChunksArrived((ServerPlayer) context.player(), payload.count()));
        registrar.playToServer(GatewayPayloads.Arrived.TYPE, GatewayPayloads.Arrived.STREAM_CODEC,
                (payload, context) -> com.NiceMan9018.TransitionalGateways.transitional_gateways.server.HeldChunks.onArrived((ServerPlayer) context.player(), payload.serial()));
        registrar.playToServer(GatewayPayloads.ViewRequest.TYPE, GatewayPayloads.ViewRequest.STREAM_CODEC,
                (payload, context) -> ViewStreamer.onRequest((ServerPlayer) context.player(), payload));
    }
}
