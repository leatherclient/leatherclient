package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.LeatherTitleMenu;
import com.leatherclient.mod.gui.VanillaScreenTheme;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Screen.class)
public abstract class ScreenMixin {

    // Hidden vanilla title-screen widgets must not react to keyboard activation while the custom title is active.
    @Inject(method = "method_25404", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void leather$blockTitleKeys(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof TitleScreen && LeatherTitleMenu.active()) cir.setReturnValue(true);
    }

    // Per-screen background image: runs after vanilla's background pass but before the screen's
    // widgets, so labels, text fields and our NanoVG overlay all draw on top of the image.
    @Inject(method = "renderBackground", at = @At("TAIL"), require = 0)
    private void leather$vanillaThemeBackground(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof Screen screen) VanillaScreenTheme.renderBackgroundImage(context, screen);
    }

    // Polls pointer input + keeps per-screen theme edits applied for every themed vanilla screen.
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void leather$vanillaThemeTick(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof Screen screen) VanillaScreenTheme.onFrameTick(screen, mouseX, mouseY);
    }
}
