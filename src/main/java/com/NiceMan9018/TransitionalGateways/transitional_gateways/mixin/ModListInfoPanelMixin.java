package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.AnimatedBanner;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.gui.widget.ScrollPanel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * This mod's page gets its moving banner and the room for it; every other mod's page stays as it is, with the 50 pixels
 * NeoForge gives a logo. Not required: only decoration.
 */
@Mixin(targets = "net.neoforged.neoforge.client.gui.ModListScreen$InfoPanel", remap = false)
public abstract class ModListInfoPanelMixin extends ScrollPanel {
    /** What the panel leaves free on both sides of the logo together (twice its PADDING). */
    @Unique
    private static final int GATEWAYS$SIDES = 12;

    private ModListInfoPanelMixin(Minecraft client, int width, int height, int top, int left) {
        super(client, width, height, top, left);
    }

    @ModifyExpressionValue(method = {"getContentHeight", "drawPanel"}, require = 0, at = @At(value = "CONSTANT", args = "intValue=50"))
    private int gateways$logoHeight(int height) {
        return AnimatedBanner.selected ? AnimatedBanner.height(width - GATEWAYS$SIDES) : height;
    }

    /** Where the text begins, for the links in it. */
    @ModifyExpressionValue(method = "findTextLine", require = 0, at = @At(value = "CONSTANT", args = "doubleValue=50.0"))
    private double gateways$textBelowLogo(double height) {
        return AnimatedBanner.selected ? AnimatedBanner.height(width - GATEWAYS$SIDES) : height;
    }

    @WrapOperation(method = "drawPanel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitInscribed(Lnet/minecraft/resources/ResourceLocation;IIIIIIZZ)V"))
    private void gateways$animatedBanner(GuiGraphics graphics, ResourceLocation logo, int x, int y, int width, int height,
                                        int logoWidth, int logoHeight, boolean centerX, boolean centerY, Operation<Void> original) {
        if (AnimatedBanner.selected) {
            AnimatedBanner.draw(graphics, x, y, width);
        } else {
            original.call(graphics, logo, x, y, width, height, logoWidth, logoHeight, centerX, centerY);
        }
    }
}
