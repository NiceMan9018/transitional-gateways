package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;

/** Vanilla's {@code ChunkMap.TrackedEntity}, which is not visible outside its package (by mixin). */
public interface EntityTracker {
    Entity gateways$entity();

    ServerEntity gateways$serverEntity();

    /** The player's client no longer has the entity, and need not be told; it is sent again when it is near them. */
    void gateways$forget(net.minecraft.server.level.ServerPlayer player);
}
