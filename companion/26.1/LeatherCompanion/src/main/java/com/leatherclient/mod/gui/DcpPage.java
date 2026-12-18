package com.leatherclient.mod.gui;

import com.leatherclient.mod.dcp.DcpClient;
import com.leatherclient.mod.dcp.DcpLink;
import com.leatherclient.mod.util.UiRender;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

// DogeGage Chat inside the Leather menu's NanoVG frame: Friends and Bundles tabs on the left, the open
// conversation on the right (history with scroll + "older" paging, sender names in bundles, composer).
// It only reads DcpClient's snapshots - all network/crypto work happens on DcpClient's own thread.
public class DcpPage {

    private static final int CARD = MenuTheme.CARD;
    private static final int ROW = MenuTheme.CARD_HOVER;
    private static final int ROW_SEL = MenuTheme.CONTROL;
    private static final int INPUT = MenuTheme.INPUT;
    private static final int ACCENT = MenuTheme.ACCENT;
    private static final int TEXT = MenuTheme.TEXT;
    private static final int TEXT2 = MenuTheme.TEXT2;
    private static final int MUTED = MenuTheme.MUTED;
    private static final int BUBBLE_IN = MenuTheme.CONTROL;
    private static final int BUBBLE_OUT = MenuTheme.BUBBLE_OUT;
    private static final int DANGER = MenuTheme.DANGER;
    private static final float FS = 8.5f;
    private static final float FS_SM = 7.5f;
    private static final int MAX_LINES = 14;

    private static final Object UNLINK_KEY = new Object(), ATTACH_KEY = new Object(), SEND_KEY = new Object(), LATEST_KEY = new Object();
    private static final int[] AVATAR_PALETTE = {0xFF3B82F6, 0xFF8B5CF6, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899, 0xFF06B6D4};

    private static final class Wrapped {
        final List<String> lines;
        final int bubbleW;
        Wrapped(List<String> lines, int bubbleW) { this.lines = lines; this.bubbleW = bubbleW; }
    }
    private final Map<DcpClient.Msg, Wrapped> wrapCache = new IdentityHashMap<>();
    private int wrapCacheWidth = -1;

    private final SmoothScroll listScroll = new SmoothScroll();
    private final SmoothScroll chatScroll = new SmoothScroll();
    private final Anim.Group fx = new Anim.Group();

    private boolean bundlesTab = false;
    private String selected = null;     // chat id (friend id or bundle id)
    private String composer = "";
    private boolean composerFocused = false;
    private String search = "";
    private boolean searchFocused = false;
    private int leftX, leftY, leftW, leftH, rightX, rightY, rightW, rightH;

    private final List<int[]> rowHits = new ArrayList<>();
    private final List<String> rowIds = new ArrayList<>();
    private int composerX, composerY, composerW, composerH, sendX, sendW;
    private int searchX, searchY, searchW, searchH;
    private int unlinkX, unlinkY, unlinkW, unlinkH;
    private int tabFriendsX, tabBundlesX, tabY, tabW, tabH;

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    public void render(int x, int y, int w, int h, int mouseX, int mouseY) {
        rowHits.clear(); rowIds.clear();
        DcpClient.touch();

        // Unlink (top right) - local unlink; revoking the device on DCP is done at chat.dogegage.com/linkmc.
        String name = DcpLink.accountName();
        unlinkW = 56; unlinkH = 18; unlinkX = x + w - unlinkW; unlinkY = y - 34;
        boolean uh = hit(mouseX, mouseY, unlinkX, unlinkY, unlinkW, unlinkH);
        UiRender.roundedRect(unlinkX, unlinkY, unlinkW, unlinkH, 5, fx.color(UNLINK_KEY, uh, ROW_SEL, MenuTheme.CONTROL_HOVER));
        UiRender.textCentered("Unlink", unlinkX + unlinkW / 2f, unlinkY + unlinkH / 2f, TEXT, FS_SM);
        if (name != null) {
            String who = "Signed in as " + name;
            UiRender.text(who, unlinkX - 10 - UiRender.width(who, FS_SM), unlinkY + 5, MUTED, FS_SM);
        }

        if (!DcpClient.ready()) {
            UiRender.roundedRect(x, y, w, h, 8, CARD);
            String err = DcpClient.error();
            UiRender.text(err.isEmpty() ? "Connecting to DogeGage Chat…" : err, x + 14, y + 14, err.isEmpty() ? TEXT2 : DANGER, FS);
            if (!err.isEmpty()) UiRender.text("Retrying automatically.", x + 14, y + 30, MUTED, FS_SM);
            return;
        }

        int gap = 10;
        int lw = (int) ((w - gap) * 0.38f);
        leftX = x; leftY = y; leftW = lw; leftH = h;
        rightX = x + lw + gap; rightY = y; rightW = w - gap - lw; rightH = h;
        renderList(mouseX, mouseY);
        renderChat(mouseX, mouseY);
    }

