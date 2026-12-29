package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.HeldChunks;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chunks the client already has from the view it walked into are not sent again. */
@Mixin(PlayerChunkSender.class)
public abstract class PlayerChunkSenderMixin {
    @Shadow
    @Final
    private LongSet pendingChunks;

    @Inject(method = "sendNextChunks", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$held(ServerPlayer player, CallbackInfo ci) {
        if (HeldChunks.beforeSending(player, pendingChunks)) {
            ci.cancel();
        }
    }
}
