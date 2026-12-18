package com.leatherclient.mod.mixin;

import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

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

    @ModifyVariable(method = "renderLabelIfPresent", at = @At("HEAD"), argsOnly = true, require = 0)
    private Text injectLeatherBadge(Text text, T entity) {
        if (!(entity instanceof AbstractClientPlayerEntity)) return text;
        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) entity;

        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(player.getGameProfile());
        if (playerName == null || !LeatherApi.isLeatherUser(playerName)) return text;

        return TextCompat.prependBadge(text);
    }
}