    // left: friends / bundles

    private void renderList(int mouseX, int mouseY) {
        int x = leftX, y = leftY, w = leftW, h = leftH;
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        int pad = 10, cx = x + pad, cw = w - pad * 2;

        tabY = y + pad; tabH = 20; tabW = (cw - 6) / 2; tabFriendsX = cx; tabBundlesX = cx + tabW + 6;
        pill(tabFriendsX, tabY, tabW, tabH, "Friends", !bundlesTab, mouseX, mouseY);
        pill(tabBundlesX, tabY, tabW, tabH, "Bundles", bundlesTab, mouseX, mouseY);

        searchX = cx; searchY = tabY + tabH + 8; searchW = cw; searchH = 20;
        UiRender.roundedRect(searchX, searchY, searchW, searchH, 5, INPUT);
        if (searchFocused || !search.isEmpty()) UiRender.text(UiRender.fitTail(search + (searchFocused ? "_" : ""), searchW - 14, FS), searchX + 7, searchY + 6, TEXT, FS);
        else UiRender.text(bundlesTab ? "Search bundles" : "Search friends", searchX + 7, searchY + 6, MUTED, FS);

        int top = searchY + searchH + 8, bottom = y + h - pad;
        boolean inView = mouseY >= top && mouseY <= bottom;
        listScroll.tick();
        UiRender.scissor(x, top, w, bottom - top);
        UiRender.pushOffset(-listScroll.frac());
        String q = search.trim().toLowerCase();
        List<DcpClient.Chat> chats = bundlesTab ? DcpClient.bundles() : DcpClient.friends();
        int ry = top - listScroll.offset(), shown = 0;
        for (DcpClient.Chat c : chats) {
            if (!q.isEmpty() && !c.name.toLowerCase().contains(q)) continue;
            shown++;
            int rh = 36;
            if (ry + rh >= top - 1 && ry <= bottom + 1) {
                boolean sel = c.id.equals(selected);
                boolean hover = inView && hit(mouseX, mouseY, cx, ry, cw, rh);
                float ht = fx.value(c.id, hover && !sel);
                if (sel) UiRender.roundedRect(cx, ry, cw, rh, 6, ROW_SEL);
                else if (ht > 0f) UiRender.roundedRect(cx, ry, cw, rh, 6, Anim.fade(ROW, ht));
                avatar(cx + 5, ry + 6, 24, c);
                if (!c.group) { // presence dot
                    UiRender.roundedRect(cx + 5 + 24 - 8, ry + 6 + 24 - 8, 9, 9, 4.5f, sel ? ROW_SEL : CARD);
                    UiRender.roundedRect(cx + 5 + 24 - 7, ry + 6 + 24 - 7, 7, 7, 3.5f, statusColor(c.status));
                }
                String nm = UiRender.fit(c.name, cw - 36 - 30, FS);
                UiRender.text(nm, cx + 36, ry + 8, TEXT, FS);
                int tx = cx + 36 + UiRender.width(nm, FS) + 6;
                if (c.streak > 0 && tx < cx + cw - 30) streakBadge(tx, ry + 7, c.streak, c.streakAtRisk);
                String last = lastPreview(c);
                UiRender.text(UiRender.fit(last, cw - 36 - 24, FS_SM), cx + 36, ry + 21, MUTED, FS_SM);
                int u = DcpClient.unread(c.id);
                if (u > 0) {
                    String b = u > 9 ? "9+" : String.valueOf(u);
                    int bw = UiRender.width(b, FS_SM) + 8;
                    UiRender.roundedRect(cx + cw - bw - 4, ry + 9, bw, 12, 6, ACCENT);
                    UiRender.textCentered(b, cx + cw - bw / 2f - 4, ry + 15, MenuTheme.ON_ACCENT, FS_SM);
                }
                if (ry + rh > top && ry < bottom) { rowHits.add(new int[]{cx, Math.max(ry, top), cw, Math.min(ry + rh, bottom) - Math.max(ry, top)}); rowIds.add(c.id); }
            }
            ry += rh + 2;
        }
        if (shown == 0) UiRender.text(chats.isEmpty() ? (bundlesTab ? "No bundles yet." : "No DogeGage friends yet.") : "No matches.", cx, top + 2, MUTED, FS);
        UiRender.restoreScale();
        UiRender.clearScissor();
        listScroll.setMax((ry + listScroll.offset()) - bottom);
        listScroll.drawBar(x + w - 5, top + 2, bottom - top - 4, false);
    }

