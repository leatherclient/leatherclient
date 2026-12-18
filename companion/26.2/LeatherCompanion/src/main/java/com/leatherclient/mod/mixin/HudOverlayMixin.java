package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.LeatherMenuScreen;
import com.leatherclient.mod.util.NanoOverlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Message popups are drawn with NanoVG at the end of the HUD pass (outside the menu, the menu's
// own ScreenMixin covers them). Same overlay-target trick as the menu: render with NanoVG into our
// texture, then blit it through the GUI extractor.
@Mixin(Hud.class)
public class HudOverlayMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void leather$nanoPopups(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.screen() instanceof LeatherMenuScreen) return;
        if (!com.leatherclient.mod.config.LeatherConfig.getNanoPopups()) return;
        if (!com.leatherclient.mod.hud.Toasts.active()) return;
        NanoOverlay.drawOverlay(graphics, com.leatherclient.mod.hud.Toasts::renderNvg);
    }
}
