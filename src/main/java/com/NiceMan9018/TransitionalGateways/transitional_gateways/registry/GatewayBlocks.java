package com.NiceMan9018.TransitionalGateways.transitional_gateways.registry;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GatewayBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(TransitionalGateways.MODID);

    /** Build a rectangle of these around an opening, then link it to another with a Gateway Key. */
    public static final DeferredBlock<Block> GATEWAY_FRAME = BLOCKS.registerSimpleBlock("gateway_frame",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PURPLE)
                    .strength(5.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> 7)
                    .sound(SoundType.AMETHYST));

    private GatewayBlocks() {
    }
}
