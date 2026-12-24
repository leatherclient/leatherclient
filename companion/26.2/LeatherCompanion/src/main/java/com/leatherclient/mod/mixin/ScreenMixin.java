package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.LeatherTitleMenu;
import com.leatherclient.mod.gui.VanillaScreenTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Screen.class)
public abstract class ScreenMixin {

    // Hidden vanilla title-screen widgets must not react to keyboard activation while the custom title is active.
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true, require = 0)
    private void leather$blockTitleKeys(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof TitleScreen && LeatherTitleMenu.active()) cir.setReturnValue(true);
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"), require = 0)
    private void leather$themeTick(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof Screen s) VanillaScreenTheme.onFrameTick(s, mouseX, mouseY);
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", shift = At.Shift.AFTER), require = 0)
    private void leather$themeBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof Screen s) VanillaScreenTheme.renderBackgroundImage(graphics, s);
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("TAIL"), require = 0)
    private void leather$themeOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof Screen s && VanillaScreenTheme.shouldTheme(s)) {
            if (com.leatherclient.mod.util.NanoOverlay.vulkanMode()) return;
            com.leatherclient.mod.util.NanoOverlay.drawOverlay(graphics, () -> VanillaScreenTheme.renderNvg(s));
        }
    }
}
