package com.leatherclient.mod.mixin;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "toggleFullscreen", at = @At("HEAD"), cancellable = true, require = 0)
    private void blockExclusiveFullscreen(CallbackInfo ci) {
        if (Boolean.getBoolean("leather.enforceDiscordOverlay") && !org.lwjgl.opengl.Display.isFullscreen()) ci.cancel();
    }

    @Inject(method = "runGameLoop", at = @At("HEAD"), require = 1)
    private void uploadLeatherTextures(CallbackInfo ci) {
        com.leatherclient.bridge.RenderCompat.runPendingRenderCalls();
    }

    @Inject(method = {"tick", "method_1523", "method_1482"}, at = @At("TAIL"), require = 0)
    private void onEndTick(CallbackInfo ci) {
        try {
            com.leatherclient.bridge.RenderCompat.setLiveMinecraft(this);
            if (Boolean.getBoolean("leather.enforceDiscordOverlay")) {
                forceLegacyWindowed((MinecraftClient) (Object) this);
            }
            ClientTickEvents.END_CLIENT_TICK.invoker((MinecraftClient) (Object) this);
        } catch (Throwable ignored) {}
    }

    private static void forceLegacyWindowed(MinecraftClient client) throws Exception {
        Object options = null;
        java.lang.reflect.Field optionsField = com.leatherclient.bridge.EntityCompat.findField(
                client.getClass(), "options", "field_3823", "gameSettings", "field_71474_y");
        if (optionsField != null) options = optionsField.get(client);
        if (options != null) {
            java.lang.reflect.Field fullscreen = com.leatherclient.bridge.EntityCompat.findField(
                    options.getClass(), "fullscreen", "field_990", "fullScreen");
            if (fullscreen != null) fullscreen.setBoolean(options, false);
        }
        if (org.lwjgl.opengl.Display.isFullscreen()) org.lwjgl.opengl.Display.setFullscreen(false);
    }

    @Inject(method = {"doAttack", "method_1508", "clickMouse"}, at = @At("HEAD"), require = 0)
    private void onDoAttack(CallbackInfo ci) {
        try {
            MinecraftClient mc = (MinecraftClient) (Object) this;
            java.lang.reflect.Field field = com.leatherclient.bridge.EntityCompat.findField(mc.getClass(), "field_7630", "targetedentity", "field_1764", "field_71476_x", "pointedEntity");
            Object targeted = field == null ? null : field.get(mc);
            Object player = com.leatherclient.bridge.RenderCompat.getPlayer(mc);
            if (targeted != null && player != null) {
                double distance = com.leatherclient.bridge.EntityCompat.distance(player, targeted);
                if (distance > 0.0) com.leatherclient.mod.util.PvPTracker.registerHit(distance, targeted instanceof net.minecraft.entity.Entity ? (net.minecraft.entity.Entity) targeted : null);
            }
        } catch (Throwable ignored) {}
    }
}
