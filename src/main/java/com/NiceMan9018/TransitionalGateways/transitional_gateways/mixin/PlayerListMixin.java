package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.ViewStreamer;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Broken blocks, splashing potions, opening chests and the like, also for those who see them through a gateway. */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow
    @Final
    private MinecraftServer server;

    @Inject(method = "broadcast", at = @At("HEAD"))
    private void transitional_gateways$effect(@Nullable Player except, double x, double y, double z, double radius,
                                              ResourceKey<Level> dimension, Packet<?> packet, CallbackInfo ci) {
        ServerLevel level = packet instanceof ClientboundLevelEventPacket || packet instanceof ClientboundBlockEventPacket
                ? server.getLevel(dimension) : null;
        if (level == null) {
            return;
        }
        if (packet instanceof ClientboundLevelEventPacket event) {
            ViewStreamer.onEffect(level, null, x, y, z, radius, event);
        } else if (packet instanceof ClientboundBlockEventPacket event) {
            ViewStreamer.onEffect(level, null, x, y, z, radius, event);
        }
    }
}
