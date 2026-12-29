package com.NiceMan9018.TransitionalGateways.transitional_gateways.registry;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.item.GatewayKeyItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GatewayItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TransitionalGateways.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, TransitionalGateways.MODID);

    public static final DeferredItem<BlockItem> GATEWAY_FRAME = ITEMS.registerSimpleBlockItem("gateway_frame", GatewayBlocks.GATEWAY_FRAME);
    public static final DeferredItem<GatewayKeyItem> GATEWAY_KEY = ITEMS.register("gateway_key",
            () -> new GatewayKeyItem(new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("gateways", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.transitional_gateways"))
            .icon(() -> GATEWAY_KEY.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(GATEWAY_FRAME.get());
                output.accept(GATEWAY_KEY.get());
            })
            .build());

    private GatewayItems() {
    }
}
