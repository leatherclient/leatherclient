package com.leatherclient.mod.mixin;

import net.minecraft.client.gl.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Hook the framebuffer -> window blit (OneConfig's Mixin_FramebufferRenderEvent approach). At TAIL
// of this, MC's GUI is composited to the window (fbo 0) and not yet swapped, so NanoVG drawn here
// lands on the presented buffer instead of being overwritten by the blit (which is what killed our
// inline draws). Multi-name target + require=0 so it resolves across the 1.21.1/1.21.11 split.
@Mixin(Framebuffer.class)
public class FramebufferMixin {

    // On 1.21.11 the blit method is no-arg (the int w/h params were removed in the new pipeline),
    // so the handler takes no game args. require=0 keeps it from crashing if it still doesn't match.
    @Inject(method = {"draw", "method_1237", "method_35665"}, at = @At("TAIL"), require = 0)
    private void leather$afterBlit(CallbackInfo ci) {
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc == null) return;
        boolean menuOpen = mc.currentScreen instanceof com.leatherclient.mod.gui.LeatherMenuScreen;
        boolean titleOpen = mc.currentScreen instanceof net.minecraft.client.gui.screen.TitleScreen;
        boolean vanillaTheme = mc.currentScreen != null
                && com.leatherclient.mod.gui.VanillaScreenTheme.shouldTheme(mc.currentScreen);
        // Outside the menu/title NanoVG only draws the message popups (and only if the option is on); everything else
        // uses the game's drawing. The GL state is saved/restored and the game's cache re-synced around it.
        boolean popups = !menuOpen && !titleOpen && !vanillaTheme && com.leatherclient.mod.config.LeatherConfig.getNanoPopups() && com.leatherclient.mod.hud.Toasts.active();
        if (!menuOpen && !titleOpen && !vanillaTheme && !popups) return;
        com.leatherclient.mod.util.NanoVgRenderer.begin();
        try {
            if (menuOpen) ((com.leatherclient.mod.gui.LeatherMenuScreen) mc.currentScreen).renderNvg();
            else if (titleOpen) com.leatherclient.mod.gui.LeatherTitleMenu.renderNvg();
            else if (vanillaTheme) com.leatherclient.mod.gui.VanillaScreenTheme.renderNvg(mc.currentScreen);
            com.leatherclient.mod.hud.Toasts.renderNvg();
        } finally {
            com.leatherclient.mod.util.NanoVgRenderer.end();
        }
    }
}
