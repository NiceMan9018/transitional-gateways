package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ArrivingPlayer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;

/** Where the server put the player as they crossed is where they were a moment ago: they are farther on by now. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @WrapMethod(method = "handleMovePlayer")
    private void transitional_gateways$keepWalking(ClientboundPlayerPositionPacket packet, Operation<Void> original) {
        if (!RenderSystem.isOnRenderThread()) {
            original.call(packet); // passed on to the render thread, where it comes by again
            return;
        }
        ArrivingPlayer.placed(() -> original.call(packet));
    }
}
