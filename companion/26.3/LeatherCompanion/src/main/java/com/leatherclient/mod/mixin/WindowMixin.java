package com.leatherclient.mod.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
public class WindowMixin {
    @Inject(method = "setFullscreen", at = @At("HEAD"), cancellable = true, require = 0)
    private void blockExclusiveFullscreen(boolean fullscreen, CallbackInfo ci) {
        if (fullscreen && Boolean.getBoolean("leather.enforceDiscordOverlay")) ci.cancel();
    }

    // 26.x only re-applies fullscreen when the windowed/fullscreen flag changes; blocking that
    // path is the equivalent of the old "force requestedFullscreen to false" variable edit.
    @Inject(method = "updateFullscreenIfChanged", at = @At("HEAD"), cancellable = true, require = 0)
    private void forceWindowed(CallbackInfo ci) {
        if (Boolean.getBoolean("leather.enforceDiscordOverlay")) ci.cancel();
    }
}
