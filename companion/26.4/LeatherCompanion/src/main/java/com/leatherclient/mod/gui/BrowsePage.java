package com.leatherclient.mod.gui;

import com.leatherclient.mod.browse.BrowseIcons;
import com.leatherclient.mod.browse.BrowseKind;
import com.leatherclient.mod.browse.BrowseState;
import com.leatherclient.mod.browse.Modrinth;
import com.leatherclient.mod.util.UiIcons;
import com.leatherclient.mod.util.UiRender;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Leather Browse: search Modrinth for resource packs and shaders and install them into this game folder.
// Drawn in the Leather menu's NanoVG frame like the other pages. Network/IO lives in BrowseState and runs on its
// own threads; this class only reads snapshots, so a slow Modrinth never stalls the frame.
public class BrowsePage {

    private static final float FS = 8.5f;
    private static final float FS_SM = 7.5f;
    private static final float FS_TITLE = 9.5f;
    private static final int PAGE = 20;
    private static final int ROW_H = 46, ROW_GAP = 6;

    private BrowseKind kind = BrowseKind.PACKS;
    private String query = "";
    private boolean searchFocused = false;
    private long typedAt = 0;          // last keystroke; the search fires once typing pauses
    private boolean dirty = true;

    // Results are kept per kind too, so flipping tabs doesn't throw away what you were looking at.
    private final Map<BrowseKind, Results> results = new ConcurrentHashMap<>();

    private static final BrowseKind[] KINDS = BrowseKind.values();
    private static final Object MORE_KEY = new Object();

    private final SmoothScroll scroll = new SmoothScroll();
    private final Anim.Group fx = new Anim.Group();
    private int listX, listY, listW, listH;
    private int searchX, searchY, searchW, searchH;
    private int moreX, moreY, moreW, moreH;
    private final int[][] tabHits = new int[KINDS.length][4];
    private final List<int[]> actionHits = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private String toast = null;
    private long toastAt = 0;

    private static final class Results {
        volatile List<Modrinth.Hit> hits = List.of();
        volatile int total = 0;
        volatile boolean loading = false;
        volatile String error = null;
        volatile int seq = 0;
        String query = null;
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private Results res() { return results.computeIfAbsent(kind, k -> new Results()); }

