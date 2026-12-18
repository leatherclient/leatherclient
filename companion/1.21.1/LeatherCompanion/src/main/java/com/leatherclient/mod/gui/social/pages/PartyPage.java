package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.network.LeatherNetworkClient.PartyData;
import com.leatherclient.mod.network.LeatherNetworkClient.PartyInviteData;
import com.leatherclient.mod.network.LeatherNetworkClient.PartyMemberData;
import com.leatherclient.mod.network.LeatherNetworkClient.FriendData;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import com.leatherclient.mod.network.AvatarManager;

import java.util.List;

public class PartyPage {

    private final SocialDashboard dashboard;
    private long lastRefresh = 0;
    private String inputBuffer = "";

    public PartyPage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void render(DrawContext context, int mouseX, int mouseY, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        if (net != null && System.currentTimeMillis() - lastRefresh > 5000) {
            net.requestAllData();
            lastRefresh = System.currentTimeMillis();
        }

        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Party", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);

        PartyData party = net != null ? net.getParty() : null;
        boolean inParty = party != null && party.partyId != null;
        boolean canInvite = net != null && (!inParty || party.isLeader);
        int yOff = 30;

        // Mirrors "/leather party chat" - only useful once you're actually in a party.
        if (inParty && net != null) {
            boolean chatOn = net.isPartyChatMode();
            String label = chatOn ? "Party Chat: ON" : "Party Chat: OFF";
            SocialDashboard.drawButton(context, label, x + width - 100, y + 8, 90, 16, mouseX, mouseY,
                chatOn ? com.leatherclient.mod.gui.MenuTheme.mix(com.leatherclient.mod.gui.MenuTheme.CARD, com.leatherclient.mod.gui.MenuTheme.ONLINE, 0.3f) : SocialDashboard.COLOR_BUTTON_BG, chatOn ? com.leatherclient.mod.gui.MenuTheme.mix(com.leatherclient.mod.gui.MenuTheme.CARD, com.leatherclient.mod.gui.MenuTheme.ONLINE, 0.45f) : SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
        }

        // Invite box - only the leader (or someone with no party yet, who becomes leader) can invite
        if (canInvite) {
            int inputY = y + yOff;
            context.fill(x + 10, inputY, x + width - 70, inputY + 18, SocialDashboard.COLOR_BUTTON_BG);
            SocialDashboard.drawOutline(context, x + 10, inputY, width - 80, 18, SocialDashboard.COLOR_BORDER);

            String display = inputBuffer.isEmpty() ? "Invite by username..." : inputBuffer + "_";
            int displayColor = inputBuffer.isEmpty() ? SocialDashboard.COLOR_TEXT_MUTED : SocialDashboard.COLOR_TEXT_PRIMARY;
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, display, x + 14, inputY + 5, displayColor);

            SocialDashboard.drawButton(context, "Invite", x + width - 65, inputY, 55, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
            yOff += 25;

            List<FriendData> inviteable = inviteableFriends(net, party);
            if (!inviteable.isEmpty()) {
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "INVITE YOUR FRIENDS", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_SECONDARY);
                yOff += 12;
                for (FriendData friend : inviteable) {
                    int rowY = y + yOff;
                    int dotColor = friend.online ? SocialDashboard.COLOR_ONLINE : SocialDashboard.COLOR_OFFLINE;
                    context.fill(x + 15, rowY + 5, x + 19, rowY + 9, dotColor);
                    String name = "cracked".equals(friend.accountType) ? "§l[O]§r " + friend.name : friend.name;
                    com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, name, x + 25, rowY + 2,
                        friend.online ? SocialDashboard.COLOR_TEXT_PRIMARY : SocialDashboard.COLOR_TEXT_MUTED);
                    SocialDashboard.drawButton(context, "Invite", x + width - 65, rowY, 55, 18, mouseX, mouseY,
                        SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
                    yOff += 21;
                }
                yOff += 4;
            }
        }

        if (inParty) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "MEMBERS (" + party.members.size() + ")", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_SECONDARY);
            yOff += 12;
            for (PartyMemberData m : party.members) {
                yOff = renderMemberRow(context, m, x, y, width, yOff, mouseX, mouseY, net, party);
            }
            yOff += 6;