    private static String lastPreview(DcpClient.Chat c) {
        List<DcpClient.Msg> l = DcpClient.messages(c.id);
        if (l.isEmpty()) return c.custom != null ? c.custom : "";
        DcpClient.Msg m = l.get(l.size() - 1);
        String t = m.text == null ? "" : m.text.replace('\n', ' ');
        return c.group && !m.mine && !m.senderName.isEmpty() ? m.senderName + ": " + t : t;
    }

    private void pill(int x, int y, int w, int h, String label, boolean active, int mouseX, int mouseY) {
        boolean hover = hit(mouseX, mouseY, x, y, w, h);
        UiRender.roundedRect(x, y, w, h, h / 2f, active ? ACCENT : fx.color("tab:" + label, hover, ROW, ROW_SEL));
        UiRender.textCentered(label, x + w / 2f, y + h / 2f, active ? MenuTheme.ON_ACCENT : TEXT, FS);
    }

    // right: conversation

    private void renderChat(int mouseX, int mouseY) {
        int x = rightX, y = rightY, w = rightW, h = rightH;
        UiRender.roundedRect(x, y, w, h, 8, CARD);
        int pad = 10;
        DcpClient.Chat chat = selected == null ? null : DcpClient.find(selected);
        if (chat != null) DcpClient.viewing(chat.id);
        if (chat == null) {
            UiRender.text("Select a chat to start talking", x + pad, y + h / 2 - 4, MUTED, FS);
            return;
        }
        avatar(x + pad, y + pad, 24, chat);
        UiRender.text(UiRender.fit(chat.name, w - pad * 2 - 32 - (chat.streak > 0 ? 44 : 0), FS), x + pad + 32, y + pad + 3, TEXT, FS);
        String sub = chat.group ? chat.members.size() + " members" + (chat.viewOnly ? " · announcements" : "") : "leatherclient".equals(chat.activity) ? "Playing LeatherClient" : (chat.status == null ? "" : chat.status);
        UiRender.text(UiRender.fit(sub, w - pad * 2 - 32 - (chat.streak > 0 ? 44 : 0), FS_SM), x + pad + 32, y + pad + 15, MUTED, FS_SM);
        if (chat.streak > 0) streakBadge(x + w - pad - 40, y + pad + 6, chat.streak, chat.streakAtRisk);
        int divY = y + pad + 30;
        UiRender.fill(x + pad, divY, w - pad * 2, 1, MenuTheme.DIVIDER);

        // Composer (or a notice when this bundle is announcement-only for me)
        composerH = 26; composerY = y + h - composerH - 8;
        sendW = 42; sendX = x + w - pad - sendW;
        composerX = x + pad; composerW = w - pad * 2 - sendW - 6;
        attachW = chat.canPost ? 24 : 0; attachX = composerX;
        if (chat.canPost) { composerX += attachW + 4; composerW -= attachW + 4; }
        if (!chat.canPost) {
            composerW = w - pad * 2; sendW = 0;
            UiRender.roundedRect(composerX, composerY, composerW, composerH, 6, INPUT);
            UiRender.textCentered("Only admins can post in this bundle", composerX + composerW / 2f, composerY + composerH / 2f, MUTED, FS_SM);
        } else {
            boolean ah = hit(mouseX, mouseY, attachX, composerY, attachW, composerH);
            UiRender.roundedRect(attachX, composerY, attachW, composerH, 6, fx.color(ATTACH_KEY, ah, ROW_SEL, MenuTheme.CONTROL_HOVER));
            com.leatherclient.mod.util.UiIcons.plus(attachX + attachW / 2f, composerY + composerH / 2f, 11f, TEXT);
            UiRender.roundedRect(composerX, composerY, composerW, composerH, 6, INPUT);
            int maxW = composerW - 16;
            if (composerFocused || !composer.isEmpty()) UiRender.text(UiRender.fitTail(composer + (composerFocused ? "_" : ""), maxW, FS), composerX + 8, composerY + 9, TEXT, FS);
            else UiRender.text(UiRender.fit("Message " + chat.name, maxW, FS), composerX + 8, composerY + 9, MUTED, FS);
            boolean sh = hit(mouseX, mouseY, sendX, composerY, sendW, composerH);
            UiRender.roundedRect(sendX, composerY, sendW, composerH, 6, fx.color(SEND_KEY, sh, ACCENT, MenuTheme.ACCENT_HOVER));
            UiRender.textCentered("Send", sendX + sendW / 2f, composerY + composerH / 2f, MenuTheme.ON_ACCENT, FS);
        }

        if (notice != null && System.currentTimeMillis() < noticeUntil) UiRender.text(notice, x + pad, composerY - 11, DANGER, FS_SM);

        // Messages: newest at the bottom, scrolled up smoothly by chatScroll (fromBottom = true).
        int top = divY + 8, bottom = composerY - 8;
        int viewH = bottom - top;
        int maxBubble = w - pad * 2 - 40;
        List<DcpClient.Msg> msgs = DcpClient.messages(chat.id);
        chatScroll.tick();
        UiRender.scissor(x + pad, top, w - pad * 2, viewH);
        UiRender.pushOffset(chatScroll.frac());
        int by = bottom + chatScroll.offset();
        for (int i = msgs.size() - 1; i >= 0; i--) {
            DcpClient.Msg m = msgs.get(i);
            boolean label = chat.group && !m.mine && !m.senderName.isEmpty();
            if (m.att != null && m.att.isImage()) {
                String key = "dcpatt:" + m.att.id;
                boolean nearView = by >= top - 200 && by - 140 <= bottom + 200;
                int img = nearView ? UiRender.asyncImage(key, () -> DcpClient.fetchAttachment(m.att)) : -1;
                int[] sz = img >= 0 ? UiRender.imageSize(img) : null;
                if (!nearView || sz != null || !UiRender.imageFailed(key)) {
                    int iw = 120, ih = 70; // placeholder while loading / offscreen
                    if (sz != null) {
                        float sc = Math.min(Math.min(maxBubble - 16, 200) / (float) sz[0], 140f / sz[1]);
                        sc = Math.min(sc, 1f);
                        iw = Math.max(24, Math.round(sz[0] * sc)); ih = Math.max(24, Math.round(sz[1] * sc));
                    }
                    int itemBottom = by;
                    int boxY = by - ih;
                    int itemTop = boxY - (label ? 10 : 0) - 6;
                    if (itemBottom >= top - 1 && itemTop <= bottom + 1) {
                        int ix = m.mine ? (x + w - pad - iw) : (x + pad);
                        if (sz != null) UiRender.image(img, ix, boxY, iw, ih, 7);
                        else { UiRender.roundedRect(ix, boxY, iw, ih, 7, BUBBLE_IN); UiRender.textCentered("Loading image…", ix + iw / 2f, boxY + ih / 2f, MUTED, FS_SM); }
                        if (label) UiRender.text(m.senderName, ix + 2, boxY - 10, TEXT2, 6.5f);
                    }
                    by = itemTop;
                    continue;
                }
                // undecodable (e.g. WebP/video) or expired: fall through to the text bubble "[Attachment] name"
            }
            Wrapped wr = cachedWrap(m, maxBubble - 16);
            int bh = wr.lines.size() * 11 + 9;
            int itemBottom = by;
            int boxY = by - bh;
            int itemTop = boxY - (label ? 10 : 0) - 6;
            if (itemBottom >= top - 1 && itemTop <= bottom + 1) {
                int bx = m.mine ? (x + w - pad - wr.bubbleW) : (x + pad);
                boolean failed = "failed".equals(m.delivery);
                UiRender.roundedRect(bx, boxY, wr.bubbleW, bh, 7, m.mine ? (failed ? 0xFF7F1D1D : BUBBLE_OUT) : BUBBLE_IN);
                int fg = m.mine ? (failed ? TEXT : MenuTheme.BUBBLE_OUT_TEXT) : TEXT;
                if ("sending".equals(m.delivery)) fg = MenuTheme.MUTED;
                for (int l = 0; l < wr.lines.size(); l++) UiRender.text(wr.lines.get(l), bx + 8, boxY + 5 + l * 11, fg, FS);
                if (failed) UiRender.text("Failed to send", bx, boxY + bh + 1, DANGER, 6.5f);
                if (label) UiRender.text(m.senderName, bx + 2, boxY - 10, TEXT2, 6.5f);
            }
            by = itemTop;
        }
        int totalH = (bottom + chatScroll.offset()) - by;
        chatScroll.setMax(totalH - viewH);
        // reached near the oldest loaded message: fetch an earlier page
        if (by > top - 40 && DcpClient.hasOlder(chat.id)) DcpClient.loadOlder(chat.id);
        UiRender.restoreScale();
        UiRender.clearScissor();
        chatScroll.drawBar(x + w - 5, top + 2, viewH - 4, true);
        if (chatScroll.target() > 24f) {
            String back = "Latest";
            int bw = UiRender.width(back, FS_SM) + 26, bx = x + w - pad - bw - 6, byy = bottom - 20;
            boolean bh = hit(mouseX, mouseY, bx, byy, bw, 16);
            UiRender.roundedRect(bx, byy, bw, 16, 8, fx.color(LATEST_KEY, bh, ACCENT, MenuTheme.ACCENT_HOVER));
            com.leatherclient.mod.util.UiIcons.arrowDown(bx + 10, byy + 8, 8f, MenuTheme.ON_ACCENT);
            UiRender.textCentered(back, bx + bw / 2f + 5, byy + 8, MenuTheme.ON_ACCENT, FS_SM);
            latestX = bx; latestY = byy; latestW = bw;
        } else latestW = 0;
    }

