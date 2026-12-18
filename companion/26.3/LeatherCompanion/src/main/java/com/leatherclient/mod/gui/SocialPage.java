package com.leatherclient.mod.gui;

import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.network.LeatherNetworkClient.FriendData;
import com.leatherclient.mod.network.LeatherNetworkClient.InboxEntry;
import com.leatherclient.mod.network.LeatherNetworkClient.MessageData;
import com.leatherclient.mod.util.NanoVgRenderer;
import com.leatherclient.mod.util.UiRender;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Native NanoVG rebuild of the Social tab, matching the mockup (two columns: friends/messages list
// on the left, chat on the right), bound ONLY to real LeatherNetworkClient data. No fake friends,
// no "Simulate message" button. Rendered inside the menu's nvg frame via UiRender.
public class SocialPage {

    // palette
    private static final int CARD = MenuTheme.CARD;
    private static final int ROW = MenuTheme.CARD_HOVER;
    private static final int ROW_SEL = MenuTheme.CONTROL;
    private static final int INPUT = MenuTheme.INPUT;
    private static final int ACCENT = MenuTheme.ACCENT;
    private static final int TEXT = MenuTheme.TEXT;
    private static final int TEXT2 = MenuTheme.TEXT2;
    private static final int MUTED = MenuTheme.MUTED;
    private static final int ONLINE = MenuTheme.ONLINE;
    private static final int AWAY = MenuTheme.WARNING;
    private static final int OFFLINE = MenuTheme.DISABLED;
    private static final int BUBBLE_IN = MenuTheme.CONTROL;
    private static final int BUBBLE_OUT = MenuTheme.BUBBLE_OUT;
    private static final float FS = 8.5f;     // body font
    private static final float FS_SM = 7.5f;  // small/status font

    private static final Object REQ_BTN_KEY = new Object(), ADD_BTN_KEY = new Object(), SEND_BTN_KEY = new Object();
    private static final String[][] LOBBY_OPTS_FRIEND = {{"Message", "LMSG"}};
    private static final String[][] LOBBY_OPTS_SENT = {{"Message", "LMSG"}, {"Request sent", "LNONE"}};
    private static final String[][] LOBBY_OPTS_DEFAULT = {{"Message", "LMSG"}, {"Add friend", "LADD"}};
    private static final String[][] FRIEND_OPTS_REPORT = {{"Spam", "R:spam"}, {"Harassment", "R:harassment"}, {"Cheating", "R:cheating"}, {"Impersonation", "R:impersonation"}, {"Other", "R:other"}, {"Cancel", "RCANCEL"}};
    private static final String[][] FRIEND_OPTS_DEFAULT = {{"Message", "MSG"}, {"Remove friend", "RM"}, {"Block", "BLOCK"}, {"Report", "REPORT"}};

    private final SmoothScroll leftScroll = new SmoothScroll();
    private final SmoothScroll reqScroll = new SmoothScroll();
    private final SmoothScroll chatScroll = new SmoothScroll();
    private final Anim.Group fx = new Anim.Group();
    private int leftX, leftY, leftW, leftH, rightX, rightY, rightW, rightH;

    private boolean messagesTab = false; // false = Friends, true = Messages
    private boolean lobbyTab = false;    // Lobby: Leather users on the same server as you
    private LeatherNetworkClient.LeatherUserData lobbyUser = null; // selected on the Lobby tab
    private long lastLobbyPoll = 0;
    private int lobbyTabX, lobbyTabW;
    private String convoKey = null;      // identityKey of the open conversation
    private String convoName = null;     // display name of the open conversation
    private String composer = "";
    private String addBuffer = "";
    private boolean addFocused = false;
    private boolean composerFocused = false;
    private long lastPoll = 0;
    private long lastInboxPoll = 0;
    private boolean requestsView = false;   // right pane shows incoming requests + add friend
    private String searchBuffer = "";
    private boolean searchFocused = false;
    private final List<FriendData> accepted = new ArrayList<>();
    private final List<FriendData> filteredFriends = new ArrayList<>();
    private final List<FriendData> pending = new ArrayList<>();
    private final List<FriendData> sent = new ArrayList<>();
    private boolean reportMode = false;
    private int reqBtnX, reqBtnY, reqBtnS, searchX, searchY, searchW, searchH;
    private final List<int[]> reqHits = new ArrayList<>();
    private final List<String> reqActs = new ArrayList<>();
    private FriendData optionsFriend = null; // friend selected on the Friends tab (shows options, not chat)
    private final List<int[]> optBtns = new ArrayList<>();
    private final List<String> optActs = new ArrayList<>();

    // hitboxes recomputed each render so clicks match what's drawn
    private final List<int[]> rowHits = new ArrayList<>();   // x,y,w,h, index
    private final List<String> rowKeys = new ArrayList<>();  // identityKey per row
    private final List<String> rowNames = new ArrayList<>();
    private int friendsTabX, friendsTabW, messagesTabX, messagesTabW, tabY, tabH;
    private int addInputX, addInputY, addInputW, addInputH, addBtnX, addBtnW;
    private int composerX, composerY, composerW, composerH, sendX, sendW;

    private static LeatherNetworkClient net() {
        return LeatherNetworkClient.getInstance();
    }

    // For button handlers: the client, or null after telling the user why nothing happened.
    private static LeatherNetworkClient netOrWarn() {
        LeatherNetworkClient n = LeatherNetworkClient.getInstance();
        if (n == null || !n.isConnected()) LeatherNetworkClient.feedback("Not connected to Leather Network.", false);
        return n == null || !n.isConnected() ? null : n;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    public void render(int x, int y, int w, int h, int mouseX, int mouseY) {
        rowHits.clear(); rowKeys.clear(); rowNames.clear(); optBtns.clear(); optActs.clear(); reqHits.clear(); reqActs.clear();
        LeatherNetworkClient net = net();
        long t0 = System.currentTimeMillis();
        if (messagesTab && net != null && t0 - lastInboxPoll > 4000) { lastInboxPoll = t0; net.requestInbox(); }
        List<FriendData> rawFriends = net != null ? net.getFriends() : null;
        if (rawFriends == null) rawFriends = Collections.emptyList();
        accepted.clear(); pending.clear(); sent.clear();
        for (FriendData f : rawFriends) { if (f.status == 1) accepted.add(f); else if (f.status == 0 && f.incoming) pending.add(f); else if (f.status == 0 && f.outgoing) sent.add(f); }
        List<FriendData> friends = accepted;
        int online = 0;
        for (FriendData f : friends) if (f.online) online++;

        // Header
        UiRender.text("Social", x, y + 2, TEXT, 13f);
        UiRender.text(online + " of " + friends.size() + " friends online", x, y + 20, TEXT2, FS_SM);

        int colGap = 10;
        int top = y + 36;
        int bodyH = h - 36;
        int lw = (int) ((w - colGap) * 0.44f);
        int rw = w - colGap - lw;
        int rx = x + lw + colGap;
        leftX = x; leftY = top; leftW = lw; leftH = bodyH;
        rightX = rx; rightY = top; rightW = rw; rightH = bodyH;

        renderLeft(x, top, lw, bodyH, mouseX, mouseY, friends, online);
        if (requestsView) renderRequests(rx, top, rw, bodyH, mouseX, mouseY);
        else if (lobbyTab) renderLobbyOptions(rx, top, rw, bodyH, mouseX, mouseY);
        else if (messagesTab) renderChat(rx, top, rw, bodyH, mouseX, mouseY);
        else renderOptions(rx, top, rw, bodyH, mouseX, mouseY);
    }

    private void renderLeft(int x, int y, int w, int h, int mouseX, int mouseY, List<FriendData> friends, int online) {
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        int pad = 10;
        int cx = x + pad;
        int cw = w - pad * 2;
        int listBottom = y + h - 24; // leaves room for the online status footer

        // Friends / Messages pills
        tabY = y + pad; tabH = 20;
        friendsTabX = cx; friendsTabW = 54;
        messagesTabX = cx + friendsTabW + 6; messagesTabW = 66;
        lobbyTabX = messagesTabX + messagesTabW + 6; lobbyTabW = 48;
        pill(friendsTabX, tabY, friendsTabW, tabH, "Friends", !messagesTab && !lobbyTab, mouseX, mouseY);
        pill(messagesTabX, tabY, messagesTabW, tabH, "Messages", messagesTab, mouseX, mouseY);
        pill(lobbyTabX, tabY, lobbyTabW, tabH, "Lobby", lobbyTab, mouseX, mouseY);

        int rowY = tabY + tabH + 8;
        if (lobbyTab) {
            renderLobbyList(x, rowY, w, listBottom - rowY, cx, cw, mouseX, mouseY);
        } else if (!messagesTab) {
            // Search box + "friends" icon button (opens requests / add friend on the right)
            searchH = 20; searchY = rowY; searchX = cx;
            reqBtnS = 20; reqBtnX = cx + cw - reqBtnS; reqBtnY = rowY; searchW = cw - reqBtnS - 6;
            UiRender.roundedRect(searchX, searchY, searchW, searchH, 5, INPUT);
            if (searchFocused || !searchBuffer.isEmpty())
                UiRender.text(UiRender.fitTail(searchBuffer + (searchFocused ? "_" : ""), searchW - 14, FS), searchX + 7, searchY + 6, TEXT, FS);
            else
                UiRender.text(UiRender.fit("Search friends", searchW - 14, FS), searchX + 7, searchY + 6, MUTED, FS);
            boolean rbHover = hit(mouseX, mouseY, reqBtnX, reqBtnY, reqBtnS, reqBtnS);
            UiRender.roundedRect(reqBtnX, reqBtnY, reqBtnS, reqBtnS, 5, requestsView ? ACCENT : fx.color(REQ_BTN_KEY, rbHover, ROW, ROW_SEL));
            int ic = requestsView ? MenuTheme.ON_ACCENT : (rbHover ? TEXT : TEXT2);
            int icx = reqBtnX + 8, icy = reqBtnY + 4;
            UiRender.roundedRect(icx - 1, icy, 6, 6, 3, ic);          // head
            UiRender.roundedRect(icx - 4, icy + 8, 12, 6, 3, ic);     // shoulders
            UiRender.fill(icx + 9, icy + 5, 5, 1, ic);                 // plus
            UiRender.fill(icx + 11, icy + 3, 1, 5, ic);
            if (!pending.isEmpty()) UiRender.roundedRect(reqBtnX + reqBtnS - 6, reqBtnY - 2, 8, 8, 4, MenuTheme.DANGER);
            int listTop = searchY + searchH + 8;

            // Online / Offline friend rows
            String q = searchBuffer.trim().toLowerCase();
            if (!q.isEmpty()) {
                filteredFriends.clear();
                for (FriendData f : friends) if (f.name != null && f.name.toLowerCase().contains(q)) filteredFriends.add(f);
                friends = filteredFriends;
                online = 0;
                for (FriendData f : friends) if (f.online) online++;
            }
            leftScroll.tick();
            UiRender.scissor(x, listTop, w, listBottom - listTop);
            UiRender.pushOffset(-leftScroll.frac());
            int ry = listTop - leftScroll.offset();
            if (ry + 16 >= listTop - 1 && ry <= listBottom + 1) section(cx, ry, cw, "Online · " + online);
            ry += 16;
            for (FriendData f : friends) if (f.online) ry = friendRow(cx, ry, cw, f, mouseX, mouseY, listTop, listBottom);
            int offline = friends.size() - online;
            ry += 4;
            if (ry + 16 >= listTop - 1 && ry <= listBottom + 1) section(cx, ry, cw, "Offline · " + offline);
            ry += 16;
            for (FriendData f : friends) if (!f.online) ry = friendRow(cx, ry, cw, f, mouseX, mouseY, listTop, listBottom);
            UiRender.restoreScale();
            UiRender.clearScissor();
            leftScroll.setMax(ry + leftScroll.offset() - listBottom);
            leftScroll.drawBar(x + w - 5, listTop + 2, listBottom - listTop - 4, false);
        } else {
            // Messages inbox
            LeatherNetworkClient net = net();
            List<InboxEntry> inbox = net != null ? net.getInbox() : Collections.emptyList();
            int listTop = rowY;
            leftScroll.tick();
            UiRender.scissor(x, listTop, w, listBottom - listTop);
            UiRender.pushOffset(-leftScroll.frac());
            int ry = listTop - leftScroll.offset();
            if (inbox.isEmpty()) {
                UiRender.text("No messages yet.", cx, ry + 2, MUTED, FS);
            } else {
                for (InboxEntry e : inbox) ry = inboxRow(cx, ry, cw, e, mouseX, mouseY, listTop, listBottom);
            }
            UiRender.restoreScale();
            UiRender.clearScissor();
            leftScroll.setMax(ry + leftScroll.offset() - listBottom);
            leftScroll.drawBar(x + w - 5, listTop + 2, listBottom - listTop - 4, false);
        }

        // Footer: real online status
        int fy = y + h - 20;
        boolean up = net() != null && net().isConnected();
        UiRender.roundedRect(cx, fy + 5, 6, 6, 3, up ? ONLINE : OFFLINE);
        UiRender.text(up ? "You are online" : "Offline", cx + 12, fy + 4, TEXT2, FS_SM);
    }

    private void pill(int x, int y, int w, int h, String label, boolean active, int mouseX, int mouseY) {
        boolean hover = hit(mouseX, mouseY, x, y, w, h);
        UiRender.roundedRect(x, y, w, h, h / 2f, active ? ACCENT : fx.color("tab:" + label, hover, ROW, ROW_SEL));
        int col = active ? MenuTheme.ON_ACCENT : TEXT;
        UiRender.text(label, x + (w - UiRender.width(label, FS)) / 2, y + 6, col, FS);
    }

    private int section(int x, int y, int w, String label) {
        UiRender.text(label, x, y, MUTED, FS_SM);
        return y + 16;
    }

    private int friendRow(int x, int y, int w, FriendData f, int mouseX, int mouseY, int listTop, int listBottom) {
        int rh = 32;
        if (y + rh < listTop - 1 || y > listBottom + 1) return y + rh + 2;
        boolean inView = mouseY >= listTop && mouseY <= listBottom;
        boolean selected = optionsFriend != null && f.name != null && f.name.equals(optionsFriend.name);
        boolean hover = inView && hit(mouseX, mouseY, x, y, w, rh);
        String key = f.identityKey != null ? f.identityKey : f.name;
        float ht = fx.value("fr:" + key, hover && !selected);
        if (selected) UiRender.roundedRect(x, y, w, rh, 6, ROW_SEL);
        else if (ht > 0f) UiRender.roundedRect(x, y, w, rh, 6, Anim.fade(ROW, ht));
        // avatar circle with first letter
        avatar(x + 4, y + 4, 24, f.name);
        int statusDot = f.online ? ONLINE : OFFLINE;
        UiRender.roundedRect(x + 4 + 24 - 7, y + 4 + 24 - 7, 7, 7, 4, statusDot);
        UiRender.text(UiRender.fit(f.name, w - 36 - 26, FS), x + 36, y + 6, TEXT, FS);
        UiRender.text(statusLabel(f), x + 36, y + 18, f.online ? ONLINE : OFFLINE, FS_SM);
        // remove button
        int rmS = 16, rmX = x + w - rmS - 4, rmY = y + (rh - rmS) / 2;
        boolean rmHover = inView && hit(mouseX, mouseY, rmX, rmY, rmS, rmS);
        com.leatherclient.mod.util.UiIcons.close(rmX + rmS / 2f, rmY + rmS / 2f, 9f, fx.color("rm:" + key, rmHover, MUTED, MenuTheme.DANGER));
        int cy1 = Math.max(y, listTop), cy2 = Math.min(y + rh, listBottom);
        if (cy2 > cy1) {
            rowHits.add(new int[]{x, cy1, w - rmS - 8, cy2 - cy1}); rowKeys.add(key); rowNames.add(f.name);
            int rmy1 = Math.max(rmY, listTop), rmy2 = Math.min(rmY + rmS, listBottom);
            if (rmy2 > rmy1) { rowHits.add(new int[]{rmX, rmy1, rmS, rmy2 - rmy1}); rowKeys.add("RM:" + key); rowNames.add(f.name); }
        }
        return y + rh + 2;
    }

    private static String statusLabel(FriendData f) {
        if (f == null || !f.online) return "Offline";
        return f.serverId != null && !f.serverId.isEmpty() ? "Playing " + f.serverId : "Online";
    }

    private FriendData findFriend(String key) {
        LeatherNetworkClient n = net();
        if (n == null || key == null || n.getFriends() == null) return null;
        for (FriendData f : n.getFriends()) if (key.equals(f.identityKey) || key.equalsIgnoreCase(f.name)) return f;
        return null;
    }

    private int inboxRow(int x, int y, int w, InboxEntry e, int mouseX, int mouseY, int listTop, int listBottom) {
        int rh = 34;
        if (y + rh < listTop - 1 || y > listBottom + 1) return y + rh + 2;
        boolean inView = mouseY >= listTop && mouseY <= listBottom;
        boolean selected = e.identityKey != null && e.identityKey.equals(convoKey);
        boolean hover = inView && hit(mouseX, mouseY, x, y, w, rh);
        float ht = fx.value("inb:" + e.identityKey, hover && !selected);
        if (selected) UiRender.roundedRect(x, y, w, rh, 6, ROW_SEL);
        else if (ht > 0f) UiRender.roundedRect(x, y, w, rh, 6, Anim.fade(ROW, ht));
        avatar(x + 4, y + 5, 24, e.displayName);
        UiRender.text(UiRender.fit(e.displayName, w - 36 - (e.unreadCount > 0 ? 30 : 6), FS), x + 36, y + 6, TEXT, FS);
        String last = e.lastMessage != null ? e.lastMessage : "";
        UiRender.text(UiRender.fit(last, w - 42, FS_SM), x + 36, y + 19, TEXT2, FS_SM);
        if (e.unreadCount > 0) {
            String b = e.unreadCount > 9 ? "9+" : String.valueOf(e.unreadCount);
            int bw = UiRender.width(b, FS_SM) + 8;
            UiRender.roundedRect(x + w - bw - 4, y + 6, bw, 12, 6, ACCENT);
            UiRender.text(b, x + w - bw, y + 7, MenuTheme.ON_ACCENT, FS_SM);
        }
        int cy1 = Math.max(y, listTop), cy2 = Math.min(y + rh, listBottom);
        if (cy2 > cy1) { rowHits.add(new int[]{x, cy1, w, cy2 - cy1}); rowKeys.add(e.identityKey); rowNames.add(e.displayName); }
        return y + rh + 2;
    }

    private void renderRequests(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        int pad = 10, cx = x + pad, cw = w - pad * 2;
        UiRender.text("Friends", cx, y + pad, TEXT, 11f);
        // add friend box
        addInputH = 22; addInputY = y + pad + 22; addInputX = cx;
        addBtnW = 52; addBtnX = cx + cw - addBtnW; addInputW = cw - addBtnW - 6;
        UiRender.roundedRect(addInputX, addInputY, addInputW, addInputH, 5, INPUT);
        if (addFocused || !addBuffer.isEmpty())
            UiRender.text(UiRender.fitTail(addBuffer + (addFocused ? "_" : ""), addInputW - 14, FS), addInputX + 7, addInputY + 7, TEXT, FS);
        else
            UiRender.text(UiRender.fit("Add friend by name", addInputW - 14, FS), addInputX + 7, addInputY + 7, MUTED, FS);
        boolean addHover = hit(mouseX, mouseY, addBtnX, addInputY, addBtnW, addInputH);
        UiRender.roundedRect(addBtnX, addInputY, addBtnW, addInputH, 5, fx.color(ADD_BTN_KEY, addHover, ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.textCentered("Add", addBtnX + addBtnW / 2f, addInputY + addInputH / 2f, MenuTheme.ON_ACCENT, FS);

        int listTop = addInputY + addInputH + 14;
        int listBottom = y + h - pad;
        boolean inView = mouseY >= listTop && mouseY <= listBottom;
        reqScroll.tick();
        UiRender.scissor(x, listTop, w, listBottom - listTop);
        UiRender.pushOffset(-reqScroll.frac());
        int ry = listTop - reqScroll.offset();

        if (ry + 16 >= listTop - 1 && ry <= listBottom + 1) UiRender.text("Incoming requests · " + pending.size(), cx, ry, MUTED, FS_SM);
        ry += 16;
        if (pending.isEmpty()) {
            if (ry + 14 >= listTop - 1 && ry <= listBottom + 1) UiRender.text("No incoming requests.", cx, ry + 2, MUTED, FS);
            ry += 16;
        }
        for (FriendData f : pending) {
            int rh = 34;
            if (ry + rh >= listTop - 1 && ry <= listBottom + 1) {
                UiRender.roundedRect(cx, ry, cw, rh, 6, ROW);
                avatar(cx + 5, ry + 5, 24, f.name);
                UiRender.text(UiRender.fit(f.name, cw - 38 - 2 * 22 - 16, FS), cx + 38, ry + 11, TEXT, FS);
                int bs = 22, dx = cx + cw - bs - 6, ax = dx - bs - 4, by = ry + (rh - bs) / 2;
                boolean ah = inView && hit(mouseX, mouseY, ax, by, bs, bs), dh = inView && hit(mouseX, mouseY, dx, by, bs, bs);
                String key = f.identityKey != null ? f.identityKey : f.name;
                UiRender.roundedRect(ax, by, bs, bs, 5, fx.color("acc:" + key, ah, ONLINE, MenuTheme.mix(ONLINE, 0xFFFFFFFF, 0.15f)));
                com.leatherclient.mod.util.UiIcons.check(ax + bs / 2f, by + bs / 2f, 11f, 0xFFFFFFFF);
                UiRender.roundedRect(dx, by, bs, bs, 5, fx.color("dec:" + key, dh, ROW_SEL, MenuTheme.DANGER));
                com.leatherclient.mod.util.UiIcons.close(dx + bs / 2f, by + bs / 2f, 10f, dh ? 0xFFFFFFFF : TEXT);
                int by1 = Math.max(by, listTop), by2 = Math.min(by + bs, listBottom);
                if (by2 > by1) {
                    reqHits.add(new int[]{ax, by1, bs, by2 - by1}); reqActs.add("ACC:" + key);
                    reqHits.add(new int[]{dx, by1, bs, by2 - by1}); reqActs.add("DEC:" + key);
                }
            }
            ry += rh + 4;
        }
        // Sent requests (cancelable)
        ry += 8;
        if (ry + 16 >= listTop - 1 && ry <= listBottom + 1) UiRender.text("Sent requests · " + sent.size(), cx, ry, MUTED, FS_SM);
        ry += 16;
        for (FriendData f : sent) {
            int rh = 30;
            if (ry + rh >= listTop - 1 && ry <= listBottom + 1) {
                UiRender.roundedRect(cx, ry, cw, rh, 6, ROW);
                avatar(cx + 5, ry + 4, 22, f.name);
                UiRender.text(UiRender.fit(f.name, cw - 36 - 62, FS), cx + 36, ry + 10, TEXT, FS);
                int cw2 = 50, cxb = cx + cw - cw2 - 6, by = ry + 5;
                boolean ch = inView && hit(mouseX, mouseY, cxb, by, cw2, 20);
                String key = f.identityKey != null ? f.identityKey : f.name;
                UiRender.roundedRect(cxb, by, cw2, 20, 5, fx.color("can:" + key, ch, ROW_SEL, MenuTheme.CONTROL_HOVER));
                UiRender.textCentered("Cancel", cxb + cw2 / 2f, by + 10, TEXT, FS_SM);
                int by1 = Math.max(by, listTop), by2 = Math.min(by + 20, listBottom);
                if (by2 > by1) { reqHits.add(new int[]{cxb, by1, cw2, by2 - by1}); reqActs.add("CAN:" + key); }
            }
            ry += rh + 4;
        }
        // Blocked users (unblock)
        ry += 8;
        LeatherNetworkClient bn = net();
        List<LeatherNetworkClient.AccountChoice> blocked = bn != null ? bn.getBlocked() : Collections.emptyList();
        if (ry + 16 >= listTop - 1 && ry <= listBottom + 1) UiRender.text("Blocked · " + blocked.size(), cx, ry, MUTED, FS_SM);
        ry += 16;
        for (LeatherNetworkClient.AccountChoice b : blocked) {
            int rh = 30;
            if (ry + rh >= listTop - 1 && ry <= listBottom + 1) {
                UiRender.roundedRect(cx, ry, cw, rh, 6, ROW);
                avatar(cx + 5, ry + 4, 22, b.name);
                UiRender.text(UiRender.fit(b.name, cw - 36 - 68, FS), cx + 36, ry + 10, TEXT, FS);
                int uw = 56, ux = cx + cw - uw - 6, by = ry + 5;
                boolean uh = inView && hit(mouseX, mouseY, ux, by, uw, 20);
                UiRender.roundedRect(ux, by, uw, 20, 5, fx.color("unb:" + b.identityKey, uh, ROW_SEL, MenuTheme.CONTROL_HOVER));
                UiRender.textCentered("Unblock", ux + uw / 2f, by + 10, TEXT, FS_SM);
                int by1 = Math.max(by, listTop), by2 = Math.min(by + 20, listBottom);
                if (by2 > by1) { reqHits.add(new int[]{ux, by1, uw, by2 - by1}); reqActs.add("UNB:" + b.identityKey + "|" + b.name); }
            }
            ry += rh + 4;
        }
        UiRender.restoreScale();
        UiRender.clearScissor();
        reqScroll.setMax(ry + reqScroll.offset() - listBottom);
        reqScroll.drawBar(x + w - 5, listTop + 2, listBottom - listTop - 4, false);
    }

    // Lobby (who's on your server)
    private void renderLobbyList(int x, int y, int w, int h, int cx, int cw, int mouseX, int mouseY) {
        LeatherNetworkClient net = net();
        long now = System.currentTimeMillis();
        if (net != null && now - lastLobbyPoll > 5000) { lastLobbyPoll = now; net.requestUsers(); }
        String server = net != null ? net.getCurrentServerId() : "";
        if (server == null || server.isEmpty()) {
            UiRender.text("Join a server to see which", cx, y + 2, MUTED, FS);
            UiRender.text("Leather players are on it.", cx, y + 14, MUTED, FS);
            leftScroll.reset();
            return;
        }
        List<LeatherNetworkClient.LeatherUserData> users = net.getLeatherUsers();
        int listBottom = y + h;
        boolean inView = mouseY >= y && mouseY <= listBottom;
        leftScroll.tick();
        UiRender.scissor(x, y, w, h);
        UiRender.pushOffset(-leftScroll.frac());
        int rowY = y - leftScroll.offset();
        if (rowY + 16 >= y - 1 && rowY <= listBottom + 1) section(cx, rowY, cw, "On " + server + " · " + users.size());
        rowY += 16;
        if (users.isEmpty()) UiRender.text("No other Leather players here yet.", cx, rowY + 2, MUTED, FS);
        for (LeatherNetworkClient.LeatherUserData u : users) {
            int rh = 32;
            if (rowY + rh >= y - 1 && rowY <= listBottom + 1) {
                boolean selected = lobbyUser != null && u.identityKey != null && u.identityKey.equals(lobbyUser.identityKey);
                boolean hover = inView && hit(mouseX, mouseY, cx, rowY, cw, rh);
                float ht = fx.value("lob:" + u.identityKey, hover && !selected);
                if (selected) UiRender.roundedRect(cx, rowY, cw, rh, 6, ROW_SEL);
                else if (ht > 0f) UiRender.roundedRect(cx, rowY, cw, rh, 6, Anim.fade(ROW, ht));
                avatar(cx + 4, rowY + 4, 24, u.name);
                boolean offline = "cracked".equals(u.accountType);
                UiRender.text(UiRender.fit((offline ? "[O] " : "") + u.name, cw - 42, FS), cx + 36, rowY + 6, TEXT, FS);
                String sub = u.isFriend ? "Friend" : isSent(u.identityKey) ? "Request sent" : "Leather player";
                UiRender.text(sub, cx + 36, rowY + 18, u.isFriend ? ONLINE : TEXT2, FS_SM);
                int cy1 = Math.max(rowY, y), cy2 = Math.min(rowY + rh, listBottom);
                if (cy2 > cy1) { rowHits.add(new int[]{cx, cy1, cw, cy2 - cy1}); rowKeys.add("LOBBY:" + u.identityKey); rowNames.add(u.name); }
            }
            rowY += rh + 2;
        }
        UiRender.restoreScale();
        UiRender.clearScissor();
        leftScroll.setMax(rowY + leftScroll.offset() - listBottom);
        leftScroll.drawBar(x + w - 5, y + 2, h - 4, false);
    }

    private boolean isSent(String key) {
        if (key == null) return false;
        for (FriendData f : sent) if (key.equals(f.identityKey) || key.equalsIgnoreCase(f.name)) return true;
        return false;
    }

    private void renderLobbyOptions(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        LeatherNetworkClient.LeatherUserData u = lobbyUser;
        if (u == null) {
            UiRender.text("Select a player for options", x + 10, y + h / 2 - 4, MUTED, FS);
            return;
        }
        int cx = x + w / 2;
        avatar(cx - 24, y + 24, 48, u.name);
        UiRender.textCentered(("cracked".equals(u.accountType) ? "[O] " : "") + u.name, cx, y + 88, TEXT, 11f);
        boolean sentAlready = isSent(u.identityKey);
        UiRender.textCentered(u.isFriend ? "Friend" : sentAlready ? "Friend request sent" : "On your server", cx, y + 104, u.isFriend ? ONLINE : TEXT2, FS_SM);
        int bw = Math.min(180, w - 40), bx = cx - bw / 2, by = y + 124, bh = 24;
        String[][] opts = u.isFriend ? LOBBY_OPTS_FRIEND : sentAlready ? LOBBY_OPTS_SENT : LOBBY_OPTS_DEFAULT;
        for (String[] o : opts) {
            boolean disabled = o[1].equals("LNONE");
            boolean hover = !disabled && hit(mouseX, mouseY, bx, by, bw, bh);
            boolean primary = o[1].equals("LMSG");
            int bg = disabled ? MenuTheme.INPUT : primary ? fx.color(o[1], hover, ACCENT, MenuTheme.ACCENT_HOVER) : fx.color(o[1], hover, ROW, ROW_SEL);
            int fg = disabled ? MenuTheme.DISABLED : primary ? MenuTheme.ON_ACCENT : TEXT;
            UiRender.roundedRect(bx, by, bw, bh, 6, bg);
            UiRender.textCentered(o[0], cx, by + bh / 2f, fg, FS);
            if (!disabled) { optBtns.add(new int[]{bx, by, bw, bh}); optActs.add(o[1]); }
            by += bh + 6;
        }
    }

    private void renderOptions(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        FriendData f = optionsFriend;
        if (f == null) {
            UiRender.text("Select a friend for options", x + 10, y + h / 2 - 4, MUTED, FS);
            return;
        }
        int cx = x + w / 2;
        avatar(cx - 24, y + 24, 48, f.name);
        UiRender.textCentered(f.name, cx, y + 88, TEXT, 11f);
        UiRender.textCentered(statusLabel(f), cx, y + 104, f.online ? ONLINE : OFFLINE, FS_SM);
        int bw = Math.min(180, w - 40), bx = cx - bw / 2, by = y + 124, bh = 24;
        String[][] opts = reportMode ? FRIEND_OPTS_REPORT : FRIEND_OPTS_DEFAULT;
        if (reportMode) UiRender.textCentered("Why are you reporting " + f.name + "?", cx, y + 118, TEXT2, FS_SM);
        if (reportMode) by += 8;
        for (String[] o : opts) {
            boolean hover = hit(mouseX, mouseY, bx, by, bw, bh);
            boolean primary = o[1].equals("MSG");
            boolean danger = o[1].equals("RM") || o[1].equals("BLOCK");
            int bg = primary ? fx.color(o[1], hover, ACCENT, MenuTheme.ACCENT_HOVER) : fx.color(o[1], hover, ROW, ROW_SEL);
            int fg = primary ? MenuTheme.ON_ACCENT : (danger ? fx.color("fg:" + o[1], hover, TEXT, MenuTheme.DANGER) : TEXT);
            UiRender.roundedRect(bx, by, bw, bh, 6, bg);
            UiRender.textCentered(o[0], cx, by + bh / 2f, fg, FS);
            optBtns.add(new int[]{bx, by, bw, bh}); optActs.add(o[1]);
            by += bh + 6;
        }
    }

    private void renderChat(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        int pad = 10;
        if (convoKey == null) {
            UiRender.text("Select a friend to start chatting", x + pad, y + h / 2 - 4, MUTED, FS);
            return;
        }
        // header
        avatar(x + pad, y + pad, 22, convoName);
        UiRender.text(convoName, x + pad + 30, y + pad + 2, TEXT, FS);
        FriendData cf = findFriend(convoKey);
        UiRender.text(statusLabel(cf), x + pad + 30, y + pad + 14,
                cf != null && cf.online ? ONLINE : OFFLINE, FS_SM);
        int divY = y + pad + 28;
        UiRender.fill(x + pad, divY, w - pad * 2, 1, MenuTheme.DIVIDER);

        // messages
        LeatherNetworkClient net = net();
        long now = System.currentTimeMillis();
        if (net != null && now - lastPoll > 3000) { lastPoll = now; net.requestMessagesQuiet(convoKey); }
        List<MessageData> msgs = net != null ? net.getCurrentMessages() : Collections.emptyList();
        String me = LeatherNetworkClient.getLocalPlayerUsername();
        int composerH0 = 26;
        int listY1 = divY + 8;
        int listY2 = y + h - composerH0 - 10;
        int viewH = listY2 - listY1;
        int totalH = msgs.size() * 24;
        chatScroll.setMax(totalH - viewH);
        chatScroll.tick();
        UiRender.scissor(x + pad, listY1, w - pad * 2, viewH);
        UiRender.pushOffset(chatScroll.frac());
        int startY = totalH < viewH ? listY1 : listY2 - totalH + chatScroll.offset();
        int maxBubble = w - pad * 2 - 40;
        for (int i = 0; i < msgs.size(); i++) {
            int my = startY + i * 24;
            if (my + 18 < listY1 - 1 || my > listY2 + 1) continue;
            MessageData m = msgs.get(i);
            boolean mine = net != null ? net.isOwnKey(m.sender) : (me != null && me.equals(m.sender));
            String shown = UiRender.fit(m.content, maxBubble - 16, FS);
            int bw = Math.min(UiRender.width(shown, FS) + 16, maxBubble);
            int bx = mine ? (x + w - pad - bw) : (x + pad);
            UiRender.roundedRect(bx, my, bw, 18, 7, mine ? BUBBLE_OUT : BUBBLE_IN);
            UiRender.text(shown, bx + 8, my + 5, mine ? MenuTheme.BUBBLE_OUT_TEXT : TEXT, FS);
        }
        UiRender.restoreScale();
        UiRender.clearScissor();
        chatScroll.drawBar(x + w - 5, listY1 + 2, viewH - 4, true);

        // composer
        composerH = composerH0; composerY = y + h - composerH - 6;
        sendW = 42; sendX = x + w - pad - sendW;
        composerX = x + pad; composerW = w - pad * 2 - sendW - 6;
        UiRender.roundedRect(composerX, composerY, composerW, composerH, 6, INPUT);
        if (composerFocused || !composer.isEmpty())
            UiRender.text(UiRender.fitTail(composer + (composerFocused ? "_" : ""), composerW - 16, FS), composerX + 8, composerY + 9, TEXT, FS);
        else
            UiRender.text(UiRender.fit("Message " + convoName, composerW - 16, FS), composerX + 8, composerY + 9, MUTED, FS);
        boolean sendHover = hit(mouseX, mouseY, sendX, composerY, sendW, composerH);
        UiRender.roundedRect(sendX, composerY, sendW, composerH, 6, fx.color(SEND_BTN_KEY, sendHover, ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.text("Send", sendX + (sendW - UiRender.width("Send", FS)) / 2, composerY + 9, MenuTheme.ON_ACCENT, FS);
    }

    private void avatar(int x, int y, int s, String name) {
        int img = UiRender.skin(name);
        if (img >= 0) { UiRender.image(img, x, y, s, s, Math.max(3, s / 5f)); return; }
        UiRender.roundedRect(x, y, s, s, Math.max(3, s / 5f), MenuTheme.CONTROL_HOVER);
        String letter = (name != null && !name.isEmpty()) ? name.substring(0, 1).toUpperCase() : "?";
        UiRender.text(letter, x + (s - UiRender.width(letter, FS)) / 2, y + (s - 8) / 2, TEXT, FS);
    }

    // input
    private void openChat(String key, String name) {
        convoKey = key; convoName = name; composerFocused = true; addFocused = false; lastPoll = System.currentTimeMillis();
        chatScroll.reset();
        LeatherNetworkClient n = net();
        if (n != null) { n.requestMessages(key); n.markRead(key); }
    }

    public boolean scrolled(double mx, double my, double amount) {
        int x = (int) mx, y = (int) my;
        if (hit(x, y, leftX, leftY, leftW, leftH)) {
            leftScroll.wheel(amount);
            return true;
        }
        if (hit(x, y, rightX, rightY, rightW, rightH)) {
            if (requestsView) { reqScroll.wheel(amount); return true; }
            if (messagesTab && convoKey != null) { chatScroll.by((float) amount * SmoothScroll.STEP); return true; }
        }
        return false;
    }

    public boolean mouseClicked(double mx, double my, int button) {
        if (requestsView) {
            for (int i = 0; i < reqHits.size(); i++) {
                int[] b = reqHits.get(i);
                if (hit((int) mx, (int) my, b[0], b[1], b[2], b[3])) {
                    String a = reqActs.get(i);
                    LeatherNetworkClient n = netOrWarn();
                    if (n != null) {
                        if (a.startsWith("ACC:")) n.acceptFriendRequest(a.substring(4));
                        else if (a.startsWith("DEC:")) n.declineFriendRequest(a.substring(4));
                        else if (a.startsWith("CAN:")) n.removeFriend(a.substring(4));
                        else if (a.startsWith("UNB:")) { String[] p = a.substring(4).split("\\|", 2); n.unblockUser(p[0], p.length > 1 ? p[1] : p[0]); }
                        n.requestFriends();
                    }
                    return true;
                }
            }
            if (hit((int) mx, (int) my, addInputX, addInputY, addInputW, addInputH)) { addFocused = true; searchFocused = false; composerFocused = false; return true; }
            if (hit((int) mx, (int) my, addBtnX, addInputY, addBtnW, addInputH)) { submitAdd(); return true; }
        }
        if (!messagesTab && !lobbyTab && hit((int) mx, (int) my, reqBtnX, reqBtnY, reqBtnS, reqBtnS)) {
            requestsView = !requestsView; addFocused = false; searchFocused = false;
            if (requestsView) { reqScroll.reset(); LeatherNetworkClient n = net(); if (n != null) { n.requestFriends(); n.requestBlocks(); } }
            return true;
        }
        if (!messagesTab && !lobbyTab && hit((int) mx, (int) my, searchX, searchY, searchW, searchH)) {
            searchFocused = true; addFocused = false; composerFocused = false; return true;
        }
        if (lobbyTab && lobbyUser != null) {
            for (int i = 0; i < optBtns.size(); i++) {
                int[] b = optBtns.get(i);
                if (!hit((int) mx, (int) my, b[0], b[1], b[2], b[3])) continue;
                LeatherNetworkClient.LeatherUserData u = lobbyUser;
                if (optActs.get(i).equals("LMSG")) {
                    lobbyTab = false; messagesTab = true; lastInboxPoll = 0;
                    openChat(u.identityKey, u.name);
                } else if (optActs.get(i).equals("LADD")) {
                    LeatherNetworkClient n = netOrWarn();
                    if (n != null) { n.sendFriendRequest(u.identityKey, u.name); n.requestFriends(); }
                }
                return true;
            }
        }
        for (int i = 0; i < optBtns.size(); i++) {
            int[] b = optBtns.get(i);
            if (!messagesTab && !lobbyTab && optionsFriend != null && hit((int) mx, (int) my, b[0], b[1], b[2], b[3])) {
                FriendData f = optionsFriend;
                String act = optActs.get(i);
                LeatherNetworkClient n = act.equals("MSG") || act.equals("REPORT") || act.equals("RCANCEL") ? net() : netOrWarn();
                switch (optActs.get(i)) {
                    case "MSG": messagesTab = true; lastInboxPoll = 0; openChat(f.identityKey != null ? f.identityKey : f.name, f.name); break;
                    case "RM": if (n != null) n.removeFriend(f.identityKey != null ? f.identityKey : f.name); optionsFriend = null; break;
                    case "BLOCK": if (n != null) n.blockUser(f.identityKey != null ? f.identityKey : f.name); optionsFriend = null; break;
                    case "REPORT": reportMode = true; break;
                    case "RCANCEL": reportMode = false; break;
                    default:
                        if (optActs.get(i).startsWith("R:")) {
                            if (n != null) n.reportUser(f.identityKey != null ? f.identityKey : f.name, f.name, optActs.get(i).substring(2));
                            reportMode = false;
                        }
                }
                return true;
            }
        }
        if (hit((int) mx, (int) my, friendsTabX, tabY, friendsTabW, tabH)) { messagesTab = false; lobbyTab = false; requestsView = false; leftScroll.reset(); return true; }
        if (hit((int) mx, (int) my, messagesTabX, tabY, messagesTabW, tabH)) { messagesTab = true; lobbyTab = false; requestsView = false; leftScroll.reset(); lastInboxPoll = 0; return true; }
        if (hit((int) mx, (int) my, lobbyTabX, tabY, lobbyTabW, tabH)) {
            lobbyTab = true; messagesTab = false; requestsView = false; leftScroll.reset(); lastLobbyPoll = 0;
            LeatherNetworkClient n = net(); if (n != null) n.requestFriends(); // so "Request sent" is accurate
            return true;
        }
        if (convoKey != null && hit((int) mx, (int) my, composerX, composerY, composerW, composerH)) {
            composerFocused = true; addFocused = false; return true;
        }
        if (convoKey != null && hit((int) mx, (int) my, sendX, composerY, sendW, composerH)) { submitMessage(); return true; }
        for (int i = 0; i < rowHits.size(); i++) {
            int[] r = rowHits.get(i);
            if (hit((int) mx, (int) my, r[0], r[1], r[2], r[3])) {
                String key = rowKeys.get(i);
                if (key != null && key.startsWith("LOBBY:")) {
                    String k = key.substring(6);
                    LeatherNetworkClient n = net();
                    lobbyUser = null;
                    if (n != null) for (LeatherNetworkClient.LeatherUserData u : n.getLeatherUsers()) if (k.equals(u.identityKey)) lobbyUser = u;
                } else if (key != null && key.startsWith("RM:")) {
                    LeatherNetworkClient n = netOrWarn();
                    if (n != null) n.removeFriend(key.substring(3));
                    if (optionsFriend != null && (key.substring(3).equals(optionsFriend.identityKey) || key.substring(3).equals(optionsFriend.name))) optionsFriend = null;
                } else if (key != null && !messagesTab) {
                    optionsFriend = findFriend(key); reportMode = false; requestsView = false; addFocused = false; searchFocused = false; composerFocused = false;
                } else if (key != null) {
                    openChat(key, rowNames.get(i));
                }
                return true;
            }
        }
        addFocused = false; composerFocused = false; searchFocused = false;
        return false;
    }

    public boolean charTyped(char chr) {
        if (chr < 32 || chr == 127) return false;
        if (searchFocused) { searchBuffer += chr; leftScroll.reset(); return true; }
        if (addFocused) { addBuffer += chr; return true; }
        if (composerFocused) { composer += chr; return true; }
        return false;
    }

    public boolean keyPressed(int keyCode) {
        if (searchFocused && keyCode == InputConstants.KEY_BACKSPACE && !searchBuffer.isEmpty()) { searchBuffer = searchBuffer.substring(0, searchBuffer.length() - 1); leftScroll.reset(); return true; }
        if (addFocused) {
            if (keyCode == InputConstants.KEY_BACKSPACE && !addBuffer.isEmpty()) { addBuffer = addBuffer.substring(0, addBuffer.length() - 1); return true; }
            if (keyCode == InputConstants.KEY_RETURN) { submitAdd(); return true; }
        }
        if (composerFocused) {
            if (keyCode == InputConstants.KEY_BACKSPACE && !composer.isEmpty()) { composer = composer.substring(0, composer.length() - 1); return true; }
            if (keyCode == InputConstants.KEY_RETURN) { submitMessage(); return true; }
        }
        return false;
    }

    private void submitAdd() {
        String name = addBuffer.trim();
        addBuffer = "";
        if (name.isEmpty()) { LeatherNetworkClient.feedback("Type a name to add first.", false); return; }
        LeatherNetworkClient n = netOrWarn();
        if (n == null) return;
        n.sendFriendRequest(name);
    }

    private void submitMessage() {
        String msg = composer.trim();
        composer = "";
        if (msg.isEmpty() || convoKey == null) return;
        chatScroll.reset();
        LeatherNetworkClient n = netOrWarn();
        if (n != null) n.sendMessage(convoKey, msg);
    }
}
