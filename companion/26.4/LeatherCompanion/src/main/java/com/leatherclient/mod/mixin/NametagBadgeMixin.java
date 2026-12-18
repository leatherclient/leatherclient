package com.leatherclient.mod.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// The nametag takes its text from the player's display name on every version (1.21.1 builds it in the renderer, 1.21.2+
// stores it in the render state), whereas renderLabelIfPresent's signature changed completely, which silently
// disabled the old EntityRendererMixin. So the badge is added where the name is made. PlayerEntity overrides
// getDisplayName; Entity's covers versions where it doesn't - the badge check keeps it from being added twice.
public final class NametagBadgeMixin {
    private NametagBadgeMixin() {}

    @Mixin(Player.class)
    public static abstract class OnPlayer {
        @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true, require = 0)
        private void leather$badge(CallbackInfoReturnable<Component> cir) { com.leatherclient.mod.util.NametagBadge.apply(this, cir); }
    }

    @Mixin(Entity.class)
    public static abstract class OnEntity {
        @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true, require = 0)
        private void leather$badge(CallbackInfoReturnable<Component> cir) { com.leatherclient.mod.util.NametagBadge.apply(this, cir); }
    }
}