    private int latestX, latestY, latestW;
    private int attachX, attachW;
    private String notice = null;
    private long noticeUntil = 0;

    private Wrapped cachedWrap(DcpClient.Msg m, int maxWidth) {
        if (maxWidth != wrapCacheWidth || wrapCache.size() > 2048) {
            wrapCache.clear();
            wrapCacheWidth = maxWidth;
        }
        Wrapped wr = wrapCache.get(m);
        if (wr != null) return wr;
        List<String> lines = wrap(m.text, maxWidth);
        int bw = 16;
        for (String ln : lines) bw = Math.max(bw, UiRender.width(ln, FS) + 16);
        wr = new Wrapped(lines, bw);
        wrapCache.put(m, wr);
        return wr;
    }

    private static List<String> wrap(String text, int maxWidth) {
        List<String> out = new ArrayList<>();
        if (text != null && text.length() > 1500) text = text.substring(0, 1500); // belt and braces (DcpClient already caps)
        for (String para : (text == null ? "" : text).split("\n", -1)) {
            String line = "";
            if (out.size() >= MAX_LINES) break;
            for (String word : para.split(" ", -1)) {
                if (out.size() >= MAX_LINES) break;
                String test = line.isEmpty() ? word : line + " " + word;
                if (UiRender.width(test, FS) <= maxWidth) { line = test; continue; }
                if (!line.isEmpty()) out.add(line);
                line = word;
                while (UiRender.width(line, FS) > maxWidth && line.length() > 1 && out.size() < MAX_LINES) { // hard-break very long words
                    int cut = line.length() - 1;
                    while (cut > 1 && UiRender.width(line.substring(0, cut), FS) > maxWidth) cut--;
                    out.add(line.substring(0, cut));
                    line = line.substring(cut);
                }
            }
            out.add(line);
        }
        if (out.size() > MAX_LINES) { out = new ArrayList<>(out.subList(0, MAX_LINES)); out.set(MAX_LINES - 1, out.get(MAX_LINES - 1) + "…"); }
        return out;
    }

