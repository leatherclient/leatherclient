package com.leatherclient.mod.mixin;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.modules.CrosshairModule;
import com.leatherclient.mod.hud.modules.PotionStatusModule;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class InGameHudMixin {

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderCrosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        CrosshairModule crosshair = HudManager.getModule(CrosshairModule.class);
        if (crosshair != null && crosshair.isEnabled()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderStatusEffectOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderStatusEffectOverlay(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        PotionStatusModule potionStatus = HudManager.getModule(PotionStatusModule.class);
        if (potionStatus != null && potionStatus.isEnabled()) {
            ci.cancel();
        }
    }
}
