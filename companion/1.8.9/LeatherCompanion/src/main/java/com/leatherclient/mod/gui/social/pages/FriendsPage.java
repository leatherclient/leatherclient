package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.network.LeatherNetworkClient.FriendData;
import com.leatherclient.mod.network.LeatherNetworkClient.AccountChoice;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import com.leatherclient.mod.network.AvatarManager;
import net.minecraft.text.Text;

import java.util.List;

public class FriendsPage {

    private final SocialDashboard dashboard;
    private long lastRefresh = 0;
    private String inputBuffer = "";
    private List<AccountChoice> accountChoices = java.util.Collections.emptyList();
    private String addStatus = "";

    public FriendsPage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void render(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        if (net != null && System.currentTimeMillis() - lastRefresh > 5000) {
            net.requestFriends();
            lastRefresh = System.currentTimeMillis();
        }

        // Header
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Friends", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);

        // Add Friend Input
        int inputY = y + 30;
        context.fill(x + 10, inputY, x + width - 70, inputY + 18, SocialDashboard.COLOR_BUTTON_BG);
        SocialDashboard.drawOutline(context, x + 10, inputY, width - 80, 18, SocialDashboard.COLOR_BORDER);
        
        String display = inputBuffer.isEmpty() ? "Add by username..." : inputBuffer + "_";
        int displayColor = inputBuffer.isEmpty() ? SocialDashboard.COLOR_TEXT_MUTED : SocialDashboard.COLOR_TEXT_PRIMARY;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, display, x + 14, inputY + 5, displayColor);

        // Add Button
        SocialDashboard.drawButton(context, "Add", x + width - 65, inputY, 55, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);

        // Friends List
        int yOff = 55;
        List<FriendData> friends = net != null ? net.getFriends() : java.util.Collections.emptyList();

