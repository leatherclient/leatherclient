package com.leatherclient.mod.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {

    private static final String WATERMARK = "LeatherCompanion Mod v2.7";

    // "Leather Network" shortcut in the top-left of the title screen. Drawn here and clicked by polling the
    // mouse (like the menu itself) because the screen click API differs between the compile and runtime versions.
    private static boolean leatherBtnWasDown = false;

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void addLeatherNetworkButton(GuiGraphicsExtractor context, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        int x = 8, y = 8, w = 112, h = 20;
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        boolean connected = net != null && net.isConnected();

        if (com.leatherclient.mod.hud.HudNvg.enabled()) { // smooth NanoVG button, drawn at the framebuffer hook
            final boolean isHover = hover, isUp = connected;
            com.leatherclient.mod.hud.HudNvg.later(() -> {
                com.leatherclient.mod.util.UiRender.roundedRect(x, y, w, 20, 6, isHover ? 0xE02A2A30 : 0xD0141418);
                com.leatherclient.mod.util.UiRender.roundedRect(x + 8, y + 7, 6, 6, 3, isUp ? 0xFF22C55E : 0xFFEF4444);
                com.leatherclient.mod.util.UiRender.text("Leather Network", x + 20, y + 5, 0xFFFFFFFF, 8.5f);
            });
        } else {
            com.leatherclient.mod.util.RoundedUtil.drawRoundedRect(context, x, y, w, h, 4, hover ? 0xE02A2A30 : 0xD0141418);
            com.leatherclient.mod.util.RoundedUtil.drawRoundedRect(context, x + 7, y + 7, 6, 6, 3, connected ? 0xFF22C55E : 0xFFEF4444);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, mc.font, "Leather Network", x + 18, y + 6, 0xFFFFFFFF);
        }

        boolean down = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        if (down && !leatherBtnWasDown && hover) {
            com.leatherclient.bridge.RenderCompat.openScreen(mc, new com.leatherclient.mod.gui.LeatherMenuScreen(connected ? 1 : 0));
        }
        leatherBtnWasDown = down;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void addEvilLeatherNotice(GuiGraphicsExtractor context, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (!com.leatherclient.mod.util.NanoOverlay.vulkanMode()) return;
        String notice = "EVIL LEATHER MODE ACTIVATED: Swap back to opengl to disable";
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        int width = mc.font.width(notice);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, mc.font, notice,
                (context.guiWidth() - width) / 2, 36, 0xFFFF4444);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void addLeatherWatermark(GuiGraphicsExtractor context, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        int y = ((TitleScreen) (Object) this).height - 20;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(
                context,
                net.minecraft.client.Minecraft.getInstance().font,
                WATERMARK,
                2,
                y,
                0xFF00FF00
        );
    }
}
