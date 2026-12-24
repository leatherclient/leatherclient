package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.LeatherTitleMenu;
import com.leatherclient.mod.util.NanoOverlay;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {

    @Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
    private void leather$titleInput(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof TitleScreen ts) LeatherTitleMenu.onFrame(ts, mouseX, mouseY);
    }

    @Inject(method = "init", at = @At("TAIL"), require = 0)
    private void leather$titleInit(CallbackInfo ci) {
        LeatherTitleMenu.onScreenInit();
    }

    // Keep the vanilla panorama, then draw the custom Leather title over it and skip the vanilla logo,
    // splash, buttons and version text.
    @Inject(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/TitleScreen;extractPanorama(Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V",
            shift = At.Shift.AFTER), cancellable = true, require = 0)
    private void leather$titleOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!LeatherTitleMenu.active()) return;
        NanoOverlay.drawOverlay(graphics, LeatherTitleMenu::renderNvg);
        ci.cancel();
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void leather$titleFallback(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (LeatherTitleMenu.active() || com.leatherclient.mod.util.NanoOverlay.vulkanMode()) return;
        NanoOverlay.drawOverlay(graphics, LeatherTitleMenu::renderNvg);
    }

    // Hidden vanilla widgets must not react to clicks while the custom title is active.
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
    private void leather$blockClicks(CallbackInfoReturnable<Boolean> cir) {
        if (LeatherTitleMenu.active()) cir.setReturnValue(true);
    }
}
