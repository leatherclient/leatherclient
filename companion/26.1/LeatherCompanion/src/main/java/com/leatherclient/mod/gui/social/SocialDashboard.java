package com.leatherclient.mod.gui.social;

import com.leatherclient.mod.gui.social.pages.FriendsPage;
import com.leatherclient.mod.gui.social.pages.LobbyPage;
import com.leatherclient.mod.gui.social.pages.MessagesPage;
import com.leatherclient.mod.gui.social.pages.PartyPage;
import com.leatherclient.mod.gui.social.pages.ProfilePage;
import com.leatherclient.mod.gui.social.pages.CosmeticsPage;
import com.leatherclient.mod.network.LeatherNetworkClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

public class SocialDashboard {

    // Palette: follows the launcher theme (MenuTheme), like the rest of the menu.
    public static final int COLOR_BG = com.leatherclient.mod.gui.MenuTheme.PANEL;
    public static final int COLOR_SIDEBAR = com.leatherclient.mod.gui.MenuTheme.CARD;
    public static final int COLOR_ACCENT = com.leatherclient.mod.gui.MenuTheme.ACCENT;
    public static final int COLOR_TEXT_PRIMARY = com.leatherclient.mod.gui.MenuTheme.TEXT;
    public static final int COLOR_TEXT_SECONDARY = com.leatherclient.mod.gui.MenuTheme.TEXT2;
    public static final int COLOR_TEXT_MUTED = com.leatherclient.mod.gui.MenuTheme.MUTED;
    public static final int COLOR_BORDER = com.leatherclient.mod.gui.MenuTheme.DIVIDER;
    public static final int COLOR_BUTTON_BG = com.leatherclient.mod.gui.MenuTheme.CONTROL;
    public static final int COLOR_BUTTON_HOVER = com.leatherclient.mod.gui.MenuTheme.CONTROL_HOVER;
    public static final int COLOR_DISCORD = 0xFF5865F2;
    public static final int COLOR_ONLINE = com.leatherclient.mod.gui.MenuTheme.ONLINE;
    public static final int COLOR_OFFLINE = com.leatherclient.mod.gui.MenuTheme.DISABLED;

    private static SocialDashboard instance;

    // Layout dimensions
    private int x, y, width, height;
    private int sidebarWidth = 110;

    // Active Tab (0=Friends, 1=Messages, 2=Lobby, 3=Profile, 4=Party)
    private int activeTab = 0;

    // Pages
    private FriendsPage friendsPage;
    private MessagesPage messagesPage;
    private LobbyPage lobbyPage;
    private ProfilePage profilePage;
    private PartyPage partyPage;
    private CosmeticsPage cosmeticsPage;

    private SocialDashboard() {
        this.friendsPage = new FriendsPage(this);
        this.messagesPage = new MessagesPage(this);
        this.lobbyPage = new LobbyPage(this);
        this.profilePage = new ProfilePage(this);
        this.partyPage = new PartyPage(this);
        this.cosmeticsPage = new CosmeticsPage(this);
    }

    public static SocialDashboard getInstance() {
        if (instance == null) {
            instance = new SocialDashboard();
        }
        return instance;
    }

    // Now rendered inside the same fixed-size panel as the Mods tab (LeatherMenuScreen's
    // getPanelBounds()) instead of taking over the whole window, so switching tabs no longer
    // resizes the visible window.
    public void updatePosition(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public void render(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        // Main Background
        com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + width, y + height, COLOR_BG);
        
        // Sidebar Background
        com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + sidebarWidth, y + height, COLOR_SIDEBAR);

        // Border
        drawOutline(context, x, y, width, height, COLOR_BORDER);
        com.leatherclient.bridge.RenderCompat.fill(context, x + sidebarWidth, y, x + sidebarWidth + 1, y + height, COLOR_BORDER); // Divider

