package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPortals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.TheEndPortalRenderer;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The starry surface of an End portal one can see through. A block entity draws it, not the terrain. */
@Mixin(TheEndPortalRenderer.class)
public abstract class TheEndPortalRendererMixin {
    @Inject(method = "render(Lnet/minecraft/world/level/block/entity/TheEndPortalBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$render(TheEndPortalBlockEntity block, float partialTick, PoseStack pose, MultiBufferSource buffers,
                                              int light, int overlay, CallbackInfo ci) {
        if (block.getLevel() != null && ClientPortals.isHidden(block.getLevel(), block.getBlockPos())) {
            ci.cancel();
        }
    }
}
