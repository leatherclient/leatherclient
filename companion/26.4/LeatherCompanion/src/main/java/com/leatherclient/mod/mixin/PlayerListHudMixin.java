package com.leatherclient.mod.mixin;

import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Same badge icon as the nametag (see EntityRendererMixin), applied to each Leather user's row
// in the tab list. Mod-exclusive - only players running the Companion Mod see this on anyone.
//
// The badge PNG is registered as a bitmap font glyph (assets/leathercompanion/font/badge.json,
// mapped to the private-use codepoint U+E000) - same technique Lunar Client and most cosmetic-
// badge mods use for tab-list/chat icons. Style.withFont goes through TextCompat since it
// crashed with NoSuchMethodError on 1.21.11 directly.
// A backslash-u escape is used instead of a raw literal char since this project doesn't declare
// UTF-8 source encoding, and backslash-u escapes are decoded by javac before encoding-dependent
// parsing runs, so it's the portable way to write this codepoint into a .java file.
@Mixin(PlayerTabOverlay.class)
public class PlayerListHudMixin {

    private static final Identifier BADGE_FONT = com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "badge");
    private static final String BADGE_CHAR = "\uE000";

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherBadge(PlayerInfo entry, CallbackInfoReturnable<Component> cir) {
        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(entry.getProfile());
        if (playerName == null || !LeatherApi.isLeatherUser(playerName)) return;

        // Three siblings under an empty root - see EntityRendererMixin for why the space also
        // needs to be its own plain sibling, not bundled into the badge-font literal.
        if (cir.getReturnValue() != null) {
            cir.setReturnValue(com.leatherclient.mod.util.BadgeText.prependTab(cir.getReturnValue(), playerName, false));
        }
    }

    // Style.withShadowColor(0) above is a silent no-op on versions where Style has no
    // per-component shadow at all (confirmed absent on 1.21.1 by decompiling the real
    // Style.class) - PlayerListHud.render() draws each row via DrawContext.drawTextWithShadow,
    // which hardcodes shadow=true internally with no way to disable it.
    //
    // Same fix EntityRenderer already uses for the in-world nametag on this exact version:
    // decompiling EntityRenderer.renderLabelIfPresent shows it calls TextRenderer.draw(...)
    // directly with shadow=false unconditionally, relying on its own translucent background box
    // for readability instead of a per-glyph shadow - not fighting Style at all. The tab list
    // draws that same kind of semi-transparent background fill behind each row already, so the
    // identical technique applies directly: redirect the row's draw call to the same method
    // without a shadow, full stop, instead of drawing shadowed then patching over it.
    //
    // require = 0: if this exact overload doesn't exist under this name on some other version
    // (DrawContext's API has already shifted once this session - see RenderCompat), skip applying
    // this redirect silently rather than failing mixin application / crashing at load time.
    private static boolean loggedRedirect = false;

    @Redirect(method = "extractRenderState", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
    private void redirectRowShadow(GuiGraphicsExtractor context, Font textRenderer, Component text, int x, int y, int color, boolean shadow) {
        if (!loggedRedirect) {
            loggedRedirect = true;
            System.out.println("[LeatherCompanion] PlayerListHudMixin.redirectRowShadow firing (supportsShadowColor=" + TextCompat.supportsShadowColor() + ")");
        }
        boolean useShadow = TextCompat.supportsShadowColor();
        com.leatherclient.bridge.RenderCompat.drawText(context, textRenderer, text, x, y, color, useShadow);
    }
}