        // Top Accent Line
        com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + width, y + 2, COLOR_ACCENT);

        renderSidebar(context, mouseX, mouseY);

        // Render Active Page
        int contentX = x + sidebarWidth + 1;
        int contentY = y + 2;
        int contentW = width - sidebarWidth - 1;
        int contentH = height - 2;

        switch (activeTab) {
            case 0: friendsPage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
            case 1: messagesPage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
            case 2: lobbyPage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
            case 3: profilePage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
            case 4: partyPage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
            case 5: cosmeticsPage.render(context, mouseX, mouseY, contentX, contentY, contentW, contentH); break;
        }
    }

    private void renderSidebar(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        Minecraft client = Minecraft.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        int sx = x + 5;
        int sy = y + 15;
        int sw = sidebarWidth - 10;

        // Profile Summary
        String name = client.getUser() != null ? client.getUser().getName() : "Player";
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, name, sx + 5, sy, COLOR_TEXT_PRIMARY);
        boolean connected = net != null && net.isConnected();
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, connected ? "Connected" : "Offline", sx + 5, sy + 12, connected ? COLOR_ONLINE : COLOR_OFFLINE);

        sy += 30;
        context.fill(sx, sy, sx + sw, sy + 1, COLOR_BORDER); // Divider
        sy += 10;

        // Tabs
        String[] tabs = {"\u263B Friends", "\u2709 Messages", "\u2630 Server Lobby", "\u2699 Profile", "\u2694 Party", "\u2728 Cosmetics"};
        int unread = net != null ? net.getTotalUnread() : 0;

        for (int i = 0; i < tabs.length; i++) {
            int btnY = sy + (i * 25);
            boolean hovered = mouseX >= sx && mouseX <= sx + sw && mouseY >= btnY && mouseY <= btnY + 20;

            if (activeTab == i) {
                context.fill(sx, btnY, sx + sw, btnY + 20, COLOR_BUTTON_HOVER);
                context.fill(sx, btnY, sx + 2, btnY + 20, COLOR_ACCENT); // Left accent bar
            } else if (hovered) {
                context.fill(sx, btnY, sx + sw, btnY + 20, COLOR_BUTTON_BG);
            }

            int color = activeTab == i ? COLOR_TEXT_PRIMARY : COLOR_TEXT_SECONDARY;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, tabs[i], sx + 8, btnY + 6, color);

            // Unread DM badge on the Messages tab, visible even while collapsed on another tab.
            if (i == 1 && unread > 0) {
                String badge = unread > 9 ? "9+" : String.valueOf(unread);
                int badgeW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.font, badge) + 6;
                int badgeX = sx + sw - badgeW - 2;
                context.fill(badgeX, btnY + 4, badgeX + badgeW, btnY + 14, COLOR_ACCENT);
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, badge, badgeX + 3, btnY + 5, COLOR_TEXT_PRIMARY);
            }
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return false;

        // Check sidebar clicks
        int sx = x + 5;
        int sy = y + 55;
        int sw = sidebarWidth - 10;

        for (int i = 0; i < 6; i++) {
            int btnY = sy + (i * 25);
            if (mouseX >= sx && mouseX <= sx + sw && mouseY >= btnY && mouseY <= btnY + 20) {
                activeTab = i;
                return true;
            }
        }

        // Forward to active page
        int contentX = x + sidebarWidth + 1;
        int contentY = y + 2;
        int contentW = width - sidebarWidth - 1;
        int contentH = height - 2;

        if (mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= contentY && mouseY <= contentY + contentH) {
            switch (activeTab) {
                case 0: return friendsPage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
                case 1: return messagesPage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
                case 2: return lobbyPage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
                case 3: return profilePage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
                case 4: return partyPage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
                case 5: return cosmeticsPage.mouseClicked(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
            }
        }

        return false;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (activeTab == 0) return friendsPage.keyPressed(keyCode, scanCode, modifiers);
        if (activeTab == 1) return messagesPage.keyPressed(keyCode, scanCode, modifiers);
        if (activeTab == 4) return partyPage.keyPressed(keyCode, scanCode, modifiers);
        return false;
    }

    public boolean charTyped(char chr, int modifiers) {
        if (activeTab == 0) return friendsPage.charTyped(chr, modifiers);
        if (activeTab == 1) return messagesPage.charTyped(chr, modifiers);
        if (activeTab == 4) return partyPage.charTyped(chr, modifiers);
        return false;
    }

    public void openMessagesFor(String username, boolean discordPublic, String discordName) {
        this.activeTab = 1;
        this.messagesPage.openChat(username, discordPublic, discordName);
    }

    public void openMessagesFor(String identityKey, String displayName, String accountType, boolean discordPublic, String discordName) {
        this.activeTab = 1;
        this.messagesPage.openChat(identityKey, displayName, accountType, discordPublic, discordName);
    }

    public static void drawOutline(GuiGraphicsExtractor context, int rx, int ry, int rw, int rh, int color) {
        com.leatherclient.bridge.RenderCompat.fill(context, rx, ry, rx + rw, ry + 1, color);
        com.leatherclient.bridge.RenderCompat.fill(context, rx, ry + rh - 1, rx + rw, ry + rh, color);
        com.leatherclient.bridge.RenderCompat.fill(context, rx, ry, rx + 1, ry + rh, color);
        com.leatherclient.bridge.RenderCompat.fill(context, rx + rw - 1, ry, rx + rw, ry + rh, color);
    }

    public static boolean drawButton(GuiGraphicsExtractor context, String label, int bx, int by, int bw, int bh, int mouseX, int mouseY, int bgColor, int hoverColor, int textColor) {
        Minecraft client = Minecraft.getInstance();
        boolean hovered = mouseX >= bx && mouseX <= bx + bw && mouseY >= by && mouseY <= by + bh;
        com.leatherclient.bridge.RenderCompat.fill(context, bx, by, bx + bw, by + bh, hovered ? hoverColor : bgColor);
        int labelWidth = com.leatherclient.bridge.RenderCompat.getStringWidth(client.font, label);
        int labelX = bx + (bw - labelWidth) / 2;
        int labelY = by + (bh - 8) / 2;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, label, labelX, labelY, textColor);
        return hovered;
    }
}
