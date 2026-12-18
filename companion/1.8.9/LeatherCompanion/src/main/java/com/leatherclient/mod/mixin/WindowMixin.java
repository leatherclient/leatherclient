package com.leatherclient.mod.mixin;

import net.minecraft.client.util.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
public class WindowMixin {
    @Inject(method = "toggleFullscreen", at = @At("HEAD"), cancellable = true, require = 0)
    private void blockExclusiveFullscreen(CallbackInfo ci) {
        if (Boolean.getBoolean("leather.enforceDiscordOverlay")
                && !((Window) (Object) this).isFullscreen()) ci.cancel();
    }

    @ModifyVariable(method = "updateFullscreen", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private boolean forceWindowed(boolean requestedFullscreen) {
        return Boolean.getBoolean("leather.enforceDiscordOverlay") ? false : requestedFullscreen;
    }
}