    // visuals

    private static int statusColor(String status) {
        String s = status == null ? "" : status.toLowerCase();
        if (s.contains("online")) return MenuTheme.ONLINE;
        if (s.contains("idle") || s.contains("away")) return MenuTheme.WARNING;
        if (s.contains("dnd") || s.contains("busy") || s.contains("disturb")) return MenuTheme.DANGER;
        return MenuTheme.DISABLED;
    }

    // Profile picture / bundle icon when it can be loaded, otherwise a coloured tile with the first letter.
    private void avatar(int x, int y, int s, DcpClient.Chat c) {
        String url = c.group ? DcpClient.mediaUrl(c.icon) : c.avatarUrl;
        if (url != null) {
            int img = UiRender.remoteImage("dcp:" + c.id, url);
            if (img >= 0) { UiRender.image(img, x, y, s, s, Math.max(3, s / 5f)); return; }
        }
        UiRender.roundedRect(x, y, s, s, Math.max(3, s / 5f), AVATAR_PALETTE[Math.floorMod(c.id.hashCode(), AVATAR_PALETTE.length)]);
        String letter = c.name != null && !c.name.isEmpty() ? new String(Character.toChars(c.name.codePointAt(0))).toUpperCase() : "?";
        UiRender.textCentered(letter, x + s / 2f, y + s / 2f, TEXT, FS);
    }

