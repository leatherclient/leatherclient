package com.leatherclient.mod.gui;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.UiIcons;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

// Themes every vanilla Minecraft screen (except controls/keybinds/accessibility and in-game HUD
// screens) with the Leather glass look and gives each screen its own personalizer: dim, hide/show
// individual widgets, drag to move them and scroll over them to resize, saved per screen.
public final class VanillaScreenTheme {

    private VanillaScreenTheme() {}

    private static final int GLASS = 0xD918181B;
    private static final int GLASS_HOVER = 0xF22A2A2F;
    private static final int BORDER = 0x4D9A9AA2;
    private static final int BORDER_HOVER = 0xB3C6C6CE;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_SOFT = 0xE6FFFFFF;
    private static final int PANEL = 0xF2161619;

    private static final int ACT_PERSONALIZE = 1, ACT_DIM_DOWN = 2, ACT_DIM_UP = 3,
            ACT_MOVE = 4, ACT_EXIT_MOVE =5, ACT_SHOW_ALL = 6, ACT_RESET = 7, ACT_LEATHER_UI = 8,
            ACT_BG_CHOOSE = 9, ACT_BG_CLEAR = 10,
            ACT_TOGGLE_BASE = 100;

    private static final class Ref {
        final AbstractWidget widget;
        final int index;
        final int baseX, baseY, baseW, baseH;
        boolean baseVisible;
        boolean baseActive;
        boolean themeable;
        boolean userHidden;
        boolean suppressed;
        boolean hiddenForced;

        Ref(AbstractWidget widget, int index) {
            this.widget = widget;
            this.index = index;
            this.baseX = widget.getX();
            this.baseY = widget.getY();
            this.baseW = widget.getWidth();
            this.baseH = widget.getHeight();
            this.baseVisible = widget.isVisible();
            this.baseActive = widget.active;
            this.themeable = isThemeable(widget) && !message(widget).isEmpty();
        }
    }

    private static boolean disabled = false;
    private static boolean lastLeatherUi = true;
    private static Screen activeScreen;
    private static String activeId = "";
    private static int lastW, lastH;
    private static final List<Ref> refs = new ArrayList<>();
    private static final Map<AbstractWidget, Ref> refByWidget = new IdentityHashMap<>();

    private static boolean panelOpen = false;
    private static boolean mover = false;
    private static float panelScroll = 0f;
    private static float uiScale = 1f, vw = 840f, vh = 472f;
    private static float mouseVX, mouseVY; // virtual mouse
    private static double mouseGX, mouseGY; // actual GUI mouse
    private static boolean overlayMouseWasDown = false;

    private static final List<int[]> hits = new ArrayList<>();
    private static Ref dragRef = null;
    private static Ref resizeRef = null;
    private static double dragOffX, dragOffY;
    private static int btnX = 14, btnY = 12, btnSize = 30;
    private static int exitX, exitY, exitW = 150, exitH = 24;
    private static int panelX, panelY, panelW, panelH, listX, listY, listW, listH;
    private static int invToggleX, invToggleY, invToggleW, invToggleH;

    private static final String GLASS_DRAW = null; // unused

    public static boolean shouldTheme(Screen screen) {
        if (com.leatherclient.mod.util.NanoOverlay.vulkanMode()) return false;
        return shouldThemeOnOpenGl(screen);
    }

