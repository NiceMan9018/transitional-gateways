package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.ViewStreamer;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.GatewayServerEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every block change the server reports to clients also reaches gateway views and breaking. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(method = "sendBlockUpdated", at = @At("TAIL"))
    private void transitional_gateways$blockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags,
                                                    CallbackInfo ci) {
        GatewayServerEvents.onBlockChanged((ServerLevel) (Object) this, pos, oldState, newState);
    }

    // What vanilla sends to the players of this level itself; the rest goes through PlayerListMixin.

    @Inject(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", at = @At("HEAD"))
    private void transitional_gateways$particles(ParticleOptions type, double x, double y, double z, int count,
                                                 double xOffset, double yOffset, double zOffset, double speed, CallbackInfoReturnable<Integer> cir) {
        transitional_gateways$send(null, type, false, x, y, z, count, xOffset, yOffset, zOffset, speed);
    }

    @Inject(method = "sendParticles(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/particles/ParticleOptions;ZDDDIDDDD)Z",
            at = @At("HEAD"))
    private void transitional_gateways$particlesFor(ServerPlayer player, ParticleOptions type, boolean far, double x, double y, double z, int count,
                                                    double xOffset, double yOffset, double zOffset, double speed, CallbackInfoReturnable<Boolean> cir) {
        transitional_gateways$send(player, type, far, x, y, z, count, xOffset, yOffset, zOffset, speed);
    }

    @Unique
    private void transitional_gateways$send(@Nullable ServerPlayer player, ParticleOptions type, boolean far, double x, double y, double z, int count,
                                            double xOffset, double yOffset, double zOffset, double speed) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (ViewStreamer.isViewed(level)) {
            ViewStreamer.onEffect(level, player, x, y, z, far ? 512.0 : 32.0, new ClientboundLevelParticlesPacket(
                    type, far, x, y, z, (float) xOffset, (float) yOffset, (float) zOffset, (float) speed, count));
        }
    }

    @Inject(method = "destroyBlockProgress", at = @At("HEAD"))
    private void transitional_gateways$cracks(int breakerId, BlockPos pos, int progress, CallbackInfo ci) {
        ViewStreamer.onEffect((ServerLevel) (Object) this, null, pos.getX(), pos.getY(), pos.getZ(), 32.0,
                new ClientboundBlockDestructionPacket(breakerId, pos.immutable(), progress));
    }

    @ModifyReturnValue(method = "explode", at = @At("RETURN"))
    private Explosion transitional_gateways$explosion(Explosion explosion) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (ViewStreamer.isViewed(level)) {
            Vec3 at = explosion.center();
            ViewStreamer.onEffect(level, null, at.x, at.y, at.z, 64.0, new ClientboundExplodePacket(at.x, at.y, at.z, explosion.radius(),
                    explosion.getToBlow(), null, explosion.getBlockInteraction(), explosion.getSmallExplosionParticles(),
                    explosion.getLargeExplosionParticles(), explosion.getExplosionSound()));
        }
        return explosion;
    }
}
