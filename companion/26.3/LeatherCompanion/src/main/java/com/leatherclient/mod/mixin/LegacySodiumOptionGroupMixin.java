package com.leatherclient.mod.mixin;

import java.lang.reflect.Method;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.options.OptionGroup$Builder", remap = false)
public class LegacySodiumOptionGroupMixin {
    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void hideFullscreenOptions(@Coerce Object option, CallbackInfoReturnable<Object> cir) {
        if (!Boolean.getBoolean("leather.enforceDiscordOverlay")) return;

        try {
            Method getName = option.getClass().getMethod("getName");
            if (String.valueOf(getName.invoke(option)).contains("options.fullscreen")) {
                cir.setReturnValue(this);
            }
        } catch (ReflectiveOperationException ignored) {
            // Sodium changed internally; fullscreen remains blocked by WindowMixin.
        }
    }
}
