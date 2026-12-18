package com.leatherclient.mod.util;

import com.leatherclient.bridge.RenderCompat;
import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.network.LeatherNetworkClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

// The badge in front of a Leather user's name (chat, tab list, nametag). Which badge they have equipped comes from the
// network (badgeColor); it is one vector glyph (font/badge.ttf, so it stays sharp at any GUI scale) tinted with that
// colour. Anyone we have no data for gets the default.
public final class BadgeText {
    private BadgeText() {}

    public static final char GLYPH = '\uE000';
    private static final String[] RES_KEYS = {"h", "1", "2", "4"}; // matches font/badge/e_s<scale>_r<res>.json
    // The editor's fonts: one glyph per size and vertical offset, and spaces in quarter GUI units for sideways moves.
    private static final int GLYPH_BASE = 0xE100, Y_STEPS = 33, SPACE_BASE = 0xF000, SPACE_ZERO = 32;
    private static final int DEFAULT_COLOR = 0x141418;

    // Chat: drawn at the GUI scale, so use the font rasterized at exactly that scale (1:1 pixels).
    public static Component prepend(Component message, String playerName, boolean offline) {
        if (LeatherConfig.isBadgeCustom()) {
            return LeatherConfig.isBadgeInChat() ? custom(message, playerName, offline, guiFont()) : message;
        }
        return standard(message, playerName, offline, "badge_s" + guiScale());
    }

    public static Component prependTab(Component message, String playerName, boolean offline) {
        if (LeatherConfig.isBadgeCustom()) {
            return LeatherConfig.isBadgeInTab() ? custom(message, playerName, offline, guiFont()) : message;
        }
        return standard(message, playerName, offline, "badge_s" + guiScale());
    }

    // Nametags: drawn in the world at any distance, so use one large raster.
    public static Component prependWorld(Component message, String playerName, boolean offline) {
        if (LeatherConfig.isBadgeCustom()) {
            return LeatherConfig.isBadgeOnNametags() ? custom(message, playerName, offline, "badge/e_s8_r1") : message;
        }
        return standard(message, playerName, offline, "badge_dynamic");
    }

    // The badge editor's preview: always the custom badge, whatever the show-in settings say.
    public static Component preview(Component message, String playerName) {
        return custom(message, playerName, false, guiFont());
    }

    private static int guiScale() {
        return Math.max(1, Math.min(8, Math.round(GuiScale.guiScale())));
    }

    private static String guiFont() {
        return "badge/e_s" + guiScale() + "_r" + RES_KEYS[LeatherConfig.getBadgeRes()];
    }

    private static Component standard(Component message, String playerName, boolean offline, String font) {
        return assemble(String.valueOf(GLYPH), Component.literal(" "), message, playerName, offline, font);
    }

    // Marker, sideways shift, the glyph for this size and height, then whatever undoes the shift and leaves the gap.
    private static Component custom(Component message, String playerName, boolean offline, String font) {
        int x = LeatherConfig.getBadgeX();
        char glyph = (char) (GLYPH_BASE + (LeatherConfig.getBadgeSize() - 40) / 5 * Y_STEPS + LeatherConfig.getBadgeY() + 16);
        String run = "" + GLYPH + space(x) + glyph + space(LeatherConfig.getBadgeGap() - x);
        return assemble(run, Component.empty(), message, playerName, offline, font);
    }

    private static char space(int quarters) {
        return (char) (SPACE_BASE + SPACE_ZERO + quarters);
    }

    private static Component assemble(String run, Component spacer, Component message, String playerName, boolean offline, String font) {
        MutableComponent badge = withFont(Component.literal(run), playerName, font);
        badge = TextCompat.withShadowColor(badge, 0);
        MutableComponent out = Component.empty();
        if (offline) out.append(TextCompat.styled("O", net.minecraft.ChatFormatting.WHITE, true));
        return out.append(badge).append(spacer).append(message);
    }

    private static MutableComponent withFont(MutableComponent glyph, String playerName, String font) {
        String colour = null;
        try {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null && playerName != null) {
                // Our own badge lives on our profile; everyone else's comes from the network user list.
                Minecraft mc = Minecraft.getInstance();
                boolean self = mc.getUser() != null && playerName.equalsIgnoreCase(mc.getUser().getName());
                if (self && net.getProfile() != null) colour = net.getProfile().badgeColor;
                if (colour == null) {
                    LeatherNetworkClient.LeatherUserData data = net.getUserData(playerName);
                    if (data != null) colour = data.badgeColor;
                }
            }
        } catch (Throwable ignored) {}

        final int rgb = parse(colour);
        MutableComponent styled = TextCompat.withFont(glyph, RenderCompat.textureIdentifier("leathercompanion", font));
        return styled.withStyle(s -> s.withColor(TextColor.fromRgb(rgb)));
    }

    private static int parse(String hex) {
        if (hex == null) return DEFAULT_COLOR;
        try {
            String h = hex.startsWith("#") ? hex.substring(1) : hex;
            return h.length() == 6 ? Integer.parseInt(h, 16) : DEFAULT_COLOR;
        } catch (NumberFormatException e) {
            return DEFAULT_COLOR;
        }
    }
}
