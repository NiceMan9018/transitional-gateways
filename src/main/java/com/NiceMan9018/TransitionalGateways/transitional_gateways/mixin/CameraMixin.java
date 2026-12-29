package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.CameraSide;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The third-person camera goes through gateways, and each frame's camera decides what they show. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private Entity entity;
    /** Still the eye's when {@code getMaxZoom} looks for obstacles. */
    @Shadow
    private Vec3 position;

    @WrapOperation(method = "getMaxZoom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/BlockGetter;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult transitional_gateways$clip(BlockGetter level, ClipContext context, Operation<BlockHitResult> original,
                                                      @Local(ordinal = 0) Vec3 from, @Local(ordinal = 1) Vec3 to) {
        return transitional_gateways$isMain() && level == entity.level() ? CameraSide.clip(level, position, from, to, context, entity) : original.call(level, context);
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void transitional_gateways$placed(BlockGetter level, Entity entity, boolean detached, boolean reverse, float partialTick, CallbackInfo ci) {
        if (transitional_gateways$isMain()) {
            GatewayClient.cameraPlaced((Camera) (Object) this, entity, detached, partialTick);
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private boolean transitional_gateways$isMain() {
        return Minecraft.getInstance().gameRenderer.getMainCamera() == (Object) this;
    }
}
