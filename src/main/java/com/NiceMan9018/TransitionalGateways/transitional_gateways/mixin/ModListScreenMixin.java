package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.AnimatedBanner;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.gui.widget.ModListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes whose page the mod list shows, for {@link ModListInfoPanelMixin}. */
@Mixin(value = ModListScreen.class, remap = false)
public class ModListScreenMixin {
    @Shadow
    private ModListWidget.ModEntry selected;

    @Inject(method = "updateCache", at = @At("HEAD"), require = 0)
    private void gateways$selected(CallbackInfo ci) {
        AnimatedBanner.select(selected != null && selected.getInfo().getModId().equals(TransitionalGateways.MODID));
    }
}
