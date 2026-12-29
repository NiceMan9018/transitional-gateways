package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface EntityAccessor {
    /** Ticks until it can ride anything again. */
    @Accessor("boardingCooldown")
    void gateways$boardingCooldown(int ticks);
}