    // Streak flame (drawn from shapes - the UI font has no emoji) + day count; dimmed red when it's at risk.
    private void streakBadge(int x, int y, int count, boolean atRisk) {
        // DCP's own streak icon (chat.dogegage.com/streak/fire.png); the drawn flame below is the fallback while it loads
        int fire = UiRender.remoteImage("dcp:streak-fire", "https://chat.dogegage.com/streak/fire.png");
        if (fire >= 0) {
            UiRender.image(fire, x - 1, y - 1, 12, 12, 0f, atRisk ? 0.55f : 1f);
            UiRender.text(String.valueOf(count), x + 13, y + 2, atRisk ? MenuTheme.DANGER : MenuTheme.ACCENT, FS_SM);
            return;
        }
        int outer = atRisk ? 0xFFEF4444 : 0xFFF97316, inner = atRisk ? 0xFFFCA5A5 : 0xFFFBBF24;
        UiRender.roundedRect(x + 2, y, 4, 7, 2, outer);          // tip
        UiRender.roundedRect(x, y + 3, 8, 8, 4, outer);          // body
        UiRender.roundedRect(x + 2, y + 6, 4, 5, 2, inner);      // core
        UiRender.text(String.valueOf(count), x + 11, y + 2, outer, FS_SM);
    }

    // input

    public boolean scrolled(double mx, double my, double amount) {
        int x = (int) mx, y = (int) my;
        if (hit(x, y, leftX, leftY, leftW, leftH)) {
            listScroll.wheel(amount);
            return true;
        }
        if (hit(x, y, rightX, rightY, rightW, rightH) && selected != null) {
            chatScroll.by((float) amount * SmoothScroll.STEP);
            return true;
        }
        return false;
    }

