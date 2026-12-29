package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Boat.class)
public interface BoatAccessor {
    /** How fast it turns, in degrees a tick. */
    @Accessor("deltaRotation")
    float gateways$deltaRotation();

    @Accessor("deltaRotation")
    void gateways$deltaRotation(float value);
}
