package com.NiceMan9018.TransitionalGateways.transitional_gateways;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayNetwork;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

/**
 * Transitional Gateways: build two frames, link them with a Gateway Key, and see and walk through
 * from one to the other, across dimensions. The server half (linking, travel, streaming the far side)
 * is self-contained; the client draws the far side with Aetherion Core.
 */
@Mod(TransitionalGateways.MODID)
public final class TransitionalGateways {
    public static final String MODID = "transitional_gateways";

    public TransitionalGateways(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, GatewayConfig.SPEC);
        GatewayBlocks.BLOCKS.register(modBus);
        GatewayItems.ITEMS.register(modBus);
        GatewayItems.TABS.register(modBus);
        modBus.addListener(GatewayNetwork::register);
    }
}
