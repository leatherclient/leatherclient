package com.leatherclient.mod.mixin;

import com.leatherclient.mod.gui.LeatherTitleMenu;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {

    @Inject(method = "init", at = @At("TAIL"), require = 0)
    private void leather$titleInit(CallbackInfo ci) {
        LeatherTitleMenu.onScreenInit();
    }

    // Input is polled here (same approach the old title shortcut used) so we don't depend on the
    // mouseClicked/DrawContext signatures, which differ between 1.21.1 and 1.21.11.
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void leather$titleInput(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        LeatherTitleMenu.onFrame((TitleScreen) (Object) this, mouseX, mouseY);
    }

    // Keep the vanilla panorama background but skip the vanilla logo, splash, buttons and version text -
    // the custom title menu draws in the framebuffer hook instead (over the panorama).
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screen/TitleScreen;renderPanoramaBackground(Lnet/minecraft/client/gui/DrawContext;F)V",
            shift = At.Shift.AFTER), cancellable = true, require = 0)
    private void leather$skipVanillaTitle(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (LeatherTitleMenu.active()) ci.cancel();
    }

    // The vanilla widgets are still in the screen's child list even though they aren't drawn.
    // Raw intermediary name because the mouseClicked descriptor changed in 1.21.11 (Click/boolean).
    @Inject(method = "method_25402", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void leather$blockClicks(CallbackInfoReturnable<Boolean> cir) {
        if (LeatherTitleMenu.active()) cir.setReturnValue(true);
    }
}
