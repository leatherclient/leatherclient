package com.leatherclient.mod.mixin;

import java.lang.reflect.Field;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.config.builder.OptionGroupBuilderImpl", remap = false)
public class SodiumOptionGroupMixin {
    @Inject(method = "addOption", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void hideFullscreenOptions(@Coerce Object optionBuilder, CallbackInfoReturnable<Object> cir) {
        if (!Boolean.getBoolean("leather.enforceDiscordOverlay")) return;

        try {
            Class<?> type = optionBuilder.getClass();
            while (type != null) {
                try {
                    Field id = type.getDeclaredField("id");
                    id.setAccessible(true);
                    if (String.valueOf(id.get(optionBuilder)).startsWith("sodium:general.fullscreen")) {
                        cir.setReturnValue(this);
                    }
                    return;
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (ReflectiveOperationException ignored) {
            // Sodium changed internally; fullscreen remains blocked by WindowMixin.
        }
    }
}
