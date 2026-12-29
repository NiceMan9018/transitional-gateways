package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.EntityStreamer;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.EntityTracker;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What the server tells players near an entity also reaches those who see it through a gateway. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin implements EntityTracker {
    @Shadow
    @Final
    ServerEntity serverEntity;
    @Shadow
    @Final
    Entity entity;
    @Shadow
    @Final
    private java.util.Set<net.minecraft.server.network.ServerPlayerConnection> seenBy;

    @Override
    public void gateways$forget(net.minecraft.server.level.ServerPlayer player) {
        if (seenBy.remove(player.connection)) {
            entity.stopSeenByPlayer(player);
            net.neoforged.neoforge.event.EventHooks.onStopEntityTracking(entity, player);
        }
    }

    @Override
    public Entity gateways$entity() {
        return entity;
    }

    @Override
    public ServerEntity gateways$serverEntity() {
        return serverEntity;
    }

    @Inject(method = "broadcast(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"))
    private void transitional_gateways$broadcast(Packet<?> packet, CallbackInfo ci) {
        EntityStreamer.onBroadcast(entity, packet);
    }

    @Inject(method = "broadcastRemoved", at = @At("HEAD"))
    private void transitional_gateways$removed(CallbackInfo ci) {
        EntityStreamer.onRemoved(entity);
    }
}