    public void render(int x, int y, int w, int h, int mouseX, int mouseY) {
        actionHits.clear(); actions.clear();
        BrowseState.scanOnce(kind);
        Results r = res();
        if (dirty && System.currentTimeMillis() - typedAt > 350) { dirty = false; if (!query.trim().equals(r.query)) search(false); }
        if (r.query == null && !r.loading) search(false);

        // Kind tabs, then installed / restart status on the right.
        int tx = x, ty = y, th = 20;
        for (BrowseKind k : KINDS) {
            int tw = UiRender.width(k.label, FS) + 22;
            boolean sel = k == kind, hv = hit(mouseX, mouseY, tx, ty, tw, th);
            UiRender.roundedRect(tx, ty, tw, th, 6, sel ? MenuTheme.ACCENT : fx.color(k, hv, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            UiRender.textCentered(k.label, tx + tw / 2f, ty + th / 2f, sel ? MenuTheme.ON_ACCENT : MenuTheme.TEXT, FS);
            int[] tb = tabHits[k.ordinal()];
            tb[0] = tx; tb[1] = ty; tb[2] = tw; tb[3] = th;
            tx += tw + 6;
        }
        String status = statusLine();
        UiRender.text(UiRender.fit(status, Math.max(0, x + w - tx - 10), FS_SM), x + w - Math.min(UiRender.width(status, FS_SM), x + w - tx - 10), ty + 7,
                MenuTheme.MUTED, FS_SM);

        // Search box.
        searchX = x; searchY = ty + th + 10; searchW = w; searchH = 22;
        UiRender.roundedRect(searchX, searchY, searchW, searchH, 6, MenuTheme.INPUT);
        if (searchFocused) UiRender.roundedOutline(searchX, searchY, searchW, searchH, 6, 1, MenuTheme.ACCENT, 0);
        UiIcons.search(searchX + 12, searchY + searchH / 2f, 9, MenuTheme.MUTED);
        String shown = query.isEmpty() && !searchFocused ? "Search " + kind.label.toLowerCase() + " on Modrinth" : query + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        UiRender.text(UiRender.fitTail(shown, searchW - 34, FS), searchX + 24, searchY + 7, query.isEmpty() && !searchFocused ? MenuTheme.MUTED : MenuTheme.TEXT, FS);

        // Results.
        listX = x; listY = searchY + searchH + 10; listW = w; listH = y + h - listY;
        scroll.tick();
        UiRender.scissor(listX, listY, listW, listH);
        UiRender.pushOffset(-scroll.frac());
        int ry = listY - scroll.offset();
        List<Modrinth.Hit> hits = r.hits;
        for (Modrinth.Hit hItem : hits) {
            if (ry + ROW_H >= listY - 1 && ry <= listY + listH + 1) row(hItem, listX, ry, listW, mouseX, mouseY);
            ry += ROW_H + ROW_GAP;
        }
        moreW = 0;
        if (r.loading) {
            UiRender.textCentered(hits.isEmpty() ? "Searching Modrinth..." : "Loading more...", listX + listW / 2f, ry + 12, MenuTheme.TEXT2, FS);
            ry += 26;
        } else if (r.error != null) {
            UiRender.textCentered(UiRender.fit(r.error, listW - 20, FS), listX + listW / 2f, ry + 12, MenuTheme.DANGER, FS);
            ry += 26;
        } else if (hits.isEmpty() && r.query != null) {
            UiRender.textCentered("Nothing for " + (Modrinth.GAME_VERSION.isEmpty() ? "this version" : Modrinth.GAME_VERSION) + " matches that.", listX + listW / 2f, ry + 12, MenuTheme.TEXT2, FS);
            ry += 26;
        } else if (hits.size() < r.total) {
            moreW = 110; moreH = 22; moreX = listX + (listW - moreW) / 2; moreY = ry + 2;
            boolean hv = hit(mouseX, mouseY, moreX, moreY, moreW, moreH) && mouseY >= listY && mouseY <= listY + listH;
            UiRender.roundedRect(moreX, moreY, moreW, moreH, 6, fx.color(MORE_KEY, hv, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            UiRender.textCentered("Load more", moreX + moreW / 2f, moreY + moreH / 2f, MenuTheme.TEXT, FS);
            ry += moreH + 8;
        }
        UiRender.restoreScale();
        UiRender.clearScissor();
        scroll.setMax(ry + scroll.offset() - listY - listH);
        scroll.drawBar(listX + listW - 3, listY + 2, listH - 4, false);

        if (toast != null && System.currentTimeMillis() - toastAt < 2500) {
            int tw2 = UiRender.width(toast, FS) + 24;
            UiRender.roundedRect(x + (w - tw2) / 2, y + h - 30, tw2, 22, 6, MenuTheme.CONTROL);
            UiRender.textCentered(toast, x + w / 2f, y + h - 19, MenuTheme.TEXT, FS);
        }
    }

    private void row(Modrinth.Hit p, int x, int y, int w, int mouseX, int mouseY) {
        boolean inView = mouseY >= listY && mouseY <= listY + listH;
        boolean hover = inView && hit(mouseX, mouseY, x, y, w, ROW_H);
        UiRender.roundedRect(x, y, w, ROW_H, 8, fx.color(p.id(), hover, MenuTheme.CARD, MenuTheme.CARD_HOVER));

        int icon = 32, ix = x + 7, iy = y + (ROW_H - icon) / 2;
        int img = p.iconUrl().isEmpty() ? -1 : UiRender.asyncImage("browse:" + p.id(), () -> BrowseIcons.load(p.iconUrl()));
        if (img > 0) UiRender.image(img, ix, iy, icon, icon, 6);
        else { // lettered tile while loading, or when there's no icon
            UiRender.roundedRect(ix, iy, icon, icon, 6, MenuTheme.ACCENT_TINT);
            String letter = p.title().isEmpty() ? "?" : p.title().substring(0, 1).toUpperCase();
            UiRender.textCentered(letter, ix + icon / 2f, iy + icon / 2f, MenuTheme.ACCENT, 14f);
        }

        // Action area on the right: Install, progress, Installed/Remove, or Retry.
        int bw = 74, bh = 22, bx = x + w - bw - 10, by = y + (ROW_H - bh) / 2;
        action(p, bx, by, bw, bh, mouseX, mouseY, inView);

        int tx = ix + icon + 10, tw = bx - tx - 10;
        String meta = "by " + p.author() + "  ·  " + compact(p.downloads()) + " downloads";
        String title = UiRender.fit(p.title(), tw, FS_TITLE);
        UiRender.text(title, tx, y + 8, MenuTheme.TEXT, FS_TITLE);
        int titleW = UiRender.width(title, FS_TITLE);
        if (titleW + 12 < tw) UiRender.text(UiRender.fit(meta, tw - titleW - 12, FS_SM), tx + titleW + 10, y + 9, MenuTheme.MUTED, FS_SM);
        UiRender.text(UiRender.fit(p.description(), tw, FS_SM), tx, y + 26, MenuTheme.TEXT2, FS_SM);
    }

    private void action(Modrinth.Hit p, int bx, int by, int bw, int bh, int mouseX, int mouseY, boolean inView) {
        boolean hv = inView && hit(mouseX, mouseY, bx, by, bw, bh);
        BrowseState.Job job = BrowseState.job(kind, p.id());
        boolean installed = BrowseState.installed(kind, p.id());
        if (job != null && job.active()) {
            UiRender.roundedRect(bx, by, bw, bh, 6, MenuTheme.CONTROL);
            float f = job.status == BrowseState.Status.QUEUED ? 0f : job.progress();
            if (f > 0) UiRender.roundedRect(bx, by, Math.max(8, (int) (bw * f)), bh, 6, MenuTheme.ACCENT);
            String label = job.status == BrowseState.Status.QUEUED ? "Queued" : Math.round(f * 100) + "%";
            UiRender.textCentered(label, bx + bw / 2f, by + bh / 2f, f > 0.5f ? MenuTheme.ON_ACCENT : MenuTheme.TEXT, FS_SM);
            return;
        }
        if (job != null && job.status == BrowseState.Status.FAILED) {
            UiRender.roundedRect(bx, by, bw, bh, 6, fx.color("act:" + p.id(), hv, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            UiRender.textCentered("Retry", bx + bw / 2f, by + bh / 2f, MenuTheme.DANGER, FS);
            String why = UiRender.fit(job.message, 160, FS_SM);
            UiRender.text(why, bx + bw - UiRender.width(why, FS_SM), by + bh + 2, MenuTheme.DANGER, FS_SM);
            addAction(bx, by, bw, bh, () -> { BrowseState.dismiss(kind, p.id()); BrowseState.install(kind, p.id(), p.title()); });
            return;
        }
        if (installed) {
            boolean justNow = job != null && job.status == BrowseState.Status.DONE;
            if (hv && !justNow) {
                UiRender.roundedRect(bx, by, bw, bh, 6, MenuTheme.DANGER);
                UiRender.textCentered("Remove", bx + bw / 2f, by + bh / 2f, 0xFFFFFFFF, FS);
                addAction(bx, by, bw, bh, () -> say(BrowseState.remove(kind, p.id())));
            } else {
                UiRender.roundedOutline(bx, by, bw, bh, 6, 1, MenuTheme.ONLINE, MenuTheme.CARD);
                String lbl = "Installed";
                int tw = UiRender.width(lbl, FS_SM);
                float startX = bx + (bw - (8f + 4f + tw)) / 2f;
                UiIcons.check(startX + 4f, by + bh / 2f, 8, MenuTheme.ONLINE);
                UiRender.textCentered(lbl, startX + 12f + tw / 2f, by + bh / 2f, MenuTheme.ONLINE, FS_SM);
            }
            return;
        }
        UiRender.roundedRect(bx, by, bw, bh, 6, fx.color("act:" + p.id(), hv, MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER));
        int itw = UiRender.width("Install", FS);
        float istart = bx + (bw - (8f + 4f + itw)) / 2f;
        UiIcons.arrowDown(istart + 4f, by + bh / 2f, 8, MenuTheme.ON_ACCENT);
        UiRender.textCentered("Install", istart + 12f + itw / 2f, by + bh / 2f, MenuTheme.ON_ACCENT, FS);
        addAction(bx, by, bw, bh, () -> BrowseState.install(kind, p.id(), p.title()));
    }

    private void addAction(int x, int y, int w, int h, Runnable r) {
        actionHits.add(new int[]{x, y, w, h});
        actions.add(r);
    }

    private String statusLine() {
        if (BrowseState.scanning(kind)) return "Checking installed " + kind.label.toLowerCase() + "...";
        String err = BrowseState.scanError(kind);
        if (err != null) return err;
        String base = BrowseState.installedCount(kind) + " installed";
        return base + "  ·  enable from the " + (kind == BrowseKind.PACKS ? "Resource Packs" : "Shader Packs") + " menu";
    }

    private void search(boolean more) {
        Results r = res();
        BrowseKind k = kind;
        String q = query.trim();
        int seq = ++r.seq;
        int offset = more ? r.hits.size() : 0;
        if (!more) { r.query = q; scroll.reset(); }
        r.loading = true;
        r.error = null;
        Thread t = new Thread(() -> {
            try {
                Modrinth.Page page = Modrinth.search(k, q, offset, PAGE);
                if (seq != r.seq) return;
                List<Modrinth.Hit> next = new ArrayList<>(more ? r.hits : List.of());
                next.addAll(page.hits());
                r.hits = List.copyOf(next);
                r.total = page.total();
            } catch (Exception e) {
                if (seq == r.seq) r.error = "Couldn't reach Modrinth: " + e.getMessage();
            } finally {
                if (seq == r.seq) r.loading = false;
            }
        }, "Leather-Browse-Search");
        t.setDaemon(true);
        t.start();
    }

    private void say(String s) {
        if (s == null) return;
        toast = s;
        toastAt = System.currentTimeMillis();
    }

    private static String compact(long n) {
        if (n >= 1_000_000) {
            long t = (n + 50_000) / 100_000;
            return (t / 10) + "." + (t % 10) + "M";
        }
        if (n >= 1_000) {
            long t = (n + 50) / 100;
            return (t / 10) + "." + (t % 10) + "k";
        }
        return Long.toString(n);
    }

    public boolean scrolled(double mx, double my, double amount) {
        if (!hit((int) mx, (int) my, listX, listY, listW, listH)) return false;
        scroll.wheel(amount);
        return true;
    }

    public boolean mouseClicked(double mx, double my, int button) {
        int x = (int) mx, y = (int) my;
        for (BrowseKind k : KINDS) {
            int[] t = tabHits[k.ordinal()];
            if (t != null && hit(x, y, t[0], t[1], t[2], t[3])) {
                if (kind != k) { kind = k; scroll.reset(); dirty = !query.trim().equals(res().query); typedAt = 0; }
                return true;
            }
        }
        if (hit(x, y, searchX, searchY, searchW, searchH)) { searchFocused = true; return true; }
        searchFocused = false;
        if (y < listY || y > listY + listH) return false;
        for (int i = 0; i < actionHits.size(); i++) {
            int[] r = actionHits.get(i);
            if (hit(x, y, r[0], r[1], r[2], r[3])) { actions.get(i).run(); return true; }
        }
        if (moreW > 0 && hit(x, y, moreX, moreY, moreW, moreH) && !res().loading) { search(true); return true; }
        return false;
    }

    public boolean charTyped(char chr) {
        if (!searchFocused || chr < 32 || chr == 127 || query.length() >= 80) return false;
        query += chr;
        typedAt = System.currentTimeMillis();
        dirty = true;
        return true;
    }

    public boolean keyPressed(int keyCode) {
        if (!searchFocused) return false;
        if (keyCode == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
            query = query.substring(0, query.length() - 1);
            typedAt = System.currentTimeMillis();
            dirty = true;
            return true;
        }
        if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) { dirty = false; search(false); return true; }
        if (keyCode == InputConstants.KEY_ESCAPE) { searchFocused = false; return true; }
        return false;
    }

    // Lets the menu keep Escape for closing unless the search box has focus.
    public boolean typing() { return searchFocused; }

    // Fresh folder scan whenever the page is opened again (files may have changed outside the game).
    public void opened() {
        for (BrowseKind k : KINDS) BrowseState.rescan(k);
    }
}
