package com.leatherclient.mod.mixin;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.modules.CrosshairModule;
import com.leatherclient.mod.hud.modules.PotionStatusModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 26.x moved the in-game HUD out of Gui into Hud, and the crosshair/effect passes are now
// "extract" methods that record render state rather than drawing immediately.
@Mixin(Hud.class)
public class InGameHudMixin {

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderCrosshair(GuiGraphicsExtractor graphics, net.minecraft.client.DeltaTracker deltaTracker, CallbackInfo ci) {
        CrosshairModule crosshair = HudManager.getModule(CrosshairModule.class);
        if (crosshair != null && crosshair.isEnabled()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderStatusEffectOverlay(GuiGraphicsExtractor graphics, net.minecraft.client.DeltaTracker deltaTracker, CallbackInfo ci) {
        PotionStatusModule potionStatus = HudManager.getModule(PotionStatusModule.class);
        if (potionStatus != null && potionStatus.isEnabled()) {
            ci.cancel();
        }
    }
}
