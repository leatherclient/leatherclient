package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.network.LeatherNetworkClient.FriendData;
import com.leatherclient.mod.network.LeatherNetworkClient.InboxEntry;
import com.leatherclient.mod.network.LeatherNetworkClient.MessageData;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import java.util.List;

public class MessagesPage {

    private final SocialDashboard dashboard;
    private String chattingWith = null;
    private String chattingWithDisplay = null;
    private boolean theirDiscordPublic = false;
    private String theirDiscordName = null;
    private String inputBuffer = "";
    private long lastInboxRefresh = 0;

    public MessagesPage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void openChat(String name, boolean discordPublic, String discordName) {
        openChat(name, name, "msa", discordPublic, discordName);
    }

    public void openChat(String identityKey, String displayName, String accountType, boolean discordPublic, String discordName) {
        this.chattingWith = identityKey;
        this.chattingWithDisplay = "cracked".equals(accountType) ? "§l[O]§r " + displayName : displayName;
        this.theirDiscordPublic = discordPublic;
        this.theirDiscordName = discordName;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net != null) {
            net.requestMessages(identityKey);
            net.markRead(identityKey);
        }
    }

    public void closeChat() {
        this.chattingWith = null;
        this.chattingWithDisplay = null;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net != null) net.closeMessages();
    }

    public void render(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        if (chattingWith == null) {
            renderInbox(context, mouseX, mouseY, x, y, width, height, net);
            return;
        }

        // Header
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "< Inbox", x + 10, y + 10, SocialDashboard.COLOR_TEXT_SECONDARY);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Chatting with: " + chattingWithDisplay, x + 55, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        if (theirDiscordPublic && theirDiscordName != null) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Discord: " + theirDiscordName, x + 10, y + 22, SocialDashboard.COLOR_DISCORD);
            context.fill(x + 10, y + 34, x + width - 10, y + 35, SocialDashboard.COLOR_BORDER);
        } else {
            context.fill(x + 10, y + 24, x + width - 10, y + 25, SocialDashboard.COLOR_BORDER);
        }

        int yOff = (theirDiscordPublic && theirDiscordName != null) ? 40 : 30;
        int maxMsgY = y + height - 35; // Leave room for input

        String myName = net != null ? net.getMcName() : "";
        List<MessageData> msgs = net != null ? net.getCurrentMessages() : java.util.Collections.emptyList();

        // Calculate total height to scroll to bottom (simplified, we just draw from bottom up)
        int drawY = maxMsgY - 14;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            MessageData m = msgs.get(i);
            if (drawY < yOff) break;

            LeatherNetworkClient meNet = LeatherNetworkClient.getInstance();
            boolean isMe = meNet != null ? meNet.isOwnKey(m.sender) : m.sender.equals(myName);
            int textW = Math.min(com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, m.content), width - 40);
            int bubbleW = textW + 10;
            int bubbleH = 14;
            int bubbleX = isMe ? x + width - bubbleW - 10 : x + 10;
            int bubbleBg = isMe ? SocialDashboard.COLOR_ACCENT : SocialDashboard.COLOR_BUTTON_BG;

            context.fill(bubbleX, drawY, bubbleX + bubbleW, drawY + bubbleH, bubbleBg);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, m.content, bubbleX + 5, drawY + 3, SocialDashboard.COLOR_TEXT_PRIMARY);
            drawY -= (bubbleH + 5);
        }

        // Input Box
        int inputY = y + height - 25;
        context.fill(x + 10, inputY, x + width - 10, inputY + 18, SocialDashboard.COLOR_BUTTON_BG);
        SocialDashboard.drawOutline(context, x + 10, inputY, width - 20, 18, SocialDashboard.COLOR_BORDER);

        String display = inputBuffer.isEmpty() ? "Type a message..." : inputBuffer + "_";
        int displayColor = inputBuffer.isEmpty() ? SocialDashboard.COLOR_TEXT_MUTED : SocialDashboard.COLOR_TEXT_PRIMARY;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, display, x + 14, inputY + 5, displayColor);
    }

    private static final int INBOX_ROW_H = 24;

    private void renderInbox(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height, LeatherNetworkClient net) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (net != null && System.currentTimeMillis() - lastInboxRefresh > 5000) {
            net.requestInbox();
            lastInboxRefresh = System.currentTimeMillis();
        }
        List<InboxEntry> inbox = net != null ? net.getInbox() : java.util.Collections.emptyList();

        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Inbox", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);

        if (inbox.isEmpty()) {
            String msg = "No messages yet. Say hi from the Friends tab!";
            int msgW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, msg);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, msg, x + (width - msgW) / 2, y + height / 2, SocialDashboard.COLOR_TEXT_MUTED);
            return;
        }

        int rowY = y + 30;
        for (InboxEntry entry : inbox) {
            boolean hovered = mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= rowY && mouseY <= rowY + INBOX_ROW_H - 2;
            if (hovered) context.fill(x + 10, rowY, x + width - 10, rowY + INBOX_ROW_H - 2, SocialDashboard.COLOR_BUTTON_BG);

            int nameColor = entry.unreadCount > 0 ? SocialDashboard.COLOR_TEXT_PRIMARY : SocialDashboard.COLOR_TEXT_SECONDARY;
            LeatherNetworkClient nameNet = LeatherNetworkClient.getInstance();
            String name = entry.displayName != null ? entry.displayName : (nameNet != null ? nameNet.displayNameForKey(entry.sender) : entry.sender);
            if ("cracked".equals(entry.accountType)) name = "§l[O]§r " + name;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, name, x + 15, rowY + 3, nameColor);

            String snippet = entry.lastMessage != null ? entry.lastMessage : "";
            int maxSnippetW = width - 30 - (entry.unreadCount > 0 ? 20 : 0);
            if (com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, snippet) > maxSnippetW) {
                snippet = client.textRenderer.trimToWidth(snippet, maxSnippetW - com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, "...")) + "...";
            }
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, snippet, x + 15, rowY + 13, SocialDashboard.COLOR_TEXT_MUTED);

            if (entry.unreadCount > 0) {
                String badge = entry.unreadCount > 9 ? "9+" : String.valueOf(entry.unreadCount);
                int badgeW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, badge) + 8;
                int badgeX = x + width - 10 - badgeW;
                context.fill(badgeX, rowY + 4, badgeX + badgeW, rowY + 14, SocialDashboard.COLOR_ACCENT);
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, badge, badgeX + 4, rowY + 5, SocialDashboard.COLOR_TEXT_PRIMARY);
            }

            rowY += INBOX_ROW_H;
        }
    }

    private void openFromInbox(InboxEntry entry) {
        String sender = entry.identityKey != null ? entry.identityKey : entry.sender;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        boolean discordPublic = false;
        String discordName = null;
        if (net != null) {
            for (FriendData f : net.getFriends()) {
                if ((f.identityKey != null && f.identityKey.equalsIgnoreCase(sender)) || f.name.equalsIgnoreCase(sender)) {
                    discordPublic = f.discordPublic;
                    discordName = f.discordName;
                    break;
                }
            }
        }
        if (net != null) {
            for (FriendData f : net.getFriends()) {
                if (f.identityKey != null && f.identityKey.equalsIgnoreCase(sender)) {
                    dashboard.openMessagesFor(sender, f.name, f.accountType, discordPublic, discordName);
                    return;
                }
            }
        }
        dashboard.openMessagesFor(sender,
            entry.displayName != null ? entry.displayName : sender,
            entry.accountType != null ? entry.accountType : "msa",
            discordPublic, discordName);
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;
        MinecraftClient client = MinecraftClient.getInstance();

        if (chattingWith == null) {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            List<InboxEntry> inbox = net != null ? net.getInbox() : java.util.Collections.emptyList();
            int rowY = y + 30;
            for (InboxEntry entry : inbox) {
                if (mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= rowY && mouseY <= rowY + INBOX_ROW_H - 2) {
                    openFromInbox(entry);
                    return true;
                }
                rowY += INBOX_ROW_H;
            }
            return false;
        }

        // "< Inbox" back link
        int backW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, "< Inbox") + 10;
        if (mouseX >= x + 10 && mouseX <= x + 10 + backW && mouseY >= y + 8 && mouseY <= y + 18) {
            closeChat();
            return true;
        }

        return false;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (chattingWith == null) return false;

        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && !inputBuffer.isEmpty()) {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null) {
                net.sendMessage(chattingWith, inputBuffer);
                MessageData m = new MessageData();
                m.sender = net.getMcName();
                m.receiver = chattingWith;
                m.content = inputBuffer;
                m.timestamp = System.currentTimeMillis();
                net.getCurrentMessages().add(m);
            }
            inputBuffer = "";
            return true;
        } else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE && !inputBuffer.isEmpty()) {
            inputBuffer = inputBuffer.substring(0, inputBuffer.length() - 1);
            return true;
        }
        return false;
    }

    public boolean charTyped(char chr, int modifiers) {
        if (chattingWith == null) return false;
        if (chr >= 32 && chr != 127) {
            inputBuffer += chr;
            return true;
        }
        return false;
    }
}
