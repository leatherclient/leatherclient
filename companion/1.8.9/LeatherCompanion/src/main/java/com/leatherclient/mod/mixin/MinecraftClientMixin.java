package com.leatherclient.mod.mixin;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Dispatches ClientTickEvents.END_CLIENT_TICK at the end of every client tick.
 *
 * On 1.8.9 the Fabric API event bus is not available, so LeatherBridge-1.8.9
 * provides its own lightweight implementation of ClientTickEvents that stores
 * listeners in a CopyOnWriteArrayList.  This Mixin is the glue that fires the
 * stored listeners every tick so that:
 *   - HUD modules receive their tick() calls (Speed, ToggleSprintModule, etc.)
 *   - The right-shift menu keybind is polled once per tick
 *   - Per-module keybinds are checked and toggles are applied
 *
 * Target method: MinecraftClient.tick()
 * Yarn 1.8.9 mapped name: "tick"  (intermediary: method_1523 / method_1482)
 * require = 0 so that this silently skips if the method name doesn't match
 * under a different build of the mappings.
 */
@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {

    @Inject(method = {"tick", "method_1523", "method_1482"}, at = @At("TAIL"), require = 0)
    private void onEndTick(CallbackInfo ci) {
        try {
            MinecraftClient mc = (MinecraftClient) (Object) this;
            com.leatherclient.bridge.RenderCompat.setLiveMinecraft(mc);
            if (Boolean.getBoolean("leather.enforceDiscordOverlay")) {
                mc.options.getFullscreen().setValue(false);
                if (mc.getWindow().isFullscreen()) mc.getWindow().toggleFullscreen();
            }
        } catch (Throwable ignored) {
            // Never let a mixin exception crash the game.
        }
    }

    @Inject(method = {"doAttack", "method_1508", "clickMouse"}, at = @At("HEAD"), require = 0)
    private void onDoAttack(CallbackInfoReturnable<Boolean> cir) {
        try {
            MinecraftClient mc = (MinecraftClient) (Object) this;
            Object targeted = null;
            java.lang.reflect.Field fTarget = com.leatherclient.bridge.EntityCompat.findField(mc.getClass(), "field_7630", "targetedentity", "field_1764", "field_71476_x", "pointedEntity");
            if (fTarget != null) {
                targeted = fTarget.get(mc);
            }
            Object player = com.leatherclient.bridge.RenderCompat.getPlayer(mc);
            if (targeted != null && player != null) {
                double d = com.leatherclient.bridge.EntityCompat.distance(player, targeted);
                if (d > 0.0) {
                    com.leatherclient.mod.util.PvPTracker.registerHit(d, (targeted instanceof net.minecraft.entity.Entity) ? (net.minecraft.entity.Entity) targeted : null);
                }
            }
        } catch (Throwable ignored) {}
    }
}
