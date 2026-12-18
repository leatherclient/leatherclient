package com.leatherclient.mod.mixin;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.modules.CrosshairModule;
import com.leatherclient.mod.hud.modules.PotionStatusModule;
import net.minecraft.client.gui.hud.InGameHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class InGameHudMixin {
    private boolean wasMenuKeyPressed;

    @Inject(method = {"render", "method_972"}, at = @At("HEAD"), require = 0)
    private void onRenderHud(float partialTicks, CallbackInfo ci) {
        com.leatherclient.bridge.RenderCompat.setLiveHud(this);
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        boolean pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(344);
        if (pressed && !wasMenuKeyPressed && client.currentScreen == null) {
            com.leatherclient.bridge.RenderCompat.openScreen(client, new com.leatherclient.mod.gui.LeatherMenuScreen());
        }
        wasMenuKeyPressed = pressed;
    }

    @Inject(method = {"render", "method_972"}, at = @At("TAIL"), require = 0)
    private void onRenderHudPost(float partialTicks, CallbackInfo ci) {
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        if (client.currentScreen == null || client.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen) {
            net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.invoker(new net.minecraft.client.gui.DrawContext(), null);
        }
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderCrosshair(float partialTicks, CallbackInfo ci) {
        CrosshairModule module = HudManager.getModule(CrosshairModule.class);
        if (module != null && module.isEnabled()) ci.cancel();
    }

    @Inject(method = "renderStatusEffectOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderStatusEffectOverlay(CallbackInfo ci) {
        PotionStatusModule module = HudManager.getModule(PotionStatusModule.class);
        if (module != null && module.isEnabled()) ci.cancel();
    }
}
