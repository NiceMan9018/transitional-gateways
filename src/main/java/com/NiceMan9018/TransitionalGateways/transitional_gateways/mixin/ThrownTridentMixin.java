package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.TridentReturn;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A trident with Loyalty comes back by the gateway, not to its owner's coordinates in the wrong world. */
@Mixin(ThrownTrident.class)
public abstract class ThrownTridentMixin implements TridentReturn.Returning {
    @Shadow
    @Final
    private static EntityDataAccessor<Byte> ID_LOYALTY;
    @Shadow
    private boolean dealtDamage;

    @Override
    public boolean gateways$returning() {
        ThrownTrident self = (ThrownTrident) (Object) this;
        return self.getEntityData().get(ID_LOYALTY) > 0 && (dealtDamage || self.isNoPhysics());
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getEyePosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gateways$returnThroughGateway(Entity owner) {
        return TridentReturn.target((ThrownTrident) (Object) this, owner);
    }
}
