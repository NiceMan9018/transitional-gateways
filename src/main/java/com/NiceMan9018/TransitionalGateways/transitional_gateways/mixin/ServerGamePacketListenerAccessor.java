package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The position a driver's vehicle packets are checked against; vanilla only refreshes it once a tick. */
@Mixin(ServerGamePacketListenerImpl.class)
public interface ServerGamePacketListenerAccessor {
    @Accessor("vehicleFirstGoodX")
    void gateways$vehicleFirstGoodX(double value);

    @Accessor("vehicleFirstGoodY")
    void gateways$vehicleFirstGoodY(double value);

    @Accessor("vehicleFirstGoodZ")
    void gateways$vehicleFirstGoodZ(double value);

    @Accessor("vehicleLastGoodX")
    void gateways$vehicleLastGoodX(double value);

    @Accessor("vehicleLastGoodY")
    void gateways$vehicleLastGoodY(double value);

    @Accessor("vehicleLastGoodZ")
    void gateways$vehicleLastGoodZ(double value);
}
