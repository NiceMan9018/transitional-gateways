package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
    /** Every tracked entity of the level; the values are {@code EntityTracker}s. */
    @Accessor("entityMap")
    Int2ObjectMap<?> gateways$entityMap();

    @org.spongepowered.asm.mixin.gen.Invoker("getVisibleChunkIfPresent")
    @javax.annotation.Nullable
    net.minecraft.server.level.ChunkHolder gateways$visibleChunk(long pos);
}