    public boolean mouseClicked(double mx, double my, int button) {
        int x = (int) mx, y = (int) my;
        if (hit(x, y, unlinkX, unlinkY, unlinkW, unlinkH)) {
            DcpLink.unlink();
            DcpClient.reset();
            selected = null;
            com.leatherclient.mod.network.LeatherNetworkClient.feedback("Unlinked DogeGage Chat.", true);
            return true;
        }
        if (hit(x, y, tabFriendsX, tabY, tabW, tabH)) { bundlesTab = false; listScroll.reset(); return true; }
        if (hit(x, y, tabBundlesX, tabY, tabW, tabH)) { bundlesTab = true; listScroll.reset(); return true; }
        if (hit(x, y, searchX, searchY, searchW, searchH)) { searchFocused = true; composerFocused = false; return true; }
        if (latestW > 0 && hit(x, y, latestX, latestY, latestW, 16)) { chatScroll.setTarget(0f); return true; }
        DcpClient.Chat chat = selected == null ? null : DcpClient.find(selected);
        if (chat != null && chat.canPost && attachW > 0 && hit(x, y, attachX, composerY, attachW, composerH)) { pickFile(chat); return true; }
        if (chat != null && chat.canPost && hit(x, y, sendX, composerY, sendW, composerH)) { submit(); return true; }
        if (chat != null && chat.canPost && hit(x, y, composerX, composerY, composerW, composerH)) { composerFocused = true; searchFocused = false; return true; }
        for (int i = 0; i < rowHits.size(); i++) {
            int[] r = rowHits.get(i);
            if (hit(x, y, r[0], r[1], r[2], r[3])) {
                selected = rowIds.get(i);
                chatScroll.reset();
                composerFocused = true; searchFocused = false;
                DcpClient.open(selected);
                return true;
            }
        }
        composerFocused = false; searchFocused = false;
        return false;
    }

    public boolean charTyped(char chr) {
        if (chr < 32 || chr == 127) return false;
        if (searchFocused) { search += chr; listScroll.reset(); return true; }
        if (composerFocused && composer.length() < 2000) { composer += chr; return true; }
        return false;
    }

    public boolean keyPressed(int keyCode) {
        if (searchFocused && keyCode == GLFW.GLFW_KEY_BACKSPACE && !search.isEmpty()) { search = trimLast(search); listScroll.reset(); return true; }
        if (composerFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !composer.isEmpty()) { composer = trimLast(composer); return true; }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { submit(); return true; }
        }
        return false;
    }

    // Backspace removes a whole character (an emoji is two chars).
    private static String trimLast(String s) {
        int n = s.length();
        int cut = n >= 2 && Character.isLowSurrogate(s.charAt(n - 1)) && Character.isHighSurrogate(s.charAt(n - 2)) ? n - 2 : n - 1;
        return s.substring(0, cut);
    }

    // Native file picker (tinyfd) on its own thread so the game doesn't freeze while it's open.
    private void pickFile(DcpClient.Chat chat) {
        final String id = chat.id, name = chat.name;
        Thread t = new Thread(() -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filters = stack.mallocPointer(6);
                for (String f : new String[]{"*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.mp4"}) filters.put(stack.UTF8(f));
                filters.flip();
                String path = TinyFileDialogs.tinyfd_openFileDialog("Send to " + name, "", filters, "Images and videos", false);
                if (path == null || path.isEmpty()) return;
                String err = DcpClient.sendAttachment(id, java.nio.file.Paths.get(path));
                if (err != null) { notice = err; noticeUntil = System.currentTimeMillis() + 6000; }
            } catch (Throwable e) {
                notice = "Couldn't open the file picker. Use /dogegage dcp send <name> <file> instead.";
                noticeUntil = System.currentTimeMillis() + 6000;
            }
        }, "Leather-FilePick");
        t.setDaemon(true);
        t.start();
    }

    private void submit() {
        String msg = composer.trim();
        composer = "";
        if (!msg.isEmpty() && selected != null) { DcpClient.send(selected, msg); chatScroll.reset(); }
    }
}
