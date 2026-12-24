package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.VanillaScreenTheme;
import net.minecraft.client.gui.ParentElement;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParentElement.class)
public interface ParentElementMixin {

    // Raw intermediary name (remap=false): the mouseClicked descriptor changed between 1.21.1
    // and 1.21.11, but the intermediary method id is the same. No target args so both match.
    @Inject(method = "method_25402", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    default void leather$screenThemeClick(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Screen screen && VanillaScreenTheme.shouldCaptureClick(screen)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true, require = 0)
    default void leather$screenThemeScroll(double mouseX, double mouseY, double horizontalAmount,
                                           double verticalAmount, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Screen screen && VanillaScreenTheme.onScroll(screen, mouseX, mouseY, verticalAmount)) {
            cir.setReturnValue(true);
        }
    }
}