            String leaveLabel = party.isLeader && party.members.size() > 1 ? "Leave (transfers lead)" : "Leave Party";
            SocialDashboard.drawButton(context, leaveLabel, x + 10, y + yOff, 150, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, com.leatherclient.mod.gui.MenuTheme.DANGER, SocialDashboard.COLOR_TEXT_PRIMARY);
            yOff += 28;
        } else {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Not in a party.", x + 10, y + yOff, SocialDashboard.COLOR_TEXT_MUTED);
            yOff += 16;
        }

        List<PartyInviteData> invites = net != null ? net.getPartyInvites() : java.util.Collections.emptyList();
        if (!invites.isEmpty()) {
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "INVITES (" + invites.size() + ")", x + 10, y + yOff, com.leatherclient.mod.gui.MenuTheme.WARNING);
            yOff += 12;
            for (PartyInviteData inv : invites) {
                yOff = renderInviteRow(context, inv, x, y, width, yOff, mouseX, mouseY);
            }
        }
    }

    private int renderMemberRow(DrawContext context, PartyMemberData m, int x, int y, int width, int yOff, int mouseX, int mouseY, LeatherNetworkClient net, PartyData party) {
        MinecraftClient client = MinecraftClient.getInstance();
        int rowY = y + yOff;

        int dotColor = m.online ? SocialDashboard.COLOR_ONLINE : SocialDashboard.COLOR_OFFLINE;
        context.fill(x + 15, rowY + 5, x + 19, rowY + 9, dotColor);

        int textXOffset = 25;
        Identifier avatar = AvatarManager.getMinecraftAvatar(m.mcName);
        if (avatar != null) {
            com.leatherclient.mod.util.TextureUtil.drawTexture(context, avatar, x + 25, rowY - 1, 0, 0, 16, 16, 16, 16);
            textXOffset += 20;
        }

        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, m.mcName, x + textXOffset, rowY, m.online ? SocialDashboard.COLOR_TEXT_PRIMARY : SocialDashboard.COLOR_TEXT_MUTED);

        // Only the leader's server is shown as followable, and only when it's actually
        // different from yours - a plain click, never automatic.
        if (isJoinable(m, net, party)) {
            SocialDashboard.drawButton(context, "Join", x + width - 55, rowY - 2, 45, 16, mouseX, mouseY,
                SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ACCENT, SocialDashboard.COLOR_TEXT_PRIMARY);
        }

        return yOff + 18;
    }

    private boolean isJoinable(PartyMemberData m, LeatherNetworkClient net, PartyData party) {
        boolean isLeaderRow = party.leaderName != null && party.leaderName.equals(m.mcName);
        return isLeaderRow
            && !m.mcName.equals(net.getMcName())
            && m.serverId != null && !m.serverId.isEmpty()
            && !m.serverId.equals(net.getCurrentServerId());
    }

    private List<FriendData> inviteableFriends(LeatherNetworkClient net, PartyData party) {
        List<FriendData> result = new java.util.ArrayList<>();
        if (net == null) return result;
        for (FriendData friend : net.getFriends()) {
            if (friend.status != 1 || isPartyMember(friend.identityKey, party)) continue;
            result.add(friend);
        }
        result.sort((a, b) -> Boolean.compare(b.online, a.online));
        return result;
    }

    private boolean isPartyMember(String identityKey, PartyData party) {
        if (identityKey == null || party == null || party.members == null) return false;
        for (PartyMemberData member : party.members) {
            if (identityKey.equalsIgnoreCase(member.mcName)) return true;
        }
        return false;
    }

    private int renderInviteRow(DrawContext context, PartyInviteData inv, int x, int y, int width, int yOff, int mouseX, int mouseY) {
        MinecraftClient client = MinecraftClient.getInstance();
        int rowY = y + yOff;
        int rowH = 20;

        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, inv.from + " invited you", x + 10, rowY + 6, SocialDashboard.COLOR_TEXT_PRIMARY);

        SocialDashboard.drawButton(context, "Accept", x + width - 130, rowY, 55, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, SocialDashboard.COLOR_ONLINE, SocialDashboard.COLOR_TEXT_PRIMARY);
        SocialDashboard.drawButton(context, "Decline", x + width - 70, rowY, 60, 18, mouseX, mouseY, SocialDashboard.COLOR_BUTTON_BG, com.leatherclient.mod.gui.MenuTheme.DANGER, SocialDashboard.COLOR_TEXT_PRIMARY);

        return yOff + rowH + 2;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return false;

        PartyData party = net.getParty();
        boolean inParty = party != null && party.partyId != null;
        boolean canInvite = !inParty || party.isLeader;
        int yOff = 30;

        if (inParty && mouseX >= x + width - 100 && mouseX <= x + width - 10 && mouseY >= y + 8 && mouseY <= y + 24) {
            net.setPartyChatMode(!net.isPartyChatMode());
            return true;
        }

        if (canInvite) {
            int inputY = y + yOff;
            if (mouseX >= x + width - 65 && mouseX <= x + width - 10 && mouseY >= inputY && mouseY <= inputY + 18) {
                if (!inputBuffer.isEmpty()) {
                    net.invitePartyMember(inputBuffer);
                    inputBuffer = "";
                }
                return true;
            }
            yOff += 25;

            List<FriendData> inviteable = inviteableFriends(net, party);
            if (!inviteable.isEmpty()) {
                yOff += 12;
                for (FriendData friend : inviteable) {
                    int rowY = y + yOff;
                    if (mouseX >= x + width - 65 && mouseX <= x + width - 10 && mouseY >= rowY && mouseY <= rowY + 18) {
                        net.invitePartyMember(friend.identityKey);
                        return true;
                    }
                    yOff += 21;
                }
                yOff += 4;
            }
        }

        if (inParty) {
            yOff += 12;
            for (PartyMemberData m : party.members) {
                if (isJoinable(m, net, party)) {
                    int by = y + yOff - 2;
                    if (mouseX >= x + width - 55 && mouseX <= x + width - 10 && mouseY >= by && mouseY <= by + 16) {
                        net.connectToServer(m.serverId);
                        return true;
                    }
                }
                yOff += 18;
            }
            yOff += 6;
            if (mouseX >= x + 10 && mouseX <= x + 160 && mouseY >= y + yOff && mouseY <= y + yOff + 18) {
                net.leaveParty();
                return true;
            }
            yOff += 28;
        } else {
            yOff += 16;
        }

        List<PartyInviteData> invites = net.getPartyInvites();
        if (!invites.isEmpty()) {
            yOff += 12;
            for (PartyInviteData inv : invites) {
                int rowY = y + yOff;
                if (mouseY >= rowY && mouseY <= rowY + 18) {
                    if (mouseX >= x + width - 130 && mouseX <= x + width - 75) {
                        net.respondToPartyInvite(inv.partyId, true);
                        return true;
                    }
                    if (mouseX >= x + width - 70 && mouseX <= x + width - 10) {
                        net.respondToPartyInvite(inv.partyId, false);
                        return true;
                    }
                }
                yOff += 22;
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
                net.invitePartyMember(inputBuffer);
                inputBuffer = "";
            }
            return true;
        }
        return false;
    }

    public boolean charTyped(char chr, int modifiers) {
        if (chr >= 32 && chr != 127) {
            inputBuffer += chr;
            return true;
        }
        return false;
    }
}
