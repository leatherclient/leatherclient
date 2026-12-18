package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

public class ProfilePage {

    private final SocialDashboard dashboard;

    // render() computes this same value as it lays out "Discord Link" + the username line
    // (yOff 35 -> +15 = 50); kept as one constant so mouseClicked can't silently drift from it.
    private static final int TOGGLE_Y_OFFSET = 50;

    // Fixed instead of stacked after the Discord section, since that section's height varies
    // depending on link status - a fixed offset keeps this row's click math independent of that.
    private static final int MESSAGES_TOGGLE_Y_OFFSET = 100;

    public ProfilePage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void render(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        // Header
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Privacy & Profile", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);

        int yOff = 35;
        LeatherNetworkClient.ProfileData profile = net != null ? net.getProfile() : null;

        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Discord Link", x + 10, y + yOff, SocialDashboard.COLOR_DISCORD);
        yOff += 15;

        if (profile != null && profile.discordUsername != null) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, profile.discordUsername, x + 10, y + yOff, SocialDashboard.COLOR_TEXT_PRIMARY);
            
            // Toggle
            String label = profile.discordPublic ? "Visibility: Public" : "Visibility: Private";
            int toggleColor = profile.discordPublic ? SocialDashboard.COLOR_ONLINE : com.leatherclient.mod.gui.MenuTheme.DANGER;
            int toggleW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, label) + 16;
            int btnY = y + yOff - 4;
            
            boolean hovered = mouseX >= x + 120 && mouseX <= x + 120 + toggleW && mouseY >= btnY && mouseY <= btnY + 16;
            context.fill(x + 120, btnY, x + 120 + toggleW, btnY + 16, hovered ? SocialDashboard.COLOR_BUTTON_HOVER : SocialDashboard.COLOR_BUTTON_BG);
            SocialDashboard.drawOutline(context, x + 120, btnY, toggleW, 16, toggleColor);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, label, x + 128, btnY + 4, toggleColor);
            
            yOff += 30;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "If public, a 'Chat on Discord' banner", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_MUTED);
            yOff += 12;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "appears in your DMs with friends.", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_MUTED);
            
        } else {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Not linked. Link in the Leather Launcher.", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_MUTED);
        }

        context.fill(x + 10, y + MESSAGES_TOGGLE_Y_OFFSET - 10, x + width - 10, y + MESSAGES_TOGGLE_Y_OFFSET - 9, SocialDashboard.COLOR_BORDER);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Direct Messages", x + 10, y + MESSAGES_TOGGLE_Y_OFFSET, SocialDashboard.COLOR_TEXT_SECONDARY);

        if (profile != null) {
            String msgLabel = profile.friendsOnlyMessages ? "Friends Only" : "Everyone";
            int msgColor = profile.friendsOnlyMessages ? SocialDashboard.COLOR_ONLINE : SocialDashboard.COLOR_TEXT_PRIMARY;
            int msgToggleW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, msgLabel) + 16;
            int msgBtnY = y + MESSAGES_TOGGLE_Y_OFFSET + 12;

            boolean msgHovered = mouseX >= x + 10 && mouseX <= x + 10 + msgToggleW && mouseY >= msgBtnY && mouseY <= msgBtnY + 16;
            context.fill(x + 10, msgBtnY, x + 10 + msgToggleW, msgBtnY + 16, msgHovered ? SocialDashboard.COLOR_BUTTON_HOVER : SocialDashboard.COLOR_BUTTON_BG);
            SocialDashboard.drawOutline(context, x + 10, msgBtnY, msgToggleW, 16, msgColor);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, msgLabel, x + 18, msgBtnY + 4, msgColor);
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return false;
        
        LeatherNetworkClient.ProfileData profile = net.getProfile();
        if (profile == null) return false;

        MinecraftClient client = MinecraftClient.getInstance();

        if (profile.discordUsername != null) {
            int btnY = y + TOGGLE_Y_OFFSET - 4;
            String label = profile.discordPublic ? "Visibility: Public" : "Visibility: Private";
            int toggleW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, label) + 16;

            if (mouseX >= x + 120 && mouseX <= x + 120 + toggleW && mouseY >= btnY && mouseY <= btnY + 16) {
                net.setDiscordPublic(!profile.discordPublic);
                profile.discordPublic = !profile.discordPublic;
                return true;
            }
        }

        String msgLabel = profile.friendsOnlyMessages ? "Friends Only" : "Everyone";
        int msgToggleW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, msgLabel) + 16;
        int msgBtnY = y + MESSAGES_TOGGLE_Y_OFFSET + 12;
        if (mouseX >= x + 10 && mouseX <= x + 10 + msgToggleW && mouseY >= msgBtnY && mouseY <= msgBtnY + 16) {
            net.setFriendsOnlyMessages(!profile.friendsOnlyMessages);
            profile.friendsOnlyMessages = !profile.friendsOnlyMessages;
            return true;
        }

        return false;
    }
}
