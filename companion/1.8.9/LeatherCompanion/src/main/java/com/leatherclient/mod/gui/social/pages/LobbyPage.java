package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.network.LeatherNetworkClient.LeatherUserData;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import com.leatherclient.mod.network.AvatarManager;
import net.minecraft.text.Text;

import java.util.List;

public class LobbyPage {

    private final SocialDashboard dashboard;
    private long lastRefresh = 0;

    public LobbyPage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void render(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        if (net != null && System.currentTimeMillis() - lastRefresh > 5000) {
            net.requestUsers();
            lastRefresh = System.currentTimeMillis();
        }

        // Header
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Server Lobby", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);

        List<LeatherUserData> users = net != null ? net.getLeatherUsers() : java.util.Collections.emptyList();
        
        if (users.isEmpty()) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "No other Leather users in server", x + 10, y + 35, SocialDashboard.COLOR_TEXT_MUTED);
            return;
        }

        int yOff = 30;
        for (LeatherUserData u : users) {
            int rowY = y + yOff;
            int rowH = 24;

            boolean hovered = mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= rowY && mouseY <= rowY + rowH;
            if (hovered) {
                context.fill(x + 10, rowY, x + width - 10, rowY + rowH, SocialDashboard.COLOR_BUTTON_HOVER);
            }

            int textXOffset = 15;

            Identifier avatar = AvatarManager.getMinecraftAvatar(u.name);

            if (avatar != null) {
                com.leatherclient.mod.util.TextureUtil.drawTexture(context, avatar, x + 15, rowY + 4, 0, 0, 16, 16, 16, 16);
                textXOffset += 20;
            }

            String displayName = "cracked".equals(u.accountType) ? "§l[O]§r " + u.name : u.name;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, displayName, x + textXOffset, rowY + 8, SocialDashboard.COLOR_TEXT_PRIMARY);

            if (hovered && "cracked".equals(u.accountType)) {
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Offline account", x + textXOffset, rowY + 18, SocialDashboard.COLOR_TEXT_MUTED);
            }

            if (!u.isFriend) {
                SocialDashboard.drawButton(context, "+ Add", x + width - 90, rowY + 3, 40, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
                SocialDashboard.drawButton(context, "Msg", x + width - 45, rowY + 3, 35, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
            } else {
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "\u2713 Friend", x + width - 55, rowY + 8, SocialDashboard.COLOR_ONLINE);
            }

            yOff += rowH + 2;
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return false;

        List<LeatherUserData> users = net.getLeatherUsers();
        int yOff = 30;
        
        for (LeatherUserData u : users) {
            int rowY = y + yOff;

            if (!u.isFriend) {
                // Add
                if (mouseX >= x + width - 90 && mouseX <= x + width - 50 && mouseY >= rowY + 3 && mouseY <= rowY + 21) {
                    net.sendFriendRequest(u.identityKey, u.name);
                    u.isFriend = true;
                    return true;
                }
                // Msg
                if (mouseX >= x + width - 45 && mouseX <= x + width - 10 && mouseY >= rowY + 3 && mouseY <= rowY + 21) {
                    dashboard.openMessagesFor(u.identityKey, u.name, u.accountType, u.discordPublic, u.discordName);
                    return true;
                }
            }
            yOff += 26;
        }

        return false;
    }
}
