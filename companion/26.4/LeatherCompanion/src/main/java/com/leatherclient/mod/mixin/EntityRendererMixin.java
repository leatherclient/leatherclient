package com.leatherclient.mod.mixin;

import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;


// Mod-exclusive Leather badge: prepends the badge glyph (see PlayerListHudMixin/badge.json for
// how that's registered) to the nametag's Text itself and lets vanilla render it completely
// unmodified - background box, billboard, scale, distance culling, all of it for free, exactly
// like a normal nametag. This replaced an earlier version that cancelled vanilla's render and
// hand-called RenderLayer/VertexConsumer/TextRenderer.draw directly, which crashed outright on
// 1.21.11 (NoSuchMethodError - those are exactly the "most overhauled" APIs RenderCompat already
// exists to route around). Pure Text construction has none of that fragile surface, and even if
// something about it were ever wrong, the failure mode is "badge doesn't show" rather than a crash.
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity> {

    private static final Identifier BADGE_FONT = com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "badge");
    private static final String BADGE_CHAR = "\uE000";

    @org.spongepowered.asm.mixin.injection.Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherBadge(T entity, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Component> cir) {
        Component text = cir.getReturnValue();
        if (text == null) return;
        if (!(entity instanceof AbstractClientPlayer player)) return;

        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(player.getGameProfile());
        if (playerName == null || !LeatherApi.isLeatherUser(playerName)) return;

        cir.setReturnValue(TextCompat.prependBadge(text));
    }
}
