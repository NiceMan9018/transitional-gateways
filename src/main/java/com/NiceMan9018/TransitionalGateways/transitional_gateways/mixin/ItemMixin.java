package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.Surfaces;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Buckets, boats and others that look for their target themselves. */
@Mixin(Item.class)
public abstract class ItemMixin {
    @ModifyReturnValue(method = "getPlayerPOVHitResult", at = @At("RETURN"))
    private static BlockHitResult transitional_gateways$stopAtSurface(BlockHitResult hit, Level level, Player player, ClipContext.Fluid fluids) {
        return (BlockHitResult) Surfaces.stop(level, player.getEyePosition(), hit);
    }
}
