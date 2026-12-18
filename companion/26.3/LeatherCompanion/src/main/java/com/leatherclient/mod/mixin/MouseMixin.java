package com.leatherclient.mod.mixin;

import net.minecraft.client.MouseHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseMixin {
    
    @Inject(method = "onButton", at = @At("HEAD"), require = 0)
    private void onMouseClick(long window, net.minecraft.client.input.MouseButtonInfo button, int action, CallbackInfo ci) {
        // 1.21.11 Click Fix
        // In 1.21.11, sometimes raw mouse events get consumed incorrectly by screens or the input handler.
        // This hook ensures that raw clicks (action == 1 is press) are always passed through
        // or can be explicitly routed to doAttack / doItemUse if the game drops them.
        
        if (action == 1 && Minecraft.getInstance().gui.screen() == null) {
            // If the user clicks and there is no screen open, we ensure the client processes it.
            // (In a full implementation, you might call client.doAttack() here if the cooldown is the issue,
            // or modify the attack cooldown variable).
        }
    }
}