    private static boolean shouldThemeOnOpenGl(Screen screen) {
        if (disabled || screen == null || screen.width <= 0 || screen.height <= 0) return false;
        // Runtime class names are intermediary ids, so use real instanceof checks (not string names).
        if (screen instanceof TitleScreen || screen instanceof LeatherMenuScreen) return false;
        if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen) return false;
        if (screen instanceof net.minecraft.client.gui.screens.inventory.BookEditScreen
                || screen instanceof net.minecraft.client.gui.screens.ChatScreen
                || screen instanceof net.minecraft.client.gui.screens.DeathScreen) return false;
        if (screen instanceof net.minecraft.client.gui.screens.options.controls.ControlsScreen
                || screen instanceof net.minecraft.client.gui.screens.options.controls.KeyBindsScreen
                || screen instanceof net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen
                || screen instanceof net.minecraft.client.gui.screens.options.MouseSettingsScreen) return false;
        return true;
    }

    private static boolean in(float mx, float my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static void addHit(int x, int y, int w, int h, int action) {
        hits.add(new int[]{x, y, w, h, action});
    }

    private static void resetFor(Screen screen) {
        suppressWidgets(false);
        activeScreen = screen;
        activeId = screen.getClass().getName();
        lastW = screen.width;
        lastH = screen.height;
        refs.clear();
        refByWidget.clear();
        panelOpen = false;
        mover = false;
        panelScroll = 0f;
        dragRef = null;
        resizeRef = null;
        overlayMouseWasDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        lastLeatherUi = LeatherConfig.isScreenLeatherUi(activeId);
        scanWidgets(screen);
        if (lastLeatherUi) applyAll(); else restoreVanilla();
    }

    private static void scanWidgets(Screen screen) {
        try {
            for (GuiEventListener e : screen.children()) {
                if (!(e instanceof AbstractWidget w)) continue;
                if (refByWidget.containsKey(w)) continue;
                Ref r = new Ref(w, refs.size());
                refs.add(r);
                refByWidget.put(w, r);
                if (LeatherConfig.isScreenLeatherUi(activeId)) applyRef(r);
            }
        } catch (Throwable t) {
            disabled = true;
        }
    }

    private static void restoreVanilla() {
        for (Ref r : refs) {
            AbstractWidget w = r.widget;
            w.setAlpha(1f);
            w.setX(r.baseX);
            w.setY(r.baseY);
            if (w.getWidth() != r.baseW) w.setWidth(r.baseW);
            if (w.getHeight() != r.baseH) w.setHeight(r.baseH);
            w.setVisible(r.baseVisible);
            w.active = r.baseActive;
            r.suppressed = false;
            r.userHidden = false;
            r.hiddenForced = false;
        }
    }

    private static void applyAll() {
        for (Ref r : refs) applyRef(r);
    }

    private static void applyRef(Ref r) {
        int dx = LeatherConfig.getScreenWidgetDx(activeId, r.index);
        int dy = LeatherConfig.getScreenWidgetDy(activeId, r.index);
        int sc = LeatherConfig.getScreenWidgetScale(activeId, r.index);
        int[] custom = LeatherConfig.getScreenWidgetSize(activeId, r.index);
        int nw = custom != null ? Math.max(8, custom[0]) : Math.max(8, Math.round(r.baseW * sc / 100f));
        int nh = custom != null ? Math.max(8, custom[1]) : Math.max(8, Math.round(r.baseH * sc / 100f));
        AbstractWidget w = r.widget;
        w.setX(r.baseX + dx);
        w.setY(r.baseY + dy);
        if (w.getWidth() != nw) w.setWidth(nw);
        if (w.getHeight() != nh) w.setHeight(nh);
        r.themeable = isThemeable(w) && !message(w).isEmpty();
        boolean hidden = LeatherConfig.isScreenWidgetHidden(activeId, r.index);
        r.userHidden = hidden;
        // "Removed" elements are hidden; vanilla keeps owning visible/active while Leather UI is on.
        if (hidden) {
            if (!r.hiddenForced) {
                r.baseVisible = w.isVisible();
                r.baseActive = w.active;
                r.hiddenForced = true;
            }
            w.setVisible(false);
            w.active = false;
            r.suppressed = false;
        } else {
            if (r.hiddenForced) {
                w.setVisible(r.baseVisible);
                w.active = r.baseActive;
                r.hiddenForced = false;
            } else if (!r.suppressed) {
                // Track vanilla-driven changes (Enable/Disable buttons, tab switches, etc.).
                r.baseVisible = w.isVisible();
                r.baseActive = w.active;
            }
        }
        w.setAlpha(r.themeable ? 0f : 1f);
    }

    // While the personalizer panel or mover is open, widgets are temporarily made inactive
    // after each frame so clicks can only drive our overlay/drag logic, never vanilla buttons.
    private static void suppressWidgets(boolean suppress) {
        for (Ref r : refs) {
            if (suppress) {
                if (!r.userHidden && r.widget.active) {
                    r.baseActive = true;
                    r.widget.active = false;
                    r.suppressed = true;
                }
            } else {
                if (r.suppressed) {
                    r.widget.active = r.baseActive;
                    r.suppressed = false;
                }
                if (r.userHidden) r.widget.active = false;
            }
        }
    }

    // Called from ScreenMixin at the head of Screen.render (for every screen).
    public static void onFrameTick(Screen screen, int mouseX, int mouseY) {
        if (com.leatherclient.mod.util.NanoOverlay.vulkanMode()) {
            // NanoVG is OpenGL-only: on Vulkan never hide/alpha-out vanilla widgets. Auto-flip
            // Leather UI off for each themed screen we see so vanilla buttons/labels stay usable.
            if (shouldThemeOnOpenGl(screen)) {
                String id = screen.getClass().getName();
                if (LeatherConfig.isScreenLeatherUi(id)) {
                    LeatherConfig.setScreenLeatherUi(id, false);
                    LeatherConfig.saveNow();
                }
            }
            if (!refs.isEmpty()) {
                restoreVanilla();
                refs.clear();
                refByWidget.clear();
                panelOpen = false;
                mover = false;
                dragRef = null;
                resizeRef = null;
            }
            return;
        }
        if (!shouldTheme(screen)) return;
        try {
            if (screen != activeScreen || screen.width != lastW || screen.height != lastH) {
                boolean same = screen == activeScreen;
                if (same) {
                    // Layout changed (resize): forget cached baselines and recapture.
                    refs.clear();
                    refByWidget.clear();
                }
                resetFor(screen);
            }
            // Pick up widgets added after init (lists, conditional buttons...).
            scanWidgets(screen);
            boolean uiOn = LeatherConfig.isScreenLeatherUi(activeId);
            if (uiOn != lastLeatherUi) {
                lastLeatherUi = uiOn;
                if (uiOn) { mover = false; dragRef = null; resizeRef = null; applyAll(); }
                else { mover = false; dragRef = null; resizeRef = null; restoreVanilla(); panelOpen = true; }
            }
            if (uiOn) applyAll();
            suppressWidgets(false); // active again for normal rendering

            mouseGX = mouseX;
            mouseGY = mouseY;
            uiScale = Math.max(0.55f, Math.min(1.3f, Math.min(screen.width / 840f, screen.height / 472f)));
            vw = screen.width / uiScale;
            vh = screen.height / uiScale;
            mouseVX = (float) (mouseX / uiScale);
            mouseVY = (float) (mouseY / uiScale);

            boolean down = com.leatherclient.bridge.InputCompat.isMouseDown(0);
            if (mover) {
                handleMover(down);
            } else if (down && !overlayMouseWasDown) {
                handleClick();
            }
            overlayMouseWasDown = down;
        } catch (Throwable t) {
            disabled = true;
        }
    }

    public static boolean shouldCaptureClick(Screen screen) {
        if (!shouldTheme(screen)) return false;
        try {
            if (panelOpen || mover) return true;
            return in(mouseVX, mouseVY, btnX, btnY, btnSize, btnSize);
        } catch (Throwable t) {
            disabled = true;
            return false;
        }
    }

    public static boolean onScroll(Screen screen, double mouseX, double mouseY, double verticalAmount) {
        if (!shouldTheme(screen)) return false;
        try {
            double vx = mouseX / uiScale, vy = mouseY / uiScale;
            if (mover) {
                Ref r = widgetAt(mouseX, mouseY);
                if (r != null) {
                    LeatherConfig.adjustScreenWidgetScale(activeId, r.index, verticalAmount > 0 ? 5 : -5);
                    applyRef(r);
                    return true;
                }
                return false;
            }
            if (panelOpen && in((float) vx, (float) vy, panelX, panelY, panelW, panelH)) {
                float old = panelScroll;
                panelScroll = Math.max(0f, Math.min(maxPanelScroll(), panelScroll - (float) verticalAmount * 28f));
                if (old == panelScroll) return in((float) vx, (float) vy, listX, listY, listW, listH);
                return true;
            }
            return false;
        } catch (Throwable t) {
            disabled = true;
            return false;
        }
    }

    private static float maxPanelScroll() {
        float content = refs.size() * 27f;
        return Math.max(0f, content - listH);
    }

    private static Ref widgetAt(double gx, double gy) {
        for (int i = refs.size() - 1; i >= 0; i--) {
            Ref r = refs.get(i);
            AbstractWidget w = r.widget;
            if (!w.isVisible()) continue;
            if (gx >= w.getX() && gx <= w.getX() + w.getWidth() && gy >= w.getY() && gy <= w.getY() + w.getHeight()) return r;
        }
        return null;
    }

    private static void handleClick() {
        for (int i = hits.size() - 1; i >= 0; i--) {
            int[] h = hits.get(i);
            if (!in(mouseVX, mouseVY, h[0], h[1], h[2], h[3])) continue;
            perform(h[4]);
            return;
        }
        if (panelOpen) panelOpen = false;
    }

    private static void perform(int action) {
        if (action >= ACT_TOGGLE_BASE) {
            int idx = action - ACT_TOGGLE_BASE;
            LeatherConfig.toggleScreenWidgetHidden(activeId, idx);
            Ref r = findRef(idx);
            if (r != null) applyRef(r);
            return;
        }
        switch (action) {
            case ACT_PERSONALIZE:
                panelOpen = !panelOpen;
                panelScroll = 0f;
                break;
            case ACT_LEATHER_UI:
                boolean now = !LeatherConfig.isScreenLeatherUi(activeId);
                LeatherConfig.setScreenLeatherUi(activeId, now);
                mover = false;
                dragRef = null;
                resizeRef = null;
                lastLeatherUi = now;
                if (now) applyAll(); else restoreVanilla();
                break;
            case ACT_DIM_DOWN:
                LeatherConfig.adjustScreenDim(activeId, -5);
                break;
            case ACT_DIM_UP:
                LeatherConfig.adjustScreenDim(activeId, 5);
                break;
            case ACT_BG_CHOOSE:
                openBackgroundPicker();
                break;
            case ACT_BG_CLEAR:
                LeatherConfig.setScreenBackground(activeId, "");
                break;
            case ACT_MOVE:
                if (!LeatherConfig.isScreenLeatherUi(activeId)) break;
                panelOpen = false;
                dragRef = null;
                mover = true;
                break;
            case ACT_EXIT_MOVE:
                mover = false;
                dragRef = null;
                break;
            case ACT_SHOW_ALL:
                LeatherConfig.showAllScreenWidgets(activeId);
                for (Ref r : refs) applyRef(r);
                break;
            case ACT_RESET:
                LeatherConfig.resetScreenTheme(activeId);
                for (Ref r : refs) { r.userHidden = false; }
                lastLeatherUi = true;
                applyAll();
                panelScroll = 0f;
                break;
            default:
                break;
        }
    }

    // Minecraft sets java.awt.headless=true, which makes Swing throw HeadlessException inside the
    // game JVM. Spawn a tiny helper JVM (BackgroundPicker) to show the JFileChooser and print the
    // chosen path on stdout. tinyfd is not an option either because zenity/kdialog aren't installed.
    private static void openBackgroundPicker() {
        final String screenId = activeId;
        final String current = LeatherConfig.getScreenBackground(screenId);
        Thread t = new Thread(() -> {
            try {
                String exe = System.getProperty("java.home") + java.io.File.separator + "bin"
                    + java.io.File.separator + (System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java");
                String jar = new java.io.File(VanillaScreenTheme.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsolutePath();
                ProcessBuilder pb = new ProcessBuilder(exe, "-Djava.awt.headless=false", "-cp", jar,
                    "com.leatherclient.mod.gui.BackgroundPicker", current == null ? "" : current);
                pb.redirectError(ProcessBuilder.Redirect.DISCARD);
                Process proc = pb.start();
                String out = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
                proc.waitFor();
                if (out.isEmpty()) return;
                String chosen = null;
                for (String line : out.split("\\R")) {
                    String candidate = line.trim();
                    if (!candidate.isEmpty() && new java.io.File(candidate).isFile()) chosen = candidate;
                }
                if (chosen == null) return;
                final String path = chosen;
                com.leatherclient.bridge.RenderCompat.recordRenderCall(
                        () -> LeatherConfig.setScreenBackground(screenId, path));
            } catch (Throwable e) {
                System.err.println("[LeatherCompanion] Background picker failed: " + e);
            }
        }, "Leather-Background-Picker");
        t.setDaemon(true);
        t.start();
    }

    private static Ref findRef(int index) {
        for (Ref r : refs) if (r.index == index) return r;
        return null;
    }

    private static boolean onCornerHandle(Ref r, double gx, double gy) {
        AbstractWidget w = r.widget;
        int rx = w.getX() + w.getWidth(), ry = w.getY() + w.getHeight();
        return gx >= rx - 11 && gx <= rx + 4 && gy >= ry - 11 && gy <= ry + 4;
    }

    private static void handleMover(boolean down) {
        if (down && !overlayMouseWasDown) {
            if (in(mouseVX, mouseVY, exitX, exitY, exitW, exitH)) {
                mover = false;
                dragRef = null;
                resizeRef = null;
                return;
            }
            Ref hover = widgetAt(mouseGX, mouseGY);
            if (hover != null && onCornerHandle(hover, mouseGX, mouseGY)) {
                resizeRef = hover;
                dragRef = null;
                return;
            }
            dragRef = hover;
            resizeRef = null;
            if (dragRef != null) {
                dragOffX = mouseGX - dragRef.widget.getX();
                dragOffY = mouseGY - dragRef.widget.getY();
            }
        }
        if (resizeRef != null) {
            if (!down) {
                resizeRef = null;
                return;
            }
            int wx = resizeRef.widget.getX(), wy = resizeRef.widget.getY();
            int maxW = Math.max(12, activeScreen.width - wx - 2);
            int maxH = Math.max(10, activeScreen.height - wy - 2);
            int nw = clampInt((int) Math.round(mouseGX - wx), 12, maxW);
            int nh = clampInt((int) Math.round(mouseGY - wy), 10, maxH);
            LeatherConfig.setScreenWidgetSize(activeId, resizeRef.index, nw, nh);
            resizeRef.widget.setWidth(nw);
            resizeRef.widget.setHeight(nh);
            return;
        }
        if (dragRef != null) {
            if (!down) {
                dragRef = null;
                return;
            }
            int nw = dragRef.widget.getWidth(), nh = dragRef.widget.getHeight();
            int vwPix = activeScreen.width, vhPix = activeScreen.height;
            int nx = clampInt((int) Math.round(mouseGX - dragOffX), 2, Math.max(2, vwPix - nw - 2));
            int ny = clampInt((int) Math.round(mouseGY - dragOffY), 2, Math.max(2, vhPix - nh - 2));
            LeatherConfig.setScreenWidgetOffset(activeId, dragRef.index, nx - dragRef.baseX, ny - dragRef.baseY);
            dragRef.widget.setX(nx);
            dragRef.widget.setY(ny);
        }
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // Called from ScreenMixin at the tail of Screen.renderBackground (after vanilla's background,
    // before the screen's widgets are drawn) so the image sits behind labels and text fields.
    public static void renderBackgroundImage(GuiGraphicsExtractor context, Screen screen) {
        if (!shouldTheme(screen)) return;
        String id = screen.getClass().getName();
        if (!LeatherConfig.isScreenLeatherUi(id)) return;
        String path = LeatherConfig.getScreenBackground(id);
        if (path == null || path.isEmpty()) return;
        try {
            ScreenBackgrounds.draw(context, path, screen.width, screen.height);
        } catch (Throwable ignored) {
        }
    }

    // Called from FramebufferMixin inside a NanoVgRenderer frame.
    public static void renderNvg(Screen screen) {
        if (!shouldTheme(screen) || screen != activeScreen) return;
        try {
            render(screen);
        } catch (Throwable t) {
            disabled = true;
        }
    }

    private static void glass(int x, int y, int w, int h, float r, int bg, int border) {
        UiRender.roundedOutline(x, y, w, h, r, 1, border, bg);
    }

    private static void render(Screen screen) {
        hits.clear();
        boolean uiOn = LeatherConfig.isScreenLeatherUi(activeId);
        // Background dim (actual GUI units).
        int dim = uiOn ? LeatherConfig.getScreenDim(activeId) : 0;
        if (dim > 0) UiRender.fill(0, 0, screen.width, screen.height, Math.round(dim / 100f * 255f) << 24);

        // Full Leather replacements for every themeable vanilla widget. The originals are drawn
        // with alpha 0 but remain hit-testable underneath, so their real click actions still fire.
        if (uiOn) for (Ref r : refs) {
            AbstractWidget w = r.widget;
            if (!w.isVisible()) continue;
            int x = w.getX(), y = w.getY(), ww = w.getWidth(), hh = w.getHeight();
            if (r.themeable) {
                boolean hover = !panelOpen && !mover && mouseGX >= x && mouseGX < x + ww && mouseGY >= y && mouseGY < y + hh;
                boolean enabled = w.active && !LeatherConfig.isScreenWidgetHidden(activeId, r.index);
                int fill = !enabled ? 0xAA111113 : hover ? GLASS_HOVER : GLASS;
                int border = !enabled ? 0x339A9AA2 : hover ? BORDER_HOVER : BORDER;
                UiRender.roundedOutline(x, y, ww, hh, 5, 1, border, fill);
                float fs = Math.max(7f, Math.min(10f, hh * 0.42f));
                String lbl = UiRender.fit(label(r), Math.max(8, ww - 8), fs);
                UiRender.textCentered(lbl, x + ww / 2f, y + hh / 2f, enabled ? TEXT : 0x66FFFFFF, fs);
            }
            if (mover) {
                boolean hovered = dragRef == r || resizeRef == r || widgetAt(mouseGX, mouseGY) == r;
                drawOutlineActual(x - 3, y - 3, ww + 6, hh + 6, hovered ? 0xE6FFFFFF : 0x38FFFFFF);
                int hs = (hovered || resizeRef == r) ? 9 : 7;
                int hx = x + ww - hs + 2, hy = y + hh - hs + 2;
                UiRender.roundedRect(hx, hy, hs, hs, 2f, (hovered || resizeRef == r) ? 0xFFFFFFFF : 0x99FFFFFF);
                UiRender.roundedRect(hx + 2, hy + 2, hs - 4, hs - 4, 1f, 0xFF18181B);
            }
        }

        UiRender.saveScaled(uiScale);
        try {
            drawVirtual(screen);
        } finally {
            UiRender.restoreScale();
        }
        if (panelOpen || mover) suppressWidgets(true);
    }

    private static void drawOutlineActual(int x, int y, int w, int h, int col) {
        UiRender.fill(x, y, w, 1, col);
        UiRender.fill(x, y + h - 1, w, 1, col);
        UiRender.fill(x, y, 1, h, col);
        UiRender.fill(x + w - 1, y, 1, h, col);
    }

    private static void drawVirtual(Screen screen) {
        invToggleW = 0;
        if (mover) {
            exitX = Math.round(vw / 2f - exitW / 2f);
            exitY = 14;
            boolean hover = in(mouseVX, mouseVY, exitX, exitY, exitW, exitH);
            glass(exitX, exitY, exitW, exitH, 8, hover ? 0xF22A2A2F : GLASS, hover ? BORDER_HOVER : BORDER);
            UiRender.textCentered("Exit Edit Mode", exitX + exitW / 2f, exitY + exitH / 2f, TEXT, 9.5f);
            Ref hovered = widgetAt(mouseGX, mouseGY);
            String hint;
            if (resizeRef != null) {
                hint = label(resizeRef) + "  ·  drag to resize";
            } else if (dragRef != null) {
                hint = label(dragRef) + "  ·  drag to move  ·  corner to resize";
            } else if (hovered != null) {
                hint = label(hovered) + "  ·  drag to move  ·  corner to resize";
            } else {
                hint = "Drag to move  ·  drag a corner handle to resize";
            }
            UiRender.textCentered(UiRender.fit(hint, Math.round(vw - 40), 9f), vw / 2f, exitY + exitH + 11, 0xCCFFFFFF, 9f);
            return;
        }

        // Personalizer button (top-left)
        boolean hover = in(mouseVX, mouseVY, btnX, btnY, btnSize, btnSize);
        glass(btnX, btnY, btnSize, btnSize, 8, hover || panelOpen ? 0xF22A2A2F : GLASS, hover || panelOpen ? BORDER_HOVER : BORDER);
        UiIcons.sliders(btnX + btnSize / 2f, btnY + btnSize / 2f, 14f, hover || panelOpen ? TEXT : TEXT_SOFT);
        addHit(btnX, btnY, btnSize, btnSize, ACT_PERSONALIZE);
        if (hover && !panelOpen) drawTooltip("Personalize Menu", btnX + btnSize / 2, btnY + btnSize + 8);

        if (panelOpen) drawPanel(screen);
    }

    private static boolean isThemeable(AbstractWidget w) {
        // Labels, text fields and multiline text are not buttons: keep their vanilla drawing.
        return !(w instanceof net.minecraft.client.gui.components.StringWidget)
                && !(w instanceof net.minecraft.client.gui.components.MultiLineTextWidget)
                && !(w instanceof net.minecraft.client.gui.components.EditBox);
    }

    private static String message(AbstractWidget w) {
        try {
            String s = w.getMessage().getString();
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String label(Ref r) {
        String s = message(r.widget);
        if (s.isEmpty()) return "Element " + (r.index + 1);
        return s;
    }

    private static void rowBg(int x, int y, int w, int h, boolean hover) {
        UiRender.roundedRect(x, y, w, h, 7, hover ? 0x99232328 : 0x660F0F12);
    }

    private static void switchDraw(int x, int y, boolean on, boolean hover) {
        int sw = 26, sh = 14;
        int track = on ? 0xFFD9D9DF : 0xFF333338;
        if (hover) track = MenuTheme.mix(track, 0xFFFFFFFF, 0.10f);
        UiRender.roundedRect(x, y, sw, sh, sh / 2f, track);
        int knob = 10;
        int kx = Math.round(x + 2 + (on ? sw - knob - 4 : 0));
        UiRender.roundedRect(kx, y + 2, knob, knob, knob / 2f, on ? 0xFF18181B : 0xFFA8A8B0);
    }

    private static void toggleSwitch(int x, int y, boolean on, boolean hover) {
        int sw = 24, sh = 12;
        int track = on ? 0xFFD9D9DF : 0xFF333338;
        if (hover) track = MenuTheme.mix(track, 0xFFFFFFFF, 0.10f);
        UiRender.roundedRect(x, y, sw, sh, sh / 2f, track);
        int knob = 8;
        int kx = Math.round(x + 2 + (on ? sw - knob - 4 : 0));
        UiRender.roundedRect(kx, y + 2, knob, knob, knob / 2f, on ? 0xFF18181B : 0xFFA8A8B0);
    }

    private static void stepButton(int x, int y, int size, boolean plus, boolean enabled, int action) {
        boolean hover = enabled && in(mouseVX, mouseVY, x, y, size, size);
        glass(x, y, size, size, 6, hover ? 0xF22A2A2F : GLASS, enabled ? (hover ? BORDER_HOVER : BORDER) : 0x33FFFFFF);
        int col = enabled ? TEXT : 0x55FFFFFF;
        if (plus) UiIcons.plus(x + size / 2f, y + size / 2f, 11f, col);
        else UiIcons.minus(x + size / 2f, y + size / 2f, 11f, col);
        if (enabled) addHit(x, y, size, size, action);
    }

    private static void drawPanel(Screen screen) {
        panelW = 300;
        panelX = 14;
        panelY = 52;
        panelH = Math.min(390, Math.round(vh - panelY - 12f));
        glass(panelX, panelY, panelW, panelH, 10, PANEL, BORDER_HOVER);

        String title;
        try {
            title = screen.getTitle().getString();
        } catch (Throwable t) {
            title = "Menu";
        }
        UiRender.text(UiRender.fit("Personalize: " + title, panelW - 24, 10.5f), panelX + 12, panelY + 9, TEXT, 10.5f);
        UiRender.fill(panelX + 8, panelY + 26, panelW - 16, 1, 0x22FFFFFF);

        int x = panelX + 8, w = panelW - 16, y = panelY + 32;
        // Leather UI master toggle for this screen
        boolean uiOn = LeatherConfig.isScreenLeatherUi(activeId);
        boolean uiHover = in(mouseVX, mouseVY, x, y, w, 28);
        rowBg(x, y, w, 28, uiHover);
        UiRender.text("Leather UI", x + 10, y + 9, TEXT, 9.5f);
        switchDraw(x + w - 8 - 26, y + (28 - 14) / 2, uiOn, uiHover);
        addHit(x, y, w, 28, ACT_LEATHER_UI);
        y += 34;
        // background dim row
        int sh = 30;
        rowBg(x, y, w, sh, false);
        UiRender.text("Background dim", x + 10, y + (sh - 10) / 2, TEXT, 9.5f);
        int dim = LeatherConfig.getScreenDim(activeId);
        int btn = 22, valW = 42, gap = 4;
        int sx = x + w - 8 - (btn * 2 + valW + gap * 2), sy = y + (sh - btn) / 2;
        stepButton(sx, sy, btn, false, dim > 0, ACT_DIM_DOWN);
        UiRender.textCentered(dim + "%", sx + btn + gap + valW / 2f, y + sh / 2f, TEXT, 9f);
        stepButton(sx + btn + gap + valW + gap, sy, btn, true, dim < 80, ACT_DIM_UP);
        y += 36;

        // per-screen background image
        int bgH = 30;
        rowBg(x, y, w, bgH, false);
        UiRender.text("Background image", x + 10, y + (bgH - 10) / 2, TEXT, 9.5f);
        String bgPath = LeatherConfig.getScreenBackground(activeId);
        boolean hasBg = bgPath != null && !bgPath.isEmpty();
        int bgBtnY = y + 4, bgBtnH = 22, chooseW = 64, clearW = 40, bgGap = 4;
        int chooseX = x + w - 8 - chooseW;
        if (hasBg) {
            int clearX = chooseX - bgGap - clearW;
            boolean clearHover = in(mouseVX, mouseVY, clearX, bgBtnY, clearW, bgBtnH);
            glass(clearX, bgBtnY, clearW, bgBtnH, 6, clearHover ? 0xF22A2A2F : GLASS,
                    clearHover ? BORDER_HOVER : BORDER);
            UiRender.textCentered("Clear", clearX + clearW / 2f, bgBtnY + bgBtnH / 2f, TEXT, 8.5f);
            addHit(clearX, bgBtnY, clearW, bgBtnH, ACT_BG_CLEAR);
        }
        boolean chooseHover = in(mouseVX, mouseVY, chooseX, bgBtnY, chooseW, bgBtnH);
        glass(chooseX, bgBtnY, chooseW, bgBtnH, 6, chooseHover ? 0xF22A2A2F : GLASS,
                chooseHover ? BORDER_HOVER : BORDER);
        UiRender.textCentered("Choose...", chooseX + chooseW / 2f, bgBtnY + bgBtnH / 2f, TEXT, 8.5f);
        addHit(chooseX, bgBtnY, chooseW, bgBtnH, ACT_BG_CHOOSE);
        if (hasBg && in(mouseVX, mouseVY, x, y, w - chooseW - (hasBg ? clearW + bgGap : 0) - 12, bgH)) {
            String tip = ScreenBackgrounds.failed(bgPath) ? "Could not read image" : ScreenBackgrounds.displayName(bgPath);
            drawTooltip(tip, x + Math.min(120, w / 2), y + bgH + 6);
        }
        y += 36;

        // move & resize action
        boolean mHover = in(mouseVX, mouseVY, x, y, w, 28);
        rowBg(x, y, w, 28, mHover);
        UiRender.text("Move & resize elements", x + 10, y + 9, TEXT, 9.5f);
        String open = "Open";
        UiRender.text(open, x + w - 10 - UiRender.width(open, 9f), y + 10, TEXT_SOFT, 9f);
        addHit(x, y, w, 28, ACT_MOVE);
        y += 34;

        UiRender.text("Elements (" + refs.size() + ")", x + 4, y, 0xB3FFFFFF, 8.5f);
        y += 14;
        listX = x; listY = y; listW = w;
        int bottomH = 34;
        listH = Math.max(24, panelY + panelH - bottomH - y);
        panelScroll = Math.max(0f, Math.min(maxPanelScroll(), panelScroll));

        UiRender.scissor(listX, listY, listW, listH);
        int ry = listY - Math.round(panelScroll);
        for (int i = 0; i < refs.size(); i++) {
            Ref r = refs.get(i);
            int rh = 24;
            if (ry + rh > listY && ry < listY + listH) {
                boolean hidden = LeatherConfig.isScreenWidgetHidden(activeId, r.index);
                boolean rowHover = in(mouseVX, mouseVY, listX, Math.max(ry, listY), listW, Math.min(ry + rh, listY + listH) - Math.max(ry, listY));
                rowBg(listX, ry, listW, rh, rowHover);
                String lbl = label(r);
                int scale = LeatherConfig.getScreenWidgetScale(activeId, r.index);
                String right = scale == 100 ? "" : scale + "%";
                int sw = 26, txtW = listW - 8 - 8 - sw - 6 - (right.isEmpty() ? 0 : UiRender.width(right, 8f) + 5);
                UiRender.text(UiRender.fit(lbl, txtW, 8.5f), listX + 8, ry + (rh - 9) / 2, hidden ? 0x88FFFFFF : TEXT, 8.5f);
                if (!right.isEmpty()) {
                    UiRender.text(right, listX + listW - 8 - sw - 6 - UiRender.width(right, 8f), ry + (rh - 8) / 2, 0xB3FFFFFF, 8f);
                }
                switchDraw(listX + listW - 8 - sw, ry + (rh - 14) / 2, !hidden, rowHover);
                int hy1 = Math.max(ry, listY), hy2 = Math.min(ry + rh, listY + listH);
                if (hy2 > hy1) addHit(listX, hy1, listW, hy2 - hy1, ACT_TOGGLE_BASE + r.index);
            }
            ry += 27;
        }
        UiRender.clearScissor();
        // thin scrollbar if needed
        if (maxPanelScroll() > 0f) {
            int trackH = listH - 4;
            int barH = Math.max(18, Math.round(trackH * (listH / (listH + maxPanelScroll()))));
            int barY = listY + 2 + Math.round((trackH - barH) * (panelScroll / maxPanelScroll()));
            UiRender.roundedRect(listX + listW + 4, listY + 2, 2, trackH, 1f, 0x33FFFFFF);
            UiRender.roundedRect(listX + listW + 3, barY, 4, barH, 2f, 0xCCFFFFFF);
        }

        // bottom action buttons
        int by = panelY + panelH - 30;
        int half = (w - 6) / 2;
        boolean shHover = in(mouseVX, mouseVY, x, by, half, 24);
        glass(x, by, half, 24, 7, shHover ? 0xF22A2A2F : 0xCC16161A, shHover ? BORDER_HOVER : BORDER);
        UiRender.textCentered("Show all", x + half / 2f, by + 12, TEXT, 9f);
        addHit(x, by, half, 24, ACT_SHOW_ALL);
        int rx = x + half + 6;
        boolean rHover = in(mouseVX, mouseVY, rx, by, half, 24);
        glass(rx, by, half, 24, 7, rHover ? 0xF22A2A2F : 0xCC16161A, rHover ? BORDER_HOVER : BORDER);
        UiRender.textCentered("Reset screen", rx + half / 2f, by + 12, TEXT, 9f);
        addHit(rx, by, half, 24, ACT_RESET);
    }

    private static void drawTooltip(String tip, int centerX, int topY) {
        float ts = 8f;
        int tw = Math.round(UiRender.width(tip, ts)) + 16, th = 20;
        int tx = Math.max(10, Math.min(Math.round(vw - 10 - tw), centerX - tw / 2));
        glass(tx, topY, tw, th, 7, PANEL, BORDER);
        UiRender.textCentered(tip, tx + tw / 2f, topY + th / 2f, TEXT, ts);
    }
}
