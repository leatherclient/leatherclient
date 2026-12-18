package com.leatherclient.mod.gui;

import com.leatherclient.mod.util.NanoVgRenderer;
import com.leatherclient.mod.util.UiIcons;
import com.leatherclient.mod.util.UiRender;
import net.fabricmc.loader.api.FabricLoader;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// In-game Screenshots gallery: scans this instance's screenshots/ folder on a worker thread,
// downscales thumbnails asynchronously through UiRender.asyncImage, and supports full preview,
// inline marker drawing, clipboard copy (with annotations baked in), save, and delete.
final class ScreenshotsPage {

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Leather-Screenshots");
        t.setDaemon(true);
        return t;
    });

    private static final float FS = 8.5f, FS_SM = 7.5f;
    private static final int GAP = 8;
    private static final int[] MARKER_COLORS = {
            0xFFEF4444, // red
            0xFFFACC15, // yellow
            0xFF22C55E, // green
            0xFF38BDF8, // cyan
            0xFFFFFFFF, // white
            0xFF111114  // black
    };

    private static final class Shot {
        final File file;
        final Path dir; // explicit screenshots/ folder this file belongs to
        final String name;
        final String date;
        final String key;

        Shot(File file, Path dir, String date) {
            this.file = file;
            this.dir = dir;
            this.name = file.getName();
            this.date = date;
            this.key = dir.toString() + "/" + file.getName() + ":" + file.lastModified() + ":" + file.length();
        }
    }

    private static final class Stroke {
        final int color;
        final float widthNorm; // stroke width as a fraction of image height
        final List<float[]> pts = new ArrayList<>(); // normalized [0..1, 0..1]

        Stroke(int color, float widthNorm) {
            this.color = color;
            this.widthNorm = widthNorm;
        }
    }

    private volatile List<Shot> shots = List.of();
    private volatile boolean scanning = false;
    private Shot viewing = null;
    private boolean confirmDelete = false;
    private boolean markerOn = false;
    private int markerColorIdx = 0;
    private final List<Stroke> strokes = new ArrayList<>();
    private Stroke activeStroke = null;
    private int imgX, imgY, imgW, imgH; // last drawn preview image rect

    private volatile String notice = "";
    private volatile long noticeAt = 0;
    private volatile long copiedAt = 0;

    private final SmoothScroll scroll = new SmoothScroll();
    private final Anim.Group fx = new Anim.Group();
    private final List<int[]> actionHits = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private int listX, listY, listW, listH;

    void opened() {
        closePreview();
        refresh();
    }

    boolean closePreview() {
        if (viewing != null) {
            viewing = null;
            confirmDelete = false;
            markerOn = false;
            strokes.clear();
            activeStroke = null;
            return true;
        }
        return false;
    }

    // Strictly this instance's <gameDir>/screenshots directory - never reads or touches outside the instance.
    private List<Path> allowedDirs() {
        return List.of(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().resolve("screenshots"));
    }

    private Path primaryDir() {
        return allowedDirs().get(0);
    }

    // Guarantees `p` is a direct, non-symlink child inside one of the explicit allowed `screenshots/` directories.
    private Path safeShotPath(Path dir, String filename) throws IOException {
        if (!allowedDirs().contains(dir)) throw new IOException("Blocked disallowed directory");
        if (filename == null || filename.isEmpty() || filename.contains("/") || filename.contains("\\") || filename.contains("..")) {
            throw new IOException("Blocked unsafe screenshot filename");
        }
        if (Files.isSymbolicLink(dir)) throw new IOException("Blocked symlinked screenshots directory");
        Path realDir = dir.toRealPath();
        Path child = realDir.resolve(filename).normalize();
        if (!realDir.equals(child.getParent())) throw new IOException("Blocked path outside screenshots directory");
        if (Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(child)) throw new IOException("Blocked symlinked screenshot");
            if (!realDir.equals(child.toRealPath().getParent())) throw new IOException("Blocked escaped screenshot path");
        }
        return child;
    }

    void refresh() {
        if (scanning) return;
        scanning = true;
        List<Path> dirs = allowedDirs();
        IO.execute(() -> {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm");
                List<Shot> list = new ArrayList<>();
                for (Path dir : dirs) {
                    if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) continue;
                    Path realDir = dir.toRealPath();
                    File[] files = realDir.toFile().listFiles((d, name) -> {
                        String l = name.toLowerCase(Locale.ROOT);
                        return l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg");
                    });
                    if (files == null) continue;
                    for (File f : files) {
                        Path p = f.toPath();
                        if (Files.isSymbolicLink(p) || !Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) continue;
                        if (!realDir.equals(p.toRealPath().getParent())) continue;
                        list.add(new Shot(p.toFile(), dir, fmt.format(new Date(f.lastModified()))));
                    }
                }
                list.sort(Comparator.comparingLong((Shot s) -> s.file.lastModified()).reversed());
                shots = list;
            } catch (Exception e) {
                shots = List.of();
            } finally {
                scanning = false;
            }
        });
    }

    void render(int x, int y, int w, int h, int mouseX, int mouseY) {
        actionHits.clear();
        actions.clear();

        if (viewing != null) {
            renderPreview(x, y, w, h, mouseX, mouseY);
            return;
        }

        List<Shot> list = shots;
        UiRender.text("Screenshots", x, y + 2, MenuTheme.TEXT, 13f);
        String sub = scanning ? "Scanning..." : (list.size() == 1 ? "1 screenshot" : list.size() + " screenshots");
        if (!notice.isEmpty() && System.currentTimeMillis() - noticeAt < 3000) sub = notice;
        UiRender.text(sub, x, y + 18, MenuTheme.TEXT2, FS_SM);

        // Top-right buttons: Open Folder + Refresh
        int bh = 20, by = y + 2;
        int refW = UiRender.width("Refresh", FS_SM) + 16;
        int fldW = UiRender.width("Open Folder", FS_SM) + 16;
        int refX = x + w - refW;
        int fldX = refX - fldW - 6;

        pillButton(fldX, by, fldW, bh, "Open Folder", "shots:folder", mouseX, mouseY, this::openFolder);
        pillButton(refX, by, refW, bh, "Refresh", "shots:refresh", mouseX, mouseY, this::refresh);

        listX = x;
        listY = y + 32;
        listW = w;
        listH = Math.max(0, h - 32);

        if (list.isEmpty()) {
            UiRender.textCentered(scanning ? "Loading screenshots..." : "No screenshots yet. Press F2 in-game to take one.",
                    listX + listW / 2f, listY + Math.min(80, listH / 2f), MenuTheme.TEXT2, FS);
            scroll.setMax(0);
            return;
        }

        int cols = listW >= 360 ? 2 : 1;
        boolean inView = in(mouseX, mouseY, listX, listY, listW, listH);
        scroll.tick();
        int areaW = scroll.scrollable() ? listW - 6 : listW;
        int cardW = (areaW - GAP * (cols - 1)) / cols;
        int thumbH = Math.max(60, Math.round(cardW * 9f / 16f));
        int cardH = thumbH + 22;
        int rows = (list.size() + cols - 1) / cols;
        int totalH = rows * cardH + Math.max(0, rows - 1) * GAP + 4;
        scroll.setMax(totalH - listH);

        UiRender.scissor(listX, listY, listW, listH);
        UiRender.pushOffset(-scroll.frac());
        int baseY = listY - scroll.offset();

        for (int i = 0; i < list.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int cx = listX + col * (cardW + GAP);
            int cy = baseY + row * (cardH + GAP);
            if (cy + cardH < listY - 2 || cy > listY + listH + 2) continue;

            Shot s = list.get(i);
            boolean hover = inView && in(mouseX, mouseY, cx, cy, cardW, cardH);
            UiRender.roundedRect(cx, cy, cardW, cardH, 7, fx.color("shot:" + s.key, hover, MenuTheme.CARD, MenuTheme.CARD_HOVER));

            int img = UiRender.asyncImage("shot:t:" + s.key, () -> loadScaled(s.file, 320, 180));
            if (img > 0) {
                UiRender.image(img, cx + 3, cy + 3, cardW - 6, thumbH - 3, 5);
            } else {
                UiRender.roundedRect(cx + 3, cy + 3, cardW - 6, thumbH - 3, 5, MenuTheme.INPUT);
                UiIcons.image(cx + cardW / 2f, cy + 3 + (thumbH - 3) / 2f, 14f, MenuTheme.MUTED);
            }

            int labelY = cy + thumbH + 5;
            UiRender.text(UiRender.fit(s.name, cardW - 72, FS_SM), cx + 6, labelY, MenuTheme.TEXT, FS_SM);
            int dw = UiRender.width(s.date, FS_SM);
            UiRender.text(s.date, cx + cardW - dw - 6, labelY, MenuTheme.TEXT2, FS_SM);

            if (inView) {
                addAction(cx, cy, cardW, cardH, () -> {
                    viewing = s;
                    confirmDelete = false;
                    markerOn = false;
                    strokes.clear();
                    activeStroke = null;
                });
            }
        }

        UiRender.restoreScale();
        UiRender.clearScissor();
        scroll.drawBar(listX + listW - 3, listY + 2, listH - 4, false);
    }

    private void renderPreview(int x, int y, int w, int h, int mouseX, int mouseY) {
        Shot s = viewing;
        int topH = 20, topY = y + 2;
        int backW = 52;
        pillButton(x, topY, backW, topH, "Back", "shots:back", mouseX, mouseY, this::closePreview);

        int delW = UiRender.width(confirmDelete ? "Confirm Delete" : "Delete", FS_SM) + 16;
        int delX = x + w - delW;
        boolean delHover = in(mouseX, mouseY, delX, topY, delW, topH);
        int delBg = confirmDelete
                ? MenuTheme.DANGER
                : fx.color("shots:del", delHover, MenuTheme.CONTROL, MenuTheme.DANGER);
        UiRender.roundedRect(delX, topY, delW, topH, 5, delBg);
        UiRender.textCentered(confirmDelete ? "Confirm Delete" : "Delete", delX + delW / 2f, topY + topH / 2f,
                confirmDelete || delHover ? 0xFFFFFFFF : MenuTheme.TEXT, FS_SM);
        addAction(delX, topY, delW, topH, () -> {
            if (!confirmDelete) {
                confirmDelete = true;
            } else {
                try {
                    Path target = safeShotPath(s.dir, s.name);
                    Files.deleteIfExists(target);
                    say("Deleted " + s.name);
                } catch (Exception e) {
                    say("Could not delete screenshot");
                }
                closePreview();
                refresh();
            }
        });

        int titleX = x + backW + 10;
        int titleW = delX - titleX - 10;
        String headerTxt = (!notice.isEmpty() && System.currentTimeMillis() - noticeAt < 2500) ? notice : s.name;
        UiRender.text(UiRender.fit(headerTxt, titleW, FS), titleX, topY + 5,
                headerTxt == notice ? MenuTheme.ONLINE : MenuTheme.TEXT, FS);

        // Reserve bottom toolbar height (32px) below the screenshot
        int barH = 24;
        int barY = y + h - barH - 2;
        int px = x, py = y + 28, pw = w, ph = Math.max(40, barY - py - 8);
        UiRender.roundedRect(px, py, pw, ph, 8, MenuTheme.INPUT);

        // Fit 16:9 image inside preview area.
        int drawW = pw - 10;
        int drawH = Math.round(drawW * 9f / 16f);
        if (drawH > ph - 10) {
            drawH = ph - 10;
            drawW = Math.round(drawH * 16f / 9f);
        }
        imgX = px + (pw - drawW) / 2;
        imgY = py + (ph - drawH) / 2;
        imgW = drawW;
        imgH = drawH;

        int img = UiRender.asyncImage("shot:f:" + s.key, () -> loadScaled(s.file, 960, 540));
        if (img > 0) {
            UiRender.image(img, imgX, imgY, imgW, imgH, 6);
        } else {
            UiRender.textCentered("Loading preview...", px + pw / 2f, py + ph / 2f, MenuTheme.TEXT2, FS);
        }

        // Draw any marker strokes clipped to the image rect.
        if (!strokes.isEmpty()) {
            UiRender.scissor(imgX, imgY, imgW, imgH);
            for (Stroke st : strokes) {
                if (st.pts.isEmpty()) continue;
                float sw = Math.max(1.5f, st.widthNorm * imgH);
                if (st.pts.size() == 1) {
                    float[] p0 = st.pts.get(0);
                    float cx = imgX + p0[0] * imgW, cy = imgY + p0[1] * imgH;
                    UiRender.roundedRect(Math.round(cx - sw / 2f), Math.round(cy - sw / 2f),
                            Math.max(2, Math.round(sw)), Math.max(2, Math.round(sw)), sw / 2f, st.color);
                } else if (NanoVgRenderer.pathBegin()) {
                    float[] p0 = st.pts.get(0);
                    NanoVgRenderer.moveTo(imgX + p0[0] * imgW, imgY + p0[1] * imgH);
                    for (int i = 1; i < st.pts.size(); i++) {
                        float[] pt = st.pts.get(i);
                        NanoVgRenderer.lineTo(imgX + pt[0] * imgW, imgY + pt[1] * imgH);
                    }
                    NanoVgRenderer.strokePath(st.color, sw);
                }
            }
            UiRender.clearScissor();
        }

        // Bottom toolbar below the screenshot
        int tx = x;

        // 1. Copy button: accent rounded rectangle, text only (no icon).
        boolean copied = System.currentTimeMillis() - copiedAt < 1800;
        String copyLbl = copied ? "Copied" : "Copy";
        int copyW = 58;
        boolean copyHover = in(mouseX, mouseY, tx, barY, copyW, barH);
        UiRender.roundedRect(tx, barY, copyW, barH, 6,
                copied ? MenuTheme.ONLINE : fx.color("shots:copy", copyHover, MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.textCentered(copyLbl, tx + copyW / 2f, barY + barH / 2f,
                copied ? 0xFFFFFFFF : MenuTheme.ON_ACCENT, FS);
        addAction(tx, barY, copyW, barH, () -> copyToClipboard(s));
        tx += copyW + 6;

        // 2. Marker tool button: secondary style, icon only (no text).
        int markerW = 28;
        boolean mHover = in(mouseX, mouseY, tx, barY, markerW, barH);
        int mBg = markerOn ? MenuTheme.ACCENT_TINT : fx.color("shots:marker", mHover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER);
        UiRender.roundedRect(tx, barY, markerW, barH, 6, mBg);
        UiIcons.marker(tx + markerW / 2f, barY + barH / 2f, 11f, markerOn ? MenuTheme.ACCENT : MenuTheme.TEXT);
        addAction(tx, barY, markerW, barH, () -> markerOn = !markerOn);
        tx += markerW + 8;

        // 3. When Marker is active (or strokes exist): color swatches + Undo / Clear / Save.
        if (markerOn || !strokes.isEmpty()) {
            if (markerOn) {
                int dotS = 12, dotY = barY + (barH - dotS) / 2;
                for (int i = 0; i < MARKER_COLORS.length; i++) {
                    int idx = i;
                    int dx = tx + i * (dotS + 5);
                    if (idx == markerColorIdx) {
                        UiRender.roundedRect(dx - 2, dotY - 2, dotS + 4, dotS + 4, (dotS + 4) / 2f, MenuTheme.ACCENT);
                    }
                    UiRender.roundedRect(dx, dotY, dotS, dotS, dotS / 2f, MARKER_COLORS[idx]);
                    addAction(dx - 2, dotY - 2, dotS + 4, dotS + 4, () -> markerColorIdx = idx);
                }
                tx += MARKER_COLORS.length * (dotS + 5) + 4;
            }

            if (!strokes.isEmpty()) {
                int undoW = UiRender.width("Undo", FS_SM) + 14;
                pillButton(tx, barY, undoW, barH, "Undo", "shots:undo", mouseX, mouseY, () -> {
                    if (!strokes.isEmpty()) strokes.remove(strokes.size() - 1);
                });
                tx += undoW + 5;

                int clrW = UiRender.width("Clear", FS_SM) + 14;
                pillButton(tx, barY, clrW, barH, "Clear", "shots:clear", mouseX, mouseY, strokes::clear);
                tx += clrW + 5;

                int saveW = UiRender.width("Save", FS_SM) + 14;
                if (tx + saveW <= x + w) {
                    pillButton(tx, barY, saveW, barH, "Save", "shots:save", mouseX, mouseY, () -> saveEdited(s));
                }
            }
        }
    }

    private void pillButton(int x, int y, int w, int h, String label, String key, int mx, int my, Runnable action) {
        boolean hv = in(mx, my, x, y, w, h);
        UiRender.roundedRect(x, y, w, h, 5, fx.color(key, hv, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        UiRender.textCentered(label, x + w / 2f, y + h / 2f, MenuTheme.TEXT, FS_SM);
        addAction(x, y, w, h, action);
    }

    boolean clicked(double mx, double my) {
        for (int i = actionHits.size() - 1; i >= 0; i--) {
            int[] r = actionHits.get(i);
            if (in(mx, my, r[0], r[1], r[2], r[3])) {
                actions.get(i).run();
                return true;
            }
        }
        confirmDelete = false;
        if (viewing != null && markerOn && imgW > 0 && imgH > 0 && in(mx, my, imgX, imgY, imgW, imgH)) {
            Stroke st = new Stroke(MARKER_COLORS[markerColorIdx], 0.014f);
            st.pts.add(new float[]{clamp01((float) (mx - imgX) / imgW), clamp01((float) (my - imgY) / imgH)});
            strokes.add(st);
            activeStroke = st;
            return true;
        }
        return false;
    }

    void dragged(double mx, double my) {
        if (viewing == null || !markerOn || activeStroke == null || imgW <= 0 || imgH <= 0) return;
        float nx = clamp01((float) (mx - imgX) / imgW);
        float ny = clamp01((float) (my - imgY) / imgH);
        List<float[]> pts = activeStroke.pts;
        if (!pts.isEmpty()) {
            float[] last = pts.get(pts.size() - 1);
            float dx = (nx - last[0]) * imgW, dy = (ny - last[1]) * imgH;
            if (dx * dx + dy * dy < 2.25f) return; // skip sub-pixel jitter
        }
        pts.add(new float[]{nx, ny});
    }

    void released() {
        activeStroke = null;
    }

    boolean scrolled(double mx, double my, double amount) {
        if (viewing != null) return true;
        if (!in(mx, my, listX, listY, listW, listH)) return false;
        scroll.wheel(amount);
        return true;
    }

    private List<Stroke> snapshotStrokes() {
        List<Stroke> copy = new ArrayList<>(strokes.size());
        for (Stroke st : strokes) {
            Stroke c = new Stroke(st.color, st.widthNorm);
            c.pts.addAll(st.pts);
            copy.add(c);
        }
        return copy;
    }

    private byte[] renderAnnotatedPng(File file, List<Stroke> drawn) throws Exception {
        if (drawn.isEmpty() && file.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
            return Files.readAllBytes(file.toPath());
        }
        BufferedImage src = ImageIO.read(file);
        if (src == null) return null;
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, null);
        int w = out.getWidth(), h = out.getHeight();
        for (Stroke st : drawn) {
            if (st.pts.isEmpty()) continue;
            float sw = Math.max(2f, st.widthNorm * h);
            g.setColor(new Color(st.color, true));
            g.setStroke(new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (st.pts.size() == 1) {
                float[] p0 = st.pts.get(0);
                int r = Math.max(1, Math.round(sw / 2f));
                g.fillOval(Math.round(p0[0] * w) - r, Math.round(p0[1] * h) - r, r * 2, r * 2);
            } else {
                for (int i = 1; i < st.pts.size(); i++) {
                    float[] a = st.pts.get(i - 1), b = st.pts.get(i);
                    g.drawLine(Math.round(a[0] * w), Math.round(a[1] * h), Math.round(b[0] * w), Math.round(b[1] * h));
                }
            }
        }
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(out, "png", baos);
        return baos.toByteArray();
    }

    private void copyToClipboard(Shot s) {
        List<Stroke> snap = snapshotStrokes();
        IO.execute(() -> {
            try {
                byte[] png = renderAnnotatedPng(s.file, snap);
                if (png == null) { say("Could not read image"); return; }
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                boolean ok = false;
                if (os.contains("linux")) {
                    boolean wayland = System.getenv("WAYLAND_DISPLAY") != null && !System.getenv("WAYLAND_DISPLAY").isEmpty();
                    if (wayland) ok = pipeToCmd(png, "wl-copy", "--type", "image/png");
                    if (!ok) ok = pipeToCmd(png, "xclip", "-selection", "clipboard", "-t", "image/png");
                    if (!ok && !wayland) ok = pipeToCmd(png, "wl-copy", "--type", "image/png");
                } else if (os.contains("mac")) {
                    File tmp = File.createTempFile("leather-shot-", ".png");
                    try {
                        Files.write(tmp.toPath(), png);
                        Process p = new ProcessBuilder("osascript", "-e",
                                "set the clipboard to (read (POSIX file \"" + tmp.getAbsolutePath().replace("\"", "\\\"") + "\") as «class PNGf»)").start();
                        ok = p.waitFor() == 0;
                    } finally {
                        tmp.delete();
                    }
                } else if (os.contains("win")) {
                    File tmp = File.createTempFile("leather-shot-", ".png");
                    try {
                        Files.write(tmp.toPath(), png);
                        String path = tmp.getAbsolutePath().replace("'", "''");
                        Process p = new ProcessBuilder("powershell", "-NoProfile", "-Command",
                                "Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.Clipboard]::SetImage([System.Drawing.Image]::FromFile('" + path + "'))").start();
                        ok = p.waitFor() == 0;
                    } finally {
                        tmp.delete();
                    }
                }
                if (ok) {
                    copiedAt = System.currentTimeMillis();
                    say("Copied to clipboard");
                } else {
                    say("Copy failed (install wl-copy or xclip)");
                }
            } catch (Exception e) {
                say("Copy failed");
            }
        });
    }

    private static boolean pipeToCmd(byte[] data, String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).start();
            try (OutputStream out = p.getOutputStream()) {
                out.write(data);
            }
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void saveEdited(Shot s) {
        List<Stroke> snap = snapshotStrokes();
        IO.execute(() -> {
            try {
                byte[] png = renderAnnotatedPng(s.file, snap);
                if (png == null) { say("Save failed"); return; }
                String base = s.name.replaceFirst("\\.[^.]+$", "").replaceAll("[^A-Za-z0-9._\\- ]", "_");
                if (base.isBlank()) base = "screenshot";
                Path dir = s.dir;
                if (Files.isSymbolicLink(dir)) { say("Save blocked"); return; }
                Files.createDirectories(dir);
                Path out = safeShotPath(dir, base + "-edited.png");
                int n = 2;
                while (Files.exists(out, LinkOption.NOFOLLOW_LINKS)) out = safeShotPath(dir, base + "-edited-" + (n++) + ".png");
                Files.write(out, png);
                say("Saved " + out.getFileName());
                refresh();
            } catch (Exception e) {
                say("Save failed");
            }
        });
    }

    private void openFolder() {
        Path dir = primaryDir();
        IO.execute(() -> {
            try {
                if (Files.isSymbolicLink(dir)) { say("Blocked symlinked folder"); return; }
                Files.createDirectories(dir);
                String target = dir.toRealPath().toString();
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                ProcessBuilder pb = os.contains("win")
                        ? new ProcessBuilder("explorer", target)
                        : os.contains("mac")
                        ? new ProcessBuilder("open", target)
                        : new ProcessBuilder("xdg-open", target);
                pb.start();
            } catch (Exception e) {
                say("Could not open folder");
            }
        });
    }

    private void say(String msg) {
        notice = msg;
        noticeAt = System.currentTimeMillis();
    }

    private void addAction(int x, int y, int w, int h, Runnable r) {
        actionHits.add(new int[]{x, y, w, h});
        actions.add(r);
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static byte[] loadScaled(File file, int maxW, int maxH) throws Exception {
        BufferedImage src = ImageIO.read(file);
        if (src == null) return null;
        int sw = src.getWidth(), sh = src.getHeight();
        if (sw <= 0 || sh <= 0) return null;
        double scale = Math.min(1.0, Math.min((double) maxW / sw, (double) maxH / sh));
        int dw = Math.max(1, (int) Math.round(sw * scale));
        int dh = Math.max(1, (int) Math.round(sh * scale));
        BufferedImage out = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, dw, dh, null);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(out, "jpg", baos);
        return baos.toByteArray();
    }
}