        // Online friends
        long onlineCount = friends.stream().filter(f -> f.online && f.status == 1).count();
        if (onlineCount > 0) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "ONLINE (" + onlineCount + ")", x + 10, y + yOff, SocialDashboard.COLOR_ONLINE);
            yOff += 12;
            for (FriendData f : friends) {
                if (!f.online || f.status != 1) continue;
                yOff = renderRow(context, f, true, x, y, width, yOff, mouseX, mouseY);
            }
            yOff += 10;
        }

        // Offline friends
        long offlineCount = friends.stream().filter(f -> !f.online && f.status == 1).count();
        if (offlineCount > 0) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "OFFLINE (" + offlineCount + ")", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_MUTED);
            yOff += 12;
            for (FriendData f : friends) {
                if (f.online || f.status != 1) continue;
                yOff = renderRow(context, f, false, x, y, width, yOff, mouseX, mouseY);
            }
            yOff += 10;
        }

        // Pending
        long pendingCount = friends.stream().filter(f -> f.status == 0).count();
        if (pendingCount > 0) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "PENDING (" + pendingCount + ")", x + 10, y + yOff, 0xFFFF9500);
            yOff += 12;
            for (FriendData f : friends) {
                if (f.status != 0) continue;
                yOff = renderRow(context, f, false, x, y, width, yOff, mouseX, mouseY);
            }
        }


        if (!accountChoices.isEmpty()) {
            renderAccountChooser(context, mouseX, mouseY, x, y, width);
        } else if (!addStatus.isEmpty()) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, addStatus, x + 10, y + 52, SocialDashboard.COLOR_TEXT_MUTED);
        }
    }

    private void renderAccountChooser(DrawContext context, int mouseX, int mouseY, int x, int y, int width) {
        MinecraftClient client = MinecraftClient.getInstance();
        int boxX = x + 20;
        int boxY = y + 58;
        int boxW = width - 40;
        int boxH = 72 + accountChoices.size() * 24;
        context.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0xFF101014);
        SocialDashboard.drawOutline(context, boxX, boxY, boxW, boxH, SocialDashboard.COLOR_BORDER);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "There are two accounts with this name.", boxX + 10, boxY + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Please select which account to add:", boxX + 10, boxY + 22, SocialDashboard.COLOR_TEXT_MUTED);

        for (int i = 0; i < accountChoices.size(); i++) {
            AccountChoice choice = accountChoices.get(i);
            int rowY = boxY + 42 + i * 24;
            boolean hovered = mouseX >= boxX + 8 && mouseX <= boxX + boxW - 8 && mouseY >= rowY && mouseY <= rowY + 20;
            context.fill(boxX + 8, rowY, boxX + boxW - 8, rowY + 20, hovered ? SocialDashboard.COLOR_BUTTON_HOVER : SocialDashboard.COLOR_BUTTON_BG);
            boolean offline = "cracked".equals(choice.accountType);
            String label = offline ? "§l[O]§r " + choice.name : choice.name;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, label, boxX + 14, rowY + 6, SocialDashboard.COLOR_TEXT_PRIMARY);
            if (hovered && offline) {
                int tipW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, "Offline account") + 10;
                context.fill(mouseX + 8, mouseY + 8, mouseX + 8 + tipW, mouseY + 24, 0xEE08080A);
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Offline account", mouseX + 13, mouseY + 12, SocialDashboard.COLOR_TEXT_PRIMARY);
            }
        }
    }

    private int renderRow(DrawContext context, FriendData f, boolean online, int x, int y, int width, int yOff, int mouseX, int mouseY) {
        MinecraftClient client = MinecraftClient.getInstance();
        int rowY = y + yOff;
        int rowH = 22;

        boolean hovered = mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= rowY && mouseY <= rowY + rowH;
        if (hovered) {
            context.fill(x + 10, rowY, x + width - 10, rowY + rowH, SocialDashboard.COLOR_BUTTON_HOVER);
        }

        int dotColor = online ? SocialDashboard.COLOR_ONLINE : SocialDashboard.COLOR_OFFLINE;
        context.fill(x + 15, rowY + 9, x + 19, rowY + 13, dotColor);

        int textXOffset = 25;

        Identifier avatar = AvatarManager.getMinecraftAvatar(f.name);

        if (avatar != null) {
            com.leatherclient.mod.util.TextureUtil.drawTexture(context, avatar, x + 25, rowY + 3, 0, 0, 16, 16, 16, 16);
            textXOffset += 20; // Shift text to the right
        }

        String displayName = "cracked".equals(f.accountType) ? "§l[O]§r " + f.name : f.name;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, displayName, x + textXOffset, rowY + 4, online ? SocialDashboard.COLOR_TEXT_PRIMARY : SocialDashboard.COLOR_TEXT_MUTED);

        if (f.discordPublic && f.discordName != null) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, f.discordName, x + textXOffset + com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, displayName) + 8, rowY + 4, SocialDashboard.COLOR_DISCORD);
        }

        if (f.status == 0) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "(Accepting later...)", x + width - 110, rowY + 4, SocialDashboard.COLOR_TEXT_MUTED);
        } else {
            // Msg button logic could go here, but clicking row handles it
        }

        return yOff + rowH + 2;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;

        if (!accountChoices.isEmpty()) {
            int boxX = x + 20;
            int boxY = y + 58;
            int boxW = width - 40;
            for (int i = 0; i < accountChoices.size(); i++) {
                int rowY = boxY + 42 + i * 24;
                if (mouseX >= boxX + 8 && mouseX <= boxX + boxW - 8 && mouseY >= rowY && mouseY <= rowY + 20) {
                    LeatherNetworkClient net = LeatherNetworkClient.getInstance();
                    if (net != null) net.sendFriendRequest(accountChoices.get(i));
                    accountChoices = java.util.Collections.emptyList();
                    return true;
                }
            }
            return true;
        }

        // Add Button
        int inputY = y + 30;
        if (mouseX >= x + width - 65 && mouseX <= x + width - 10 && mouseY >= inputY && mouseY <= inputY + 18) {
            if (!inputBuffer.isEmpty()) {
                LeatherNetworkClient net = LeatherNetworkClient.getInstance();
                if (net != null) {
                    submitFriendName(net);
                }
            }
            return true;
        }

        // Friends List clicking
        int yOff = 55;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return false;

        List<FriendData> friends = net.getFriends();

        long onlineCount = friends.stream().filter(f -> f.online && f.status == 1).count();
        if (onlineCount > 0) {
            yOff += 12;
            for (FriendData f : friends) {
                if (!f.online || f.status != 1) continue;
                if (mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= y + yOff && mouseY <= y + yOff + 22) {
                    dashboard.openMessagesFor(f.identityKey, f.name, f.accountType, f.discordPublic, f.discordName);
                    return true;
                }
                yOff += 24;
            }
            yOff += 10;
        }

        long offlineCount = friends.stream().filter(f -> !f.online && f.status == 1).count();
        if (offlineCount > 0) {
            yOff += 12;
            for (FriendData f : friends) {
                if (f.online || f.status != 1) continue;
                if (mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= y + yOff && mouseY <= y + yOff + 22) {
                    dashboard.openMessagesFor(f.identityKey, f.name, f.accountType, f.discordPublic, f.discordName);
                    return true;
                }
                yOff += 24;
            }
            yOff += 10;
        }

        long pendingCount = friends.stream().filter(f -> f.status == 0).count();
        if (pendingCount > 0) {
            yOff += 12;
            for (FriendData f : friends) {
                if (f.status != 0) continue;
                if (mouseX >= x + 10 && mouseX <= x + width - 10 && mouseY >= y + yOff && mouseY <= y + yOff + 22) {
                    // Accept friend request
                    net.acceptFriendRequest(f.identityKey);
                    f.status = 1;
                    return true;
                }
                yOff += 24;
            }
        }

        return false;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE && !inputBuffer.isEmpty()) {
            inputBuffer = inputBuffer.substring(0, inputBuffer.length() - 1);
            return true;
        } else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && !inputBuffer.isEmpty()) {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null) {
                submitFriendName(net);
            }
            return true;
        } else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && !accountChoices.isEmpty()) {
            accountChoices = java.util.Collections.emptyList();
            return true;
        }
        return false;
    }

    public boolean charTyped(char chr, int modifiers) {
        if (accountChoices.isEmpty() && chr >= 32 && chr != 127 && inputBuffer.length() < 16) {
            inputBuffer += chr;
            return true;
        }
        return false;
    }

    private void submitFriendName(LeatherNetworkClient net) {
        String name = inputBuffer.trim();
        if (name.isEmpty()) return;
        inputBuffer = "";
        addStatus = "Looking up " + name + "...";
        net.resolveFriendTargets(name, choices -> {
            addStatus = "";
            if (choices.isEmpty()) {
                addStatus = "No Leather Network account found for " + name + ".";
            } else if (choices.size() == 1) {
                net.sendFriendRequest(choices.get(0));
            } else {
                accountChoices = choices;
            }
        });
    }
}
