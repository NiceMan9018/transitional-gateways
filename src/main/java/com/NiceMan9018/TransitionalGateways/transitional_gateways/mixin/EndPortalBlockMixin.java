package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.EndPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** End portals linked as gateways are fallen through; vanilla must not send anyone as well. */
@Mixin(EndPortalBlock.class)
public abstract class EndPortalBlockMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$entityInside(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
        if (level instanceof ServerLevel server ? EndPortals.handles(server, pos)
                : NetherFrames.linkedOnClient != null && NetherFrames.linkedOnClient.test(level, pos)) {
            ci.cancel();
        }
    }

    /** Less smoke before the view. */
    @Inject(method = "animateTick", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$animateTick(BlockState state, Level level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (random.nextInt(10) != 0 && NetherFrames.linkedOnClient != null && NetherFrames.linkedOnClient.test(level, pos)) {
            ci.cancel();
        }
    }
}
