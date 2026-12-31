package com.leatherclient.mod.gui;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.hud.modules.CrosshairModule;
import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// ~1,750 lines in one screen. No, I'm not splitting it into 40 files, your editor has search.
public class LeatherMenuScreen extends com.leatherclient.bridge.MenuScreenCompat {

    // Sidebar nav tabs (replaces the old top-tab Mods/Socials pair - matches the new mockups).
    // Position changer isn't a tab id; clicking it just flips isEditingHud like before.
    private static final int TAB_MODS = 0;
    public static final int TAB_SOCIAL = 1;
    private static final int TAB_SCREENSHOTS = 2;
    public static final int TAB_PROFILE = 3;
    private static final int TAB_PARTIES = 4;
    private static final int TAB_PRIVACY = 5;
    // Who needs settings when you have DCP am I right
    private static final int TAB_DCP = 7;      // DogeGage Chat (beta placeholder)
    public static final int TAB_SETTINGS = 6; // opened by the profile-card / Social gear, not a nav item
    public static final int TAB_BROWSE = 8;    // Leather Browse (Modrinth); also opened directly by its keybind

    private static final int SIDEBAR_W = 150;

    // Sidebar rows as drawn last frame: {x, y, w, h, tab} (tab -1 = Position changer). Clicks use these
    // so the hitboxes always match what's on screen.
    private final java.util.List<int[]> sidebarHits = new java.util.ArrayList<>();
    private final BrowsePage browsePage = new BrowsePage();
    private final ScreenshotsPage screenshotsPage = new ScreenshotsPage();

    private int dcpAckX, dcpAckY, dcpAckW, dcpAckH;
    private int dcpBtnX, dcpBtnY, dcpBtnW, dcpBtnH;
    private int profileGearX, profileGearY, profileGearS;
    private final java.util.List<int[]> settingsHits = new java.util.ArrayList<>();
    private final java.util.List<int[]> privacyHits = new java.util.ArrayList<>();
    private int partyInviteX, partyInviteY, partyInviteW, partyInviteH, partyInviteBtnX, partyInviteBtnW;
    private int partyLeaveX, partyLeaveY, partyLeaveW, partyLeaveH;
    private String partyInviteBuffer = "";
    private boolean partyInviteFocused = false;

    private int activeTab = TAB_MODS;
    private final SocialPage socialPage = new SocialPage();
    private final DcpPage dcpPage = new DcpPage();
    private final java.util.Map<HudModule, int[]> editorBoxes = new java.util.HashMap<>();
    private HudModule customizingModule = null;
    private boolean listeningForKeybind = false;
    private final java.util.List<OptionHit> optionHits = new java.util.ArrayList<>();
    private String expandedColorKey = null;
    private OptionHit draggingColorHit = null;
    private int crosshairGridX, crosshairGridY, crosshairControlsX;

    private static final class OptionHit {
        final HudModule module;
        final HudModule.Option option;
        final int x, y, w, h, action; // 0 = row, 1 = minus, 2 = plus, 10+R/G/B = colour slider

        OptionHit(HudModule module, HudModule.Option option, int x, int y, int w, int h, int action) {
            this.module = module;
            this.option = option;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
        }
    }

    private boolean isEditingHud = false;
    private boolean isEditingBadge = false;
    private static final int[] CROSSHAIR_COLORS = {0xFFFFFFFF, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00, 0xFFFF00FF, 0xFF00FFFF, 0xFF000000};
    private final BadgeEditor badgeEditor = new BadgeEditor();
    private HudModule draggingHudModule = null;
    private int hudDragOffsetX = 0;
    private int hudDragOffsetY = 0;

    private boolean wasMouseDown = false;
    private boolean wasRightMouseDown = false;

    // Eased scroll positions (SmoothScroll) and hover fades (Anim.Group) for the pages drawn here.
    private final SmoothScroll modScroll = new SmoothScroll();
    private final SmoothScroll settingsScroll = new SmoothScroll();
    private final SmoothScroll settingsPageScroll = new SmoothScroll();
    private final SmoothScroll partyScroll = new SmoothScroll();
    private final SmoothScroll profileScroll = new SmoothScroll();
    // Tiles drawn in the Profile locker last frame: {int[]{x,y,w,h}, kind ("cape"/"badge"), id}.
    private final java.util.List<Object[]> profileHits = new java.util.ArrayList<>();
    private final Anim.Group fx = new Anim.Group();

    private String modSearchQuery = "";
    private static final int MOD_SEARCH_MAX_LENGTH = 40;

    public LeatherMenuScreen() {
        super("Leather Client");
        // The click that opened this screen is still held: start as already-down so it doesn't click again.
        wasMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        wasRightMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(1);
    }

    // Lets chat-notification clicks (e.g. "Reply") jump straight to a tab instead of Mods.
    public LeatherMenuScreen(int initialTab) {
        this();
        setTab(initialTab);
    }

    private void setTab(int tab) {
        if (tab == TAB_BROWSE && activeTab != TAB_BROWSE) browsePage.opened();
        if (tab == TAB_SCREENSHOTS && activeTab != TAB_SCREENSHOTS) screenshotsPage.opened();
        if (tab == TAB_PROFILE && activeTab != TAB_PROFILE) {
            profileScroll.reset();
            com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
            if (net != null) net.requestCosmetics(true);
        }
        activeTab = tab;
        customizingModule = null;
        expandedColorKey = null;
        draggingColorHit = null;
    }

    private void openModuleSettings(HudModule module) {
        customizingModule = module;
        expandedColorKey = null;
        draggingColorHit = null;
        settingsScroll.reset();
    }

    // Used to skip chat notifications while the player is already looking at the dashboard -
    // the Party/Messages pages already show invites/DMs live, no need to double them up in chat.
    public boolean isSocialsTabActive() {
        return activeTab == TAB_SOCIAL;
    }

    private int getCachedWidth(String str) {
        if (str == null || str.isEmpty()) return 0;
        return UiRender.width(str);
    }

    // Single source of truth for the floating panel's bounds - this used to be
    // recomputed separately in render/click/scroll and could drift out of sync between them.
    // Small floating window now (Lunar/OneClient style) instead of filling the screen -
    // also just cheaper to redraw since there's far less area to touch each frame.
    // The layout is designed for at least MIN_PANEL_W x MIN_PANEL_H (the sidebar alone needs ~330 tall). On a smaller
    // window the whole menu is scaled down to fit instead of overlapping: everything is laid out and hit-tested in
    // "virtual" units (screen / uiScale) and drawn under a matching NanoVG scale. At normal sizes uiScale is 1.
    private static final int PANEL_W = 760, PANEL_H = 400;
    // Smallest virtual layout that still fits the sidebar (it needs ~330 tall). The scale stops
    // shrinking once the panel would get smaller than this, so the panel never clips.
    private static final int MIN_PANEL_W = PANEL_W, MIN_PANEL_H = PANEL_H;
    private float uiScale = 1f;

    private float fitScale() {
        float sx = (this.width - 16f) / MIN_PANEL_W, sy = (this.height - 16f) / MIN_PANEL_H;
        // No hard 0.4 floor: a very small window used to stop scaling there and clip the panel.
        return Math.max(0.25f, Math.min(1f, Math.min(sx, sy)));
    }

    private int vw() { return Math.round(this.width / uiScale); }
    private int vh() { return Math.round(this.height / uiScale); }

    // Wide, short panel (Lunar/OneClient style) instead of the old 640x440 box.
    private int[] getPanelBounds() {
        int panelW = Math.min(PANEL_W, vw() - 40);
        int panelH = Math.min(PANEL_H, vh() - 40);
        int panelX = (vw() - panelW) / 2;
        int panelY = (vh() - panelH) / 2;
        return new int[]{panelX, panelY, panelW, panelH};
    }

    // Content area is whatever's left of the panel after the sidebar - every content-page
    // render/click function below is handed this as if it were the whole panel, so none of
    // that per-page math needed to change when the sidebar was added.
    private int[] getContentBounds() {
        int[] p = getPanelBounds();
        return new int[]{p[0] + SIDEBAR_W, p[1], p[2] - SIDEBAR_W, p[3]};
    }

    private int getModGridCols(int contentW) {
        return contentW < 420 ? 1 : 2;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (isEditingHud) {
            HudModule hovered = hudModuleAt((int) mouseX, (int) mouseY);
            if (hovered != null) hovered.changeScale(verticalAmount > 0 ? 10 : -10);
            return true;
        }
        if (isEditingBadge) {
            badgeEditor.scrolled(verticalAmount);
            return true;
        }
        double vx = mouseX / uiScale, vy = mouseY / uiScale;
        if (activeTab == TAB_DCP && dcpChatActive() && dcpPage.scrolled(vx, vy, verticalAmount)) return true;
        if (activeTab == TAB_BROWSE) {
            themed(() -> browsePage.scrolled(vx, vy, verticalAmount));
            return true;
        }
        if (activeTab == TAB_SOCIAL && socialPage.scrolled(vx, vy, verticalAmount)) return true;
        if (activeTab == TAB_SCREENSHOTS && screenshotsPage.scrolled(vx, vy, verticalAmount)) return true;
        if (activeTab == TAB_PARTIES) {
            partyScroll.wheel(verticalAmount);
            return true;
        }
        if (activeTab == TAB_PROFILE) {
            profileScroll.wheel(verticalAmount);
            return true;
        }
        if (activeTab == TAB_SETTINGS) {
            settingsPageScroll.wheel(verticalAmount);
            return true;
        }
        if (activeTab == TAB_MODS && customizingModule != null) {
            settingsScroll.wheel(verticalAmount);
            return true;
        }
        if (activeTab == TAB_MODS && customizingModule == null && !isEditingHud) {
            clampScroll();
            modScroll.wheel(verticalAmount);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private void clampScroll() {
        int[] content = getContentBounds();
        int panelH = content[3];
        int cols = getModGridCols(content[2]);
        int totalMods = getFilteredModEntries().size();
        int maxRows = (int) Math.ceil((double) totalMods / cols);
        int contentH = maxRows * (MOD_CARD_H + 8) + 4;
        int viewportH = (panelH - 8) - (MODS_HEADER_H + 6 + 20 + 6); // matches renderBody's mods viewport
        modScroll.setMax(Math.max(0, contentH - viewportH + 10));
    }

    public void render(int mouseX, int mouseY, float delta) {
        DrawContext context = com.leatherclient.bridge.RenderCompat.legacyDrawContext();
        if (context != null) render(context, mouseX, mouseY, delta);
    }

    // Drawing moved to renderNvg(), called from FramebufferMixin AFTER MC blits its framebuffer -
    // NanoVG drawn inline here gets overwritten by that blit. render() now only polls input and
    // stashes the cursor position for the NanoVG pass to use for hover.
    private int lastMouseX, lastMouseY;
    private float lastDelta;

    @Override
    public void render(DrawContext context, int rawMouseX, int rawMouseY, float delta) {
        // We bypass Screen.render, so with no world nothing would clear the framebuffer and each frame
        // would pile onto the last (HUD editor trails); draw the vanilla panorama background there.
        if (net.minecraft.client.MinecraftClient.getInstance().world == null) {
            renderBackground(context, rawMouseX, rawMouseY, delta);
        }
        uiScale = isEditingHud ? 1f : fitScale(); // the HUD editor works in real screen units, so it never scales
        int mouseX = Math.round(rawMouseX / uiScale), mouseY = Math.round(rawMouseY / uiScale); // virtual units from here on
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        lastDelta = delta;

        HudManager.suppressLive = true; // live HUD stays hidden behind the menu; reset in removed()
        if (isEditingHud) renderEditorPreviews(context);
        if (isEditingBadge) badgeEditor.renderGame(context, uiScale, vw(), vh());

        boolean isMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        boolean isRightMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(1);

        // Input runs under the same theme scale as drawing, so width()-based hitboxes match the drawn text.
        UiRender.beginTheme(MenuTheme.FONT_SCALE, MenuTheme.RADIUS_SCALE);
        try {
            if (isMouseDown && !wasMouseDown) {
                handleMouseClick(mouseX, mouseY, 0);
            } else if (isRightMouseDown && !wasRightMouseDown) {
                handleMouseClick(mouseX, mouseY, 1);
            } else if (!isMouseDown && wasMouseDown) {
                handleMouseRelease(mouseX, mouseY, 0);
            } else if (isMouseDown && wasMouseDown) {
                handleMouseDrag(mouseX, mouseY, 0);
            }
        } finally {
            UiRender.endTheme();
        }

        wasMouseDown = isMouseDown;
        wasRightMouseDown = isRightMouseDown;
    }

    // Called from the framebuffer hook, inside a NanoVgRenderer.begin()/end() frame.
    public void renderNvg() {
        // Recompute the fit scale for the draw pass too. render() normally did it already, but a
        // window resize between the two passes left this frame drawing at the old scale, which is
        // what made the panel look like it only resized once and then stopped downscaling.
        uiScale = isEditingHud ? 1f : fitScale();
        Anim.frame();
        UiRender.saveScaled(uiScale);
        // The badge editor and HUD editor show real HUD output, so only the menu itself follows the theme.
        boolean themed = !isEditingHud && !isEditingBadge;
        if (themed) UiRender.beginTheme(MenuTheme.FONT_SCALE, MenuTheme.RADIUS_SCALE);
        try {
            renderBody(lastMouseX, lastMouseY, lastDelta);
        } finally {
            if (themed) UiRender.endTheme();
            UiRender.restoreScale();
        }
    }

    private static void themed(Runnable r) {
        UiRender.beginTheme(MenuTheme.FONT_SCALE, MenuTheme.RADIUS_SCALE);
        try {
            r.run();
        } finally {
            UiRender.endTheme();
        }
    }

    private static final int MOD_CARD_H = 34, MODS_HEADER_H = 40;

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    // Icon + label button (Back etc.): icon on the left, label fitted to what's left.
    private void iconButton(int x, int y, int w, int h, String label, int icon, boolean hover, int mouseX, int mouseY) {
        UiRender.roundedRect(x, y, w, h, 5, fx.color(label, hover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        float is = Math.min(10f, h - 8f);
        int ix = x + 8;
        drawIcon(icon, ix + is / 2f, y + h / 2f, is, MenuTheme.TEXT);
        String s = UiRender.fit(label, w - (int) is - 20, 8.5f);
        UiRender.text(s, ix + (int) is + 5, y + (h - 9) / 2, MenuTheme.TEXT, 8.5f);
    }

    private static final int ICON_GEAR = 0, ICON_MOVE = 1, ICON_GRID = 2, ICON_IMAGE = 3, ICON_USER = 4, ICON_CHAT = 5,
            ICON_USERS = 6, ICON_SHIELD = 7, ICON_DOWNLOAD = 8, ICON_BACK = 9;

    private static void drawIcon(int icon, float cx, float cy, float size, int color) {
        switch (icon) {
            case ICON_GEAR: com.leatherclient.mod.util.UiIcons.gear(cx, cy, size, color); break;
            case ICON_MOVE: com.leatherclient.mod.util.UiIcons.move(cx, cy, size, color); break;
            case ICON_GRID: com.leatherclient.mod.util.UiIcons.grid(cx, cy, size, color); break;
            case ICON_IMAGE: com.leatherclient.mod.util.UiIcons.image(cx, cy, size, color); break;
            case ICON_USER: com.leatherclient.mod.util.UiIcons.user(cx, cy, size, color); break;
            case ICON_CHAT: com.leatherclient.mod.util.UiIcons.chat(cx, cy, size, color); break;
            case ICON_USERS: com.leatherclient.mod.util.UiIcons.users(cx, cy, size, color); break;
            case ICON_SHIELD: com.leatherclient.mod.util.UiIcons.shield(cx, cy, size, color); break;
            case ICON_DOWNLOAD: com.leatherclient.mod.util.UiIcons.download(cx, cy, size, color); break;
            case ICON_BACK: com.leatherclient.mod.util.UiIcons.arrowLeft(cx, cy, size, color); break;
            default: break;
        }
    }

    private void renderBody(int mouseX, int mouseY, float delta) {
        if (isEditingBadge) {
            badgeEditor.renderNvg(mouseX, mouseY, vw(), vh());
            return;
        }

        if (isEditingHud) {
            UiRender.fill(0, 0, vw(), vh(), 0x22000000);
            renderEditHudMode(mouseX, mouseY);
            return;
        }

        // If the connection dropped while viewing a Leather Network page, bail back to Mods so we
        // never show a gated page the user can no longer navigate away from via the (dimmed) nav.
        if (isNetworkTab(activeTab)) {
            com.leatherclient.mod.network.LeatherNetworkClient n = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
            if (n == null || !n.isConnected()) {
                activeTab = TAB_MODS;
                customizingModule = null;
            }
        }

        // Dim backdrop behind the panel (toggleable in Settings; skipped in performance mode).
        if (LeatherConfig.isMenuBackdrop() && !LeatherConfig.isSuperDuperFastMode()) {
            UiRender.fill(0, 0, vw(), vh(), 0x40000000);
        }

        int[] bounds = getPanelBounds();
        int panelX = bounds[0], panelY = bounds[1], panelW = bounds[2], panelH = bounds[3];

        // Sleek Container Window with Rounded Corners
        UiRender.roundedRect(panelX, panelY, panelW, panelH, 10,
                LeatherConfig.isMenuTransparent() ? MenuTheme.PANEL : MenuTheme.PANEL_SOLID);

        int[] content = getContentBounds();
        int contentX = content[0], contentY = content[1], contentW = content[2], contentH = content[3];

        renderSidebar(mouseX, mouseY, panelX, panelY, panelH);

        // Divider between sidebar and content
        UiRender.fill(contentX, panelY + 10, 1, panelH - 20, MenuTheme.DIVIDER);

        int headerH = MODS_HEADER_H;

        if (activeTab == TAB_BROWSE) {
            browsePage.render(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_SOCIAL) {
            socialPage.render(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_DCP) {
            renderDcp(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_SETTINGS) {
            renderSettings(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_PRIVACY) {
            renderPrivacy(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_PARTIES) {
            renderParties(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_PROFILE) {
            renderProfile(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (activeTab == TAB_SCREENSHOTS) {
            screenshotsPage.render(contentX + 16, contentY + 12, contentW - 32, contentH - 20, mouseX, mouseY);
        } else if (customizingModule != null) {
            int settingsY1 = contentY + headerH + 4;
            int settingsY2 = contentY + contentH - 8;

            settingsScroll.tick();
            UiRender.scissor(contentX + 8, settingsY1, contentW - 16, settingsY2 - settingsY1);
            UiRender.pushOffset(-settingsScroll.frac());
            boolean inView = mouseY >= settingsY1 && mouseY <= settingsY2;
            int bottom = renderModuleSettingsTab(inView ? mouseX : -10000, inView ? mouseY : -10000, contentX, contentY, contentW, contentH);
            UiRender.restoreScale();
            UiRender.clearScissor();
            settingsScroll.setMax(bottom + settingsScroll.offset() - (settingsY2 - 8));
            settingsScroll.drawBar(contentX + contentW - 9, settingsY1 + 2, settingsY2 - settingsY1 - 4, false);
        } else {
            UiRender.text("Modules", contentX + 16, contentY + 14, MenuTheme.TEXT, 13f);

            int searchY = contentY + headerH + 6;
            int searchH = 20;
            renderModSearchBox(mouseX, mouseY, contentX + 16, searchY, contentW - 32, searchH);

            int viewportY1 = searchY + searchH + 6;
            int viewportY2 = contentY + contentH - 8;

            clampScroll();
            modScroll.tick();
            UiRender.scissor(contentX + 8, viewportY1, contentW - 16, viewportY2 - viewportY1);
            UiRender.pushOffset(-modScroll.frac());
            renderModsGrid(mouseX, mouseY, contentX, contentY, contentW, contentH, viewportY1, viewportY2);
            UiRender.restoreScale();
            UiRender.clearScissor();
            modScroll.drawBar(contentX + contentW - 11, viewportY1 + 2, viewportY2 - viewportY1 - 4, false);
        }
    }

    private boolean isNetworkTab(int tab) {
        return tab == TAB_SOCIAL || tab == TAB_PROFILE || tab == TAB_PARTIES || tab == TAB_PRIVACY;
    }

    // Clean settings screen (opened by the gear). Each row toggles a real client setting; the whole
    // row is the hitbox, and settingsHits index maps to the setting handled in handleMouseClick.
    private void renderSettings(int x, int y, int w, int h, int mouseX, int mouseY) {
        settingsHits.clear();
        UiRender.text("Settings", x, y + 2, MenuTheme.TEXT, 13f);
        int listY = y + 26;
        int listH = Math.max(0, h - 26);
        boolean inView = in(mouseX, mouseY, x, listY, w, listH);
        int mx = inView ? mouseX : -10000, my = inView ? mouseY : -10000;
        settingsPageScroll.tick();
        int rowW = settingsPageScroll.scrollable() ? w - 6 : w;
        UiRender.scissor(x, listY, w, listH);
        UiRender.pushOffset(-settingsPageScroll.frac());
        int ry = listY + 2 - settingsPageScroll.offset();
        ry = settingRow(x, ry, rowW, "Performance mode", "Disables shadows and extras for max FPS.", LeatherConfig.isSuperDuperFastMode(), mx, my);
        ry = settingRow(x, ry, rowW, "Menu backdrop", "Dim the game behind this menu.", LeatherConfig.isMenuBackdrop(), mx, my);
        ry = settingRow(x, ry, rowW, "Transparent background", "Make the menu panel see-through.", LeatherConfig.isMenuTransparent(), mx, my);
        ry = settingRow(x, ry, rowW, "Sidebar icons", "Show icons next to sidebar tabs.", LeatherConfig.isMenuIcons(), mx, my);
        ry = settingRow(x, ry, rowW, "HUD backgrounds", "Dark panel behind your HUD modules.", LeatherConfig.isHudBackgrounds(), mx, my);
        String[] modes = {"Popup", "Chat", "Both"};
        ry = drawCycleRow(settingsHits, x, ry, rowW, "Message alerts", "How new DogeGage and Leather messages show up.", modes[LeatherConfig.getMessageAlerts()], mx, my);
        ry = drawStepperRow(settingsHits, x, ry, rowW, "HUD corner radius", "Roundness of HUD module boxes. 0 is square.", LeatherConfig.getCornerRadius(), mx, my);
        ry = settingRow(x, ry, rowW, "Custom badge", "Change how your badges look in chat, tab and nametags.", LeatherConfig.isBadgeCustom(), mx, my);
        if (LeatherConfig.isBadgeCustom()) ry = drawCycleRow(settingsHits, x, ry, rowW, "Badge editor", "Move it, resize it and see it live.", "Open", mx, my);
        UiRender.restoreScale();
        UiRender.clearScissor();
        settingsPageScroll.setMax((ry + settingsPageScroll.offset()) - (listY + listH));
        settingsPageScroll.drawBar(x + w - 3, listY + 2, listH - 4, false);
    }

    // [-] value [+] row; adds two hitboxes (minus, then plus) after the previous rows' hits. Shows a live sample of the radius.
    private int drawStepperRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, int value, int mouseX, int mouseY) {
        int rh = 40;
        UiRender.roundedRect(x, y, w, rh, 7, MenuTheme.CARD);
        int bs = 20, plusX = x + w - bs - 12, valW = 28, valX = plusX - valW, minusX = valX - bs, by = y + (rh - bs) / 2;
        int sw = 44, sh = 22, sx = minusX - sw - 14, sy = y + (rh - sh) / 2; // live sample: a module-style box at the chosen radius
        rowText(x, y, sx - 10 - x, label, desc);
        boolean mh = in(mouseX, mouseY, minusX, by, bs, bs);
        boolean ph = in(mouseX, mouseY, plusX, by, bs, bs);
        UiRender.roundedRect(minusX, by, bs, bs, 5, fx.color(MINUS_KEY, mh, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        com.leatherclient.mod.util.UiIcons.minus(minusX + bs / 2f, by + bs / 2f, 10f, MenuTheme.TEXT);
        UiRender.textCentered(String.valueOf(value), valX + valW / 2f, by + bs / 2f, MenuTheme.TEXT, 9f);
        UiRender.roundedRect(plusX, by, bs, bs, 5, fx.color(PLUS_KEY, ph, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        com.leatherclient.mod.util.UiIcons.plus(plusX + bs / 2f, by + bs / 2f, 10f, MenuTheme.TEXT);
        // Drawn straight through NanoVG: the sample must show the exact HUD radius, not the theme-scaled one.
        com.leatherclient.mod.util.NanoVgRenderer.roundedRect(sx, sy, sw, sh, Math.min(value, sh / 2f), 0x88000000);
        com.leatherclient.mod.util.NanoVgRenderer.roundedRect(sx, sy, sw, sh, Math.min(value, sh / 2f), 0x33FFFFFF);
        hits.add(new int[]{minusX, by, bs, bs});
        hits.add(new int[]{plusX, by, bs, bs});
        return y + rh + 8;
    }

    private static final Object MINUS_KEY = new Object(), PLUS_KEY = new Object(), BACK_KEY = new Object(),
            KEYBIND_KEY = new Object(), ZOOMMODE_KEY = new Object(), GEAR_KEY = new Object(),
            INVITE_KEY = new Object(), LEAVE_KEY = new Object(), DCP_ACK_KEY = new Object(), DCP_BTN_KEY = new Object(),
            EXIT_EDIT_KEY = new Object();

    // Label + description on the left of a settings row, both cut to fit before the row's control.
    private void rowText(int x, int y, int maxW, String label, String desc) {
        UiRender.text(UiRender.fit(label, maxW - 12), x + 12, y + 8, MenuTheme.TEXT);
        UiRender.text(UiRender.fit(desc, maxW - 12, 7.5f), x + 12, y + 22, MenuTheme.TEXT2, 7.5f);
    }

    // A row whose button cycles through a few values (click anywhere on the row).
    private int drawCycleRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, String value, int mouseX, int mouseY) {
        int rh = 40;
        boolean hover = in(mouseX, mouseY, x, y, w, rh);
        float t = fx.value(label, hover);
        UiRender.roundedRect(x, y, w, rh, 7, MenuTheme.mix(MenuTheme.CARD, MenuTheme.CARD_HOVER, t));
        int pw = Math.max(46, UiRender.width(value, 8.5f) + 20), ph = 18, px = x + w - pw - 12, py = y + (rh - ph) / 2;
        rowText(x, y, px - 10 - x, label, desc);
        UiRender.roundedRect(px, py, pw, ph, ph / 2f, MenuTheme.mix(MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER, t));
        UiRender.textCentered(value, px + pw / 2f, py + ph / 2f, MenuTheme.ON_ACCENT, 8.5f);
        hits.add(new int[]{x, y, w, rh});
        return y + rh + 8;
    }

    private int settingRow(int x, int y, int w, String label, String desc, boolean on, int mouseX, int mouseY) {
        return drawToggleRow(settingsHits, x, y, w, label, desc, on, mouseX, mouseY);
    }

    // On/off row: the whole row is the hitbox, the switch on the right shows the state.
    private int drawToggleRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, boolean on, int mouseX, int mouseY) {
        int rh = 40;
        boolean hover = in(mouseX, mouseY, x, y, w, rh);
        UiRender.roundedRect(x, y, w, rh, 7, fx.color(label, hover, MenuTheme.CARD, MenuTheme.CARD_HOVER));
        int tx = x + w - MenuToggle.W - 12, ty = y + (rh - MenuToggle.H) / 2;
        rowText(x, y, tx - 10 - x, label, desc);
        MenuToggle.draw("row:" + label, tx, ty, on, hover);
        hits.add(new int[]{x, y, w, rh});
        return y + rh + 8;
    }

    private void renderPrivacy(int x, int y, int w, int h, int mouseX, int mouseY) {
        privacyHits.clear();
        UiRender.text("Privacy settings", x, y + 2, MenuTheme.TEXT, 13f);
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p = profile();
        boolean anyoneMsg = p == null || !p.friendsOnlyMessages;
        boolean discordPub = p != null && p.discordPublic;
        int ry = y + 28;
        ry = drawToggleRow(privacyHits, x, ry, w, "Let anyone message you", "When off, only friends can message you.", anyoneMsg, mouseX, mouseY);
        ry = drawToggleRow(privacyHits, x, ry, w, "Show Discord publicly", "Let others see your linked Discord.", discordPub, mouseX, mouseY);
    }

    private void renderParties(int x, int y, int w, int h, int mouseX, int mouseY) {
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        com.leatherclient.mod.network.LeatherNetworkClient.PartyData party = net != null ? net.getParty() : null;
        boolean inParty = party != null && party.members != null && !party.members.isEmpty();
        UiRender.text("Parties", x, y + 2, MenuTheme.TEXT, 13f);
        UiRender.text(inParty ? party.members.size() + " members" : "You're not in a party", x, y + 20, MenuTheme.TEXT2, 7.5f);

        int composerH = 22;
        int listY1 = y + 36;
        int listY2 = y + h - composerH - 10;

        if (inParty) {
            partyScroll.tick();
            UiRender.scissor(x, listY1, w, listY2 - listY1);
            UiRender.pushOffset(-partyScroll.frac());
            int ry = listY1 - partyScroll.offset();
            for (com.leatherclient.mod.network.LeatherNetworkClient.PartyMemberData m : party.members) {
                int rh = 32;
                if (ry + rh < listY1 - 1 || ry > listY2) { ry += rh + 4; continue; }
                UiRender.roundedRect(x, ry, w, rh, 6, MenuTheme.CARD);
                int av = 24;
                UiRender.roundedRect(x + 4, ry + 4, av, av, av / 2, MenuTheme.CONTROL_HOVER);
                String letter = (m.mcName != null && !m.mcName.isEmpty()) ? m.mcName.substring(0, 1).toUpperCase() : "?";
                UiRender.text(letter, x + 4 + (av - UiRender.width(letter)) / 2, ry + 12, MenuTheme.TEXT);
                UiRender.text(UiRender.fit(m.mcName, w - 44), x + 36, ry + 7, MenuTheme.TEXT);
                boolean leader = party.leaderName != null && party.leaderName.equals(m.mcName);
                UiRender.text((leader ? "Leader" : "Member") + " · " + (m.online ? "Online" : "Offline"),
                        x + 36, ry + 19, m.online ? MenuTheme.ONLINE : MenuTheme.MUTED, 7.5f);
                ry += rh + 4;
            }
            UiRender.restoreScale();
            UiRender.clearScissor();
            partyScroll.setMax(ry - 4 + partyScroll.offset() - listY2);
            partyScroll.drawBar(x + w - 3, listY1, listY2 - listY1, false);
        } else {
            partyScroll.reset();
        }

        // Footer: invite input + Invite button, and Leave party (if in one)
        partyInviteH = composerH; partyInviteY = y + h - composerH - 6;
        partyInviteBtnW = 52; partyLeaveW = inParty ? 72 : 0;
        int rightEnd = x + w;
        partyLeaveX = rightEnd - partyLeaveW;
        partyLeaveY = partyInviteY; partyLeaveH = composerH;
        partyInviteBtnX = (inParty ? partyLeaveX - 6 : rightEnd) - partyInviteBtnW;
        partyInviteX = x; partyInviteW = partyInviteBtnX - 6 - x;
        UiRender.roundedRect(partyInviteX, partyInviteY, partyInviteW, partyInviteH, 6, MenuTheme.INPUT);
        if (partyInviteFocused || !partyInviteBuffer.isEmpty())
            UiRender.text(UiRender.fitTail(partyInviteBuffer + (partyInviteFocused ? "_" : ""), partyInviteW - 16, UiRender.TEXT), partyInviteX + 8, partyInviteY + 7, MenuTheme.TEXT);
        else
            UiRender.text(UiRender.fit("Invite player by name", partyInviteW - 16), partyInviteX + 8, partyInviteY + 7, MenuTheme.MUTED);
        boolean invHover = mouseX >= partyInviteBtnX && mouseX <= partyInviteBtnX + partyInviteBtnW && mouseY >= partyInviteY && mouseY <= partyInviteY + partyInviteH;
        UiRender.roundedRect(partyInviteBtnX, partyInviteY, partyInviteBtnW, partyInviteH, 6, fx.color(INVITE_KEY, invHover, MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.textCentered(UiRender.fit("Invite", partyInviteBtnW - 6), partyInviteBtnX + partyInviteBtnW / 2f, partyInviteY + partyInviteH / 2f, MenuTheme.ON_ACCENT, UiRender.TEXT);
        if (inParty) {
            boolean lvHover = mouseX >= partyLeaveX && mouseX <= partyLeaveX + partyLeaveW && mouseY >= partyLeaveY && mouseY <= partyLeaveY + partyLeaveH;
            UiRender.roundedRect(partyLeaveX, partyLeaveY, partyLeaveW, partyLeaveH, 6, MenuTheme.mix(MenuTheme.CARD, MenuTheme.DANGER, 0.12f + 0.13f * fx.value(LEAVE_KEY, lvHover)));
            UiRender.textCentered(UiRender.fit("Leave", partyLeaveW - 6), partyLeaveX + partyLeaveW / 2f, partyLeaveY + partyLeaveH / 2f, MenuTheme.DANGER, UiRender.TEXT);
        }
    }

    private void renderProfile(int x, int y, int w, int h, int mouseX, int mouseY) {
        profileHits.clear();
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p = profile();
        UiRender.text("Profile", x, y + 2, MenuTheme.TEXT, 13f);
        if (p == null) { UiRender.text("Loading profile…", x, y + 28, MenuTheme.TEXT2); return; }
        if (net != null) net.requestCosmetics(false);

        int cardY = y + 26;
        UiRender.roundedRect(x, cardY, w, 66, 8, MenuTheme.CARD);
        int av = 46, avX = x + 12, avY = cardY + 10;
        String skinUser = (p.name != null && !p.name.isEmpty())
                ? p.name
                : com.leatherclient.mod.network.LeatherNetworkClient.getLocalPlayerUsername();
        int skinImg = (skinUser != null && !skinUser.isEmpty()) ? UiRender.skin(skinUser) : -1;
        if (skinImg >= 0) {
            UiRender.image(skinImg, avX, avY, av, av, 8);
        } else {
            UiRender.roundedRect(avX, avY, av, av, av / 2, MenuTheme.CONTROL_HOVER);
            String letter = (p.name != null && !p.name.isEmpty()) ? p.name.substring(0, 1).toUpperCase() : "?";
            UiRender.text(letter, avX + (av - UiRender.width(letter, 20f)) / 2, avY + 13, MenuTheme.TEXT, 20f);
        }
        UiRender.text(UiRender.fit(p.name != null ? p.name : "", w - 150, 12f), x + 70, cardY + 13, MenuTheme.TEXT, 12f);
        String sub = (p.rank != null ? p.rank : "Player") + (p.role != null && !p.role.isEmpty() ? " · " + p.role : "");
        UiRender.text(UiRender.fit(sub, w - 150), x + 70, cardY + 31, MenuTheme.ACCENT);
        if (p.discordPublic && p.discordUsername != null && !p.discordUsername.isEmpty())
            UiRender.text(UiRender.fit("Discord: " + p.discordUsername, w - 150, 7.5f), x + 70, cardY + 45, MenuTheme.TEXT2, 7.5f);
        else
            UiRender.text("Cosmetics below show on your character for everyone", x + 70, cardY + 47, MenuTheme.MUTED, 7f);

        // Equipped preview on the right of the card: the real badge icon above a mini cape.
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData equipped = p;
        int prevX = x + w - 96;
        com.leatherclient.mod.network.LeatherNetworkClient.BadgeData eqBadge = null;
        if (net != null) {
            for (com.leatherclient.mod.network.LeatherNetworkClient.BadgeData b : net.getBadgeCatalog()) {
                if (b.id != null && b.id.equals(equipped.badgeType)) { eqBadge = b; break; }
            }
        }
        if (eqBadge != null) drawBadgeArt(eqBadge, prevX, cardY + 8, 26, 1f);
        else {
            UiRender.roundedRect(prevX, cardY + 8, 26, 26, 13, MenuTheme.CONTROL);
            UiRender.textCentered("B", prevX + 13, cardY + 21, MenuTheme.MUTED, 10f);
        }
        if (equipped.equippedBackPaper != null && !equipped.equippedBackPaper.isEmpty() && !"none".equalsIgnoreCase(equipped.equippedBackPaper)) {
            int img = UiRender.remoteImage("cape:" + equipped.equippedBackPaper,
                    com.leatherclient.mod.api.LeatherApi.assetBase() + "/assets/back-papers/" + equipped.equippedBackPaper + ".png");
            int cw = 26, ch = 38;
            if (img >= 0) UiRender.image(img, prevX + 36, cardY + 8, cw, ch, 3, 1f);
            else UiRender.roundedRect(prevX + 36, cardY + 8, cw, ch, 3, MenuTheme.INPUT);
        }

        int listTop = cardY + 66 + 14;
        String cosmeticError = net != null ? net.getCosmeticError() : null;
        if (cosmeticError != null && !cosmeticError.isEmpty()) {
            UiRender.text(UiRender.fit("Error: " + cosmeticError, w, 9f), x, listTop, MenuTheme.DANGER, 9f);
            listTop += 12;
        }
        int viewH = Math.max(24, (y + h) - listTop);
        profileScroll.tick();
        UiRender.scissor(x, listTop, w, viewH);
        UiRender.pushOffset(-profileScroll.frac());

        int cy = listTop - profileScroll.offset();
        int gap = 8;

        UiRender.text("Back papers", x, cy, MenuTheme.TEXT_SOFT, 9f);
        java.util.List<String> capes = new java.util.ArrayList<>();
        capes.add(null);
        if (net != null) capes.addAll(net.getOwnedCapes());
        cy += 13;
        int tw = 58, artW = tw - 8, artH = Math.round(artW * 1.6f), tileH = artH + 18;
        int cols = Math.max(1, (w + gap) / (tw + gap));
        for (int i = 0; i < capes.size(); i++) {
            int cx = x + (i % cols) * (tw + gap);
            int ty = cy + (i / cols) * (tileH + gap);
            drawCapeTile(net, p, capes.get(i), cx, ty, tw, artH, tileH, mouseX, mouseY);
        }
        cy += ((capes.size() + cols - 1) / cols) * (tileH + gap) + 6;

        UiRender.text("Badges", x, cy, MenuTheme.TEXT_SOFT, 9f);
        cy += 13;
        java.util.List<com.leatherclient.mod.network.LeatherNetworkClient.BadgeData> badges = new java.util.ArrayList<>();
        if (net != null) {
            badges.addAll(net.getBadgeCatalog());
            if (badges.isEmpty()) { // catalogue still loading: show what is owned so the section isn't blank
                for (String id : net.getOwnedBadges()) {
                    com.leatherclient.mod.network.LeatherNetworkClient.BadgeData b = new com.leatherclient.mod.network.LeatherNetworkClient.BadgeData();
                    b.id = id;
                    b.name = net.capeName(id);
                    b.color = "#9A9AA0";
                    badges.add(b);
                }
            }
        }
        int bw = 54, bh = 62;
        int bcols = Math.max(1, (w + gap) / (bw + gap));
        for (int i = 0; i < badges.size(); i++) {
            int bx = x + (i % bcols) * (bw + gap);
            int by = cy + (i / bcols) * (bh + gap);
            drawBadgeTile(net, p, badges.get(i), bx, by, bw, bh, mouseX, mouseY);
        }
        cy += badges.isEmpty() ? 0 : ((badges.size() + bcols - 1) / bcols) * (bh + gap);

        if (!badges.isEmpty()) {
            int total = net != null ? net.getOwnedBadges().size() : 0;
            UiRender.text("Locked badges are shown greyed out", x, cy + 2, MenuTheme.MUTED, 7f);
            if (total > 0) UiRender.text(total + " owned", x + w - UiRender.width(total + " owned", 7f), cy + 2, MenuTheme.MUTED, 7f);
            cy += 12;
        } else if (net != null && !net.isCosmeticsLoaded()) {
            UiRender.text("Loading your locker…", x, cy + 2, MenuTheme.MUTED, 8f);
            cy += 14;
        }

        UiRender.restoreScale();
        UiRender.clearScissor();
        profileScroll.setMax(cy + profileScroll.offset() - (listTop + viewH) + 4);
        profileScroll.drawBar(x + w - 3, listTop + 1, viewH - 2, false);
    }

    private void drawCapeTile(com.leatherclient.mod.network.LeatherNetworkClient net,
                              com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p,
                              String id, int x, int y, int tw, int artH, int tileH, int mouseX, int mouseY) {
        boolean none = id == null;
        boolean on = none
            ? (p.equippedBackPaper == null || p.equippedBackPaper.isEmpty() || "none".equalsIgnoreCase(p.equippedBackPaper))
            : id.equals(p.equippedBackPaper);
        boolean hover = mouseX >= x && mouseX <= x + tw && mouseY >= y && mouseY <= y + tileH;
        int bg = hover ? MenuTheme.CARD_HOVER : on ? MenuTheme.mix(MenuTheme.CARD, MenuTheme.ACCENT, 0.08f) : MenuTheme.CARD;
        UiRender.roundedRect(x, y, tw, tileH, 7, bg);
        if (on) { // ring before the art: roundedOutline() fills the whole rect with the border colour
            UiRender.roundedRect(x, y, tw, tileH, 7, MenuTheme.ACCENT);
            UiRender.roundedRect(x + 2, y + 2, tw - 4, tileH - 4, 5, bg);
        }

        int ax = x + 4, ay = y + 4, aw = tw - 8;
        if (none) {
            com.leatherclient.mod.util.UiIcons.close(ax + aw / 2f, ay + artH / 2f, 16f, MenuTheme.MUTED);
        } else {
            int img = UiRender.remoteImage("cape:" + id,
                    com.leatherclient.mod.api.LeatherApi.assetBase() + "/assets/back-papers/" + id + ".png");
            if (img >= 0) UiRender.image(img, ax, ay, aw, artH, 3, 1f);
            else {
                UiRender.roundedRect(ax, ay, aw, artH, 3, MenuTheme.INPUT);
                UiRender.textCentered("…", ax + aw / 2f, ay + artH / 2f, MenuTheme.MUTED, 10f);
            }
        }

        String label = none ? "None" : (net != null ? net.capeName(id) : id);
        UiRender.textCentered(UiRender.fit(label, tw - 6, 6.5f), x + tw / 2f, y + artH + 9,
                on ? MenuTheme.ACCENT : MenuTheme.TEXT_SOFT, 6.5f);
        profileHits.add(new Object[]{new int[]{x, y, tw, tileH}, "cape", none ? "" : id});
    }

    private void drawBadgeTile(com.leatherclient.mod.network.LeatherNetworkClient net,
                               com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p,
                               com.leatherclient.mod.network.LeatherNetworkClient.BadgeData b,
                               int x, int y, int bw, int bh, int mouseX, int mouseY) {
        boolean owned = "default".equals(b.id) || (net != null && net.getOwnedBadges().contains(b.id));
        boolean on = b.id != null && b.id.equals(p.badgeType);
        boolean hover = owned && mouseX >= x && mouseX <= x + bw && mouseY >= y && mouseY <= y + bh;
        int bg = hover ? MenuTheme.CARD_HOVER : on ? MenuTheme.mix(MenuTheme.CARD, MenuTheme.ACCENT, 0.08f) : MenuTheme.CARD;
        UiRender.roundedRect(x, y, bw, bh, 7, bg);
        if (on) { // same: ring first, art after
            UiRender.roundedRect(x, y, bw, bh, 7, MenuTheme.ACCENT);
            UiRender.roundedRect(x + 2, y + 2, bw - 4, bh - 4, 5, bg);
        }

        int icon = 30, ix = x + (bw - icon) / 2, iy = y + 6;
        if (b.color != null) {
            // A soft disc in the badge colour behind the art, so even a mostly-outline icon reads.
            UiRender.roundedRect(ix - 2, iy - 2, icon + 4, icon + 4, (icon + 4) / 2f,
                    com.leatherclient.mod.util.BadgeIcon.tint(b.color, on || hover ? 0.22f : 0.12f));
        }
        drawBadgeArt(b, ix, iy, icon, owned ? 1f : 0.4f);

        String name = b.name != null && !b.name.isEmpty() ? b.name : (b.id != null ? b.id : "Badge");
        UiRender.textCentered(UiRender.fit(name, bw - 6, 6.5f), x + bw / 2f, y + icon + 11,
                on ? MenuTheme.ACCENT : owned ? MenuTheme.TEXT_SOFT : MenuTheme.DISABLED, 6.5f);
        profileHits.add(new Object[]{new int[]{x, y, bw, bh}, "badge", owned && b.id != null ? b.id : ""});
    }

    // Draws the composited badge icon (fill mask tinted with the badge colour + outline) at the given box.
    private void drawBadgeArt(com.leatherclient.mod.network.LeatherNetworkClient.BadgeData b, int x, int y, int size, float alpha) {
        if (b == null || b.id == null) return;
        String base = com.leatherclient.mod.api.LeatherApi.assetBase();
        String fill = b.fillUrl != null && !b.fillUrl.isEmpty() ? b.fillUrl : "/assets/badges/fill.png";
        String outline = b.outlineUrl != null && !b.outlineUrl.isEmpty() ? b.outlineUrl : "/assets/badges/outline.png";
        String color = b.color != null ? b.color : "#FFFFFF";
        int img = UiRender.asyncImage("leatherbadge:" + b.id + ":" + color,
                () -> com.leatherclient.mod.util.BadgeIcon.compose(base + fill, base + outline, color));
        if (img >= 0) {
            UiRender.image(img, x, y, size, size, 0, alpha);
        } else {
            UiRender.roundedRect(x, y, size, size, size / 2f, com.leatherclient.mod.util.BadgeIcon.tint(color, 0.3f * alpha));
            int px = size / 3;
            UiRender.roundedRect(x + px, y + px, size - px * 2, size - px * 2, (size - px * 2) / 2f, com.leatherclient.mod.util.BadgeIcon.tint(color, 0.7f * alpha));
        }
    }

    // DogeGage Chat tab. Only the one-time beta warning exists so far; nothing else is wired up.
    private void renderDcp(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.text("DCP", x, y + 2, MenuTheme.TEXT, 13f);
        UiRender.text("DogeGage Chat", x, y + 20, MenuTheme.TEXT2, 7.5f);

        if (LeatherConfig.isDcpBetaAcknowledged()) {
            if (com.leatherclient.mod.dcp.DcpLink.state() == com.leatherclient.mod.dcp.DcpLink.State.LINKED) {
                dcpPage.render(x, y + 40, w, h - 40, mouseX, mouseY);
                return;
            }
            renderDcpLink(x, y + 40, Math.min(360, w), mouseX, mouseY);
            return;
        }

        int cw = Math.min(320, w), ch = 132, cx = x + (w - cw) / 2, cy = y + Math.max(40, (h - ch) / 2 - 20);
        UiRender.roundedRect(cx, cy, cw, ch, 8, MenuTheme.CARD);
        UiRender.roundedRect(cx, cy, 3, ch, 2, MenuTheme.WARNING);
        UiRender.text("DCP is in beta", cx + 16, cy + 14, MenuTheme.TEXT, 11f);
        String[] lines = {
            "This feature is in beta. Some things may not work",
            "as expected, and there may be security issues.",
            "Don't rely on it for anything sensitive."
        };
        for (int i = 0; i < lines.length; i++) UiRender.text(UiRender.fit(lines[i], cw - 24, 8f), cx + 16, cy + 36 + i * 13, MenuTheme.TEXT_SOFT, 8f);

        dcpAckW = 120; dcpAckH = 24; dcpAckX = cx + 16; dcpAckY = cy + ch - dcpAckH - 14;
        boolean hover = mouseX >= dcpAckX && mouseX <= dcpAckX + dcpAckW && mouseY >= dcpAckY && mouseY <= dcpAckY + dcpAckH;
        UiRender.roundedRect(dcpAckX, dcpAckY, dcpAckW, dcpAckH, 6, fx.color(DCP_ACK_KEY, hover, MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.textCentered(UiRender.fit("I understand", dcpAckW - 10, 8.5f), dcpAckX + dcpAckW / 2f, dcpAckY + dcpAckH / 2f, MenuTheme.ON_ACCENT, 8.5f);
    }

    private boolean dcpChatActive() {
        return LeatherConfig.isDcpBetaAcknowledged() && com.leatherclient.mod.dcp.DcpLink.state() == com.leatherclient.mod.dcp.DcpLink.State.LINKED;
    }

    // Link card: shows the DogeGage Chat link state with one action button. Linking only; no chat yet.
    private void renderDcpLink(int x, int y, int w, int mouseX, int mouseY) {
        com.leatherclient.mod.dcp.DcpLink.State st = com.leatherclient.mod.dcp.DcpLink.state();
        com.leatherclient.mod.dcp.DcpLink.verifyAsync();
        String title, body, button = null;
        int bodyColor = MenuTheme.TEXT_SOFT;
        switch (st) {
            case LINKED: {
                String name = com.leatherclient.mod.dcp.DcpLink.accountName();
                title = "Account linked";
                body = name != null ? "Signed in as " + name + "." : "Checking your link…";
                button = "Unlink";
                break;
            }
            case WAITING: title = "Waiting for your browser"; body = com.leatherclient.mod.dcp.DcpLink.message(); button = "Cancel"; break;
            case EXCHANGING: title = "Linking…"; body = com.leatherclient.mod.dcp.DcpLink.message(); break;
            case FAILED: title = "Link failed"; body = com.leatherclient.mod.dcp.DcpLink.message(); bodyColor = MenuTheme.DANGER; button = "Try again"; break;
            default: title = "Link DogeGage Chat"; body = "Connect your DogeGage Chat account. Your browser will open to approve it."; button = "Link account";
        }
        int ch = 96;
        UiRender.roundedRect(x, y, w, ch, 8, MenuTheme.CARD);
        UiRender.text(UiRender.fit(title, w - 28, 10f), x + 14, y + 12, MenuTheme.TEXT, 10f);
        String shown = body == null ? "" : body;
        int maxW = w - 28;
        int ly = y + 30;
        while (!shown.isEmpty() && ly < y + 62) { // simple word wrap
            int cut = shown.length();
            while (cut > 1 && UiRender.width(shown.substring(0, cut), 8f) > maxW) {
                int sp = shown.lastIndexOf(' ', cut - 1);
                cut = sp > 0 ? sp : cut - 1;
            }
            UiRender.text(shown.substring(0, cut), x + 14, ly, bodyColor, 8f);
            shown = shown.substring(cut).trim();
            ly += 12;
        }
        if (st == com.leatherclient.mod.dcp.DcpLink.State.LINKED)
            UiRender.text(UiRender.fit("Revoke devices anytime at chat.dogegage.com/linkmc", w - 28, 7f), x + 14, y + 66, MenuTheme.MUTED, 7f);
        dcpBtnW = 0; dcpBtnH = 0;
        if (button != null) {
            dcpBtnW = 110; dcpBtnH = 22; dcpBtnX = x + 14; dcpBtnY = y + ch - dcpBtnH - 10;
            boolean hover = mouseX >= dcpBtnX && mouseX <= dcpBtnX + dcpBtnW && mouseY >= dcpBtnY && mouseY <= dcpBtnY + dcpBtnH;
            boolean secondary = st == com.leatherclient.mod.dcp.DcpLink.State.LINKED || st == com.leatherclient.mod.dcp.DcpLink.State.WAITING;
            float bt = fx.value(DCP_BTN_KEY, hover);
            UiRender.roundedRect(dcpBtnX, dcpBtnY, dcpBtnW, dcpBtnH, 6, secondary ? MenuTheme.mix(MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER, bt) : MenuTheme.mix(MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER, bt));
            UiRender.textCentered(UiRender.fit(button, dcpBtnW - 10, 8.5f), dcpBtnX + dcpBtnW / 2f, dcpBtnY + dcpBtnH / 2f, secondary ? MenuTheme.TEXT : MenuTheme.ON_ACCENT, 8.5f);
        }
    }

    private com.leatherclient.mod.network.LeatherNetworkClient.ProfileData profile() {
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        return net != null ? net.getProfile() : null;
    }

    private void renderSidebar(int mouseX, int mouseY, int panelX, int panelY, int panelH) {
        sidebarHits.clear();
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        boolean connected = net != null && net.isConnected();

        // Title + compact network status dot.
        int dotS = 6;
        String title = UiRender.fit("Leather Client", SIDEBAR_W - 28 - dotS - 8);
        UiRender.text(title, panelX + 14, panelY + 14, MenuTheme.TEXT);
        int dotX = panelX + 14 + getCachedWidth(title) + 8;
        int dotY = panelY + 15;
        UiRender.roundedRect(dotX, dotY, dotS, dotS, 3, connected ? MenuTheme.ONLINE : MenuTheme.DANGER);
        boolean hoverDot = in(mouseX, mouseY, dotX - 4, dotY - 4, 14, 14);

        // "Edit hub" group is always usable. "Leather Network" group (Profile/Social/Parties/
        // Privacy) is gated on an actual network connection - dimmed and unclickable when offline.
        int y = panelY + 44;
        y = renderSidebarSection(panelX, y, "Edit hub", true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Position changer", ICON_MOVE, -1, true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Modules", ICON_GRID, TAB_MODS, true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Browse", ICON_DOWNLOAD, TAB_BROWSE, true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Screenshots", ICON_IMAGE, TAB_SCREENSHOTS, true);

        y += 10;
        y = renderSidebarSection(panelX, y, "Leather Network", connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Profile", ICON_USER, TAB_PROFILE, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Social", ICON_CHAT, TAB_SOCIAL, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Parties", ICON_USERS, TAB_PARTIES, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Privacy settings", ICON_SHIELD, TAB_PRIVACY, connected);

        y += 10;
        y = renderSidebarSection(panelX, y, "DogeGage", true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "DCP", ICON_CHAT, TAB_DCP, true);

        renderProfileCard(mouseX, mouseY, panelX, panelY, panelH);

        // Tooltip last so it sits on top of the rows.
        if (hoverDot) {
            String tooltip = connected ? "Network Online" : "Network Offline";
            int tw = getCachedWidth(tooltip) + 12;
            UiRender.roundedRect(dotX - 4, dotY + 10, tw, 16, 4, MenuTheme.CONTROL);
            UiRender.text(tooltip, dotX + 2, dotY + 14, MenuTheme.TEXT_SOFT);
        }
    }

    // Bottom-of-sidebar profile card (avatar + username + version + settings gear), per the mockup.
    private void renderProfileCard(int mouseX, int mouseY, int panelX, int panelY, int panelH) {
        int cardX = panelX + 8;
        int cardW = SIDEBAR_W - 16;
        int cardH = 36;
        int cardY = panelY + panelH - cardH - 8;
        UiRender.roundedRect(cardX, cardY, cardW, cardH, 7, MenuTheme.CARD);

        // avatar (letter circle)
        String user = com.leatherclient.mod.network.LeatherNetworkClient.getLocalPlayerUsername();
        if (user == null || user.isEmpty()) user = "Player";
        int av = 24, avX = cardX + 6, avY = cardY + 6;
        int skinImg = UiRender.skin(user);
        if (skinImg >= 0) {
            UiRender.image(skinImg, avX, avY, av, av, 5);
        } else {
            UiRender.roundedRect(avX, avY, av, av, 5, MenuTheme.CONTROL_HOVER);
            String letter = user.substring(0, 1).toUpperCase();
            UiRender.textCentered(letter, avX + av / 2f, avY + av / 2f, MenuTheme.TEXT, UiRender.TEXT);
        }

        // settings gear
        profileGearS = 20;
        profileGearX = cardX + cardW - profileGearS - 6;
        profileGearY = cardY + (cardH - profileGearS) / 2;
        boolean gHover = in(mouseX, mouseY, profileGearX, profileGearY, profileGearS, profileGearS);
        boolean gActive = activeTab == TAB_SETTINGS;
        UiRender.roundedRect(profileGearX, profileGearY, profileGearS, profileGearS, 5,
                gActive ? MenuTheme.ACCENT_TINT : fx.color(GEAR_KEY, gHover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        com.leatherclient.mod.util.UiIcons.gear(profileGearX + profileGearS / 2f, profileGearY + profileGearS / 2f, 12f,
                gActive ? MenuTheme.ACCENT : gHover ? MenuTheme.TEXT : MenuTheme.TEXT2);

        int textW = profileGearX - 6 - (cardX + 38);
        UiRender.text(UiRender.fit(user, textW), cardX + 38, cardY + 7, MenuTheme.TEXT);
        UiRender.text(UiRender.fit("Minecraft", textW, 7.5f), cardX + 38, cardY + 20, MenuTheme.TEXT2, 7.5f);
    }

    private int renderSidebarSection(int panelX, int y, String label, boolean enabled) {
        UiRender.text(UiRender.fit(label, SIDEBAR_W - 28, 7.5f), panelX + 14, y, enabled ? MenuTheme.MUTED : MenuTheme.DISABLED, 7.5f);
        return y + 16;
    }

    // tabId == -1 is the Position Changer row, which isn't a tab - it just flips isEditingHud.
    // enabled == false renders the row dimmed with no hover/active state (offline network gating).
    private int renderSidebarItem(int mouseX, int mouseY, int panelX, int y, String label, int icon, int tabId, boolean enabled) {
        int itemX = panelX + 8;
        int itemW = SIDEBAR_W - 16;
        int itemH = 20;
        boolean active = enabled && tabId != -1 && activeTab == tabId && customizingModule == null;
        boolean hover = enabled && in(mouseX, mouseY, itemX, y, itemW, itemH);

        float ht = fx.value(label, hover && !active);
        if (active) {
            UiRender.roundedRect(itemX, y, itemW, itemH, 5, MenuTheme.ACCENT_TINT);
        } else if (ht > 0f) {
            UiRender.roundedRect(itemX, y, itemW, itemH, 5, Anim.fade(MenuTheme.CARD_HOVER, ht));
        }

        int textColor = !enabled ? MenuTheme.DISABLED : (active ? MenuTheme.ACCENT : MenuTheme.TEXT_SOFT);
        if (LeatherConfig.isMenuIcons()) {
            drawIcon(icon, itemX + 15, y + itemH / 2f, 10f, textColor);
            UiRender.text(UiRender.fit(label, itemW - 34), itemX + 26, y + 6, textColor);
        } else {
            UiRender.text(UiRender.fit(label, itemW - 18), itemX + 10, y + 6, textColor);
        }
        if (enabled) sidebarHits.add(new int[]{itemX, y, itemW, itemH, tabId});
        return y + itemH + 2;
    }

    private static class ModEntry {
        final String name, lowerName;
        final boolean isSuperFastMode;
        final HudModule module;
        final Object gearKey = new Object(); // hover-fade key for the card's gear button

        ModEntry(String name, HudModule module, boolean isSuperFastMode) {
            this.name = name;
            this.lowerName = name.toLowerCase();
            this.module = module;
            this.isSuperFastMode = isSuperFastMode;
        }
    }

    // The module list and its filtered view are rebuilt only when the module set or the search text changes,
    // not every frame (render, clicks and scroll clamping all ask for it).
    private List<ModEntry> allModEntries = null;
    private List<HudModule> allModsSource = null;
    private int allModsCount = -1;
    private List<ModEntry> filteredModEntries = null;
    private String filteredFor = null;

    private List<ModEntry> getModEntries() {
        List<HudModule> mods = HudManager.getModules();
        if (allModEntries == null || mods != allModsSource || mods.size() != allModsCount) {
            List<ModEntry> entries = new ArrayList<>(mods.size() + 1);
            for (HudModule m : mods) entries.add(new ModEntry(m.getName(), m, false));
            entries.add(new ModEntry("Super Fast Mode", null, true));
            allModEntries = entries;
            allModsSource = mods;
            allModsCount = mods.size();
            filteredModEntries = null;
        }
        return allModEntries;
    }

    private List<ModEntry> getFilteredModEntries() {
        List<ModEntry> all = getModEntries();
        if (modSearchQuery.isEmpty()) return all;
        if (filteredModEntries != null && modSearchQuery.equals(filteredFor)) return filteredModEntries;
        String q = modSearchQuery.toLowerCase();
        List<ModEntry> filtered = new ArrayList<>();
        for (ModEntry entry : all) {
            if (entry.lowerName.contains(q)) filtered.add(entry);
        }
        filteredModEntries = filtered;
        filteredFor = modSearchQuery;
        return filtered;
    }

    private void renderModSearchBox(int mouseX, int mouseY, int boxX, int boxY, int boxW, int boxH) {
        UiRender.roundedRect(boxX, boxY, boxW, boxH, 5, MenuTheme.INPUT);
        com.leatherclient.mod.util.UiIcons.search(boxX + 12, boxY + boxH / 2f, 10f, MenuTheme.MUTED);

        boolean hasQuery = !modSearchQuery.isEmpty();
        int textX = boxX + 22, clearW = 16;
        int textW = boxW - (textX - boxX) - (hasQuery ? clearW + 6 : 8);
        String display = hasQuery ? UiRender.fitTail(modSearchQuery, textW, UiRender.TEXT) : UiRender.fit("Search modules...", textW);
        UiRender.text(display, textX, boxY + 6, hasQuery ? MenuTheme.TEXT : MenuTheme.MUTED);

        if (hasQuery) {
            int clearX = boxX + boxW - clearW - 2;
            boolean clearHover = in(mouseX, mouseY, clearX, boxY, clearW, boxH);
            com.leatherclient.mod.util.UiIcons.close(clearX + clearW / 2f, boxY + boxH / 2f, 9f, clearHover ? MenuTheme.TEXT : MenuTheme.TEXT2);
        }
    }

    private void renderModsGrid(int mouseX, int mouseY, int panelX, int panelY, int panelW, int panelH, int viewportY1, int viewportY2) {
        List<ModEntry> entries = getFilteredModEntries();

        int cols = getModGridCols(panelW);
        int availableW = panelW - 32;
        int gapX = 10;
        int gapY = 8;
        int cardW = (availableW - (cols - 1) * gapX) / cols;
        int cardH = MOD_CARD_H;

        int startX = panelX + 16;
        int startY = viewportY1 + 4;

        if (entries.isEmpty()) {
            UiRender.text(UiRender.fit("No modules match \"" + modSearchQuery + "\".", availableW), startX, startY, MenuTheme.TEXT2);
            return;
        }

        boolean mouseInViewport = mouseY >= viewportY1 && mouseY <= viewportY2;
        for (int i = 0; i < entries.size(); i++) {
            ModEntry entry = entries.get(i);
            int col = i % cols;
            int row = i / cols;

            int cx = startX + col * (cardW + gapX);
            int cy = startY + row * (cardH + gapY) - modScroll.offset();

            if (cy + cardH < viewportY1 || cy > viewportY2) continue;

            boolean isEnabled = entry.isSuperFastMode ? LeatherConfig.isSuperDuperFastMode() : entry.module.isEnabled();
            boolean cardHover = mouseInViewport && in(mouseX, mouseY, cx, cy, cardW, cardH);
            int[] gear = modGearRect(entry, cx, cy, cardW);
            boolean gearHover = gear != null && mouseInViewport && in(mouseX, mouseY, gear[0], gear[1], gear[2], gear[3]);

            UiRender.roundedRect(cx, cy, cardW, cardH, 6, fx.color(entry, cardHover && !gearHover, MenuTheme.CARD, MenuTheme.CARD_HOVER));

            // Settings gear (customizable modules only)
            if (gear != null) {
                UiRender.roundedRect(gear[0], gear[1], gear[2], gear[3], 5, fx.color(entry.gearKey, gearHover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
                com.leatherclient.mod.util.UiIcons.gear(gear[0] + gear[2] / 2f, gear[1] + gear[3] / 2f, 12f, gearHover ? MenuTheme.TEXT : MenuTheme.TEXT2);
            }

            // On/off switch, left of the gear. The whole card (minus the gear) toggles it.
            int swX = (gear != null ? gear[0] - 8 : cx + cardW - 10) - MenuToggle.W;
            MenuToggle.draw(entry.module != null ? entry.module : entry.name, swX, cy + (cardH - MenuToggle.H) / 2, isEnabled, cardHover && !gearHover);

            // Name on the left, cut before the switch
            UiRender.text(UiRender.fit(entry.name, swX - 8 - (cx + 12)), cx + 12, cy + 12, MenuTheme.TEXT);
        }
    }

    // The gear button on a module card ({x, y, w, h}), or null for entries without settings. Shared by draw and click.
    private static int[] modGearRect(ModEntry entry, int cx, int cy, int cardW) {
        if (entry.module == null) return null;
        int s = 22;
        return new int[]{cx + cardW - s - 6, cy + (MOD_CARD_H - s) / 2, s, s};
    }

    private int renderModuleSettingsTab(int mouseX, int mouseY, int panelX, int panelY, int panelW, int panelH) {
        if (customizingModule == null) return panelY + 55;
        optionHits.clear();

        int startX = panelX + 24;
        int startY = panelY + 55 - settingsScroll.offset();

        // Back Button
        int backX = panelX + panelW - 80;
        int backY = startY - 4;
        boolean hoverBack = in(mouseX, mouseY, backX, backY, 60, 20);
        iconButton(backX, backY, 60, 20, "Back", ICON_BACK, hoverBack, mouseX, mouseY);

        UiRender.text(UiRender.fit(customizingModule.getName() + " Settings", backX - 10 - startX), startX, startY, MenuTheme.ACCENT);

        // Keybind Setting
        UiRender.text(UiRender.fit("Keybind:", 66), startX, startY + 30, MenuTheme.TEXT);
        String keyName = customizingModule.getKeybind() > 0 ? GLFW.glfwGetKeyName(customizingModule.getKeybind(), 0) : "NONE";
        if (keyName == null && customizingModule.getKeybind() > 0) keyName = "KEY_" + customizingModule.getKeybind();
        if (listeningForKeybind) keyName = "PRESS KEY...";

        int keyBtnX = startX + 70;
        int keyBtnY = startY + 25;
        boolean hoverKey = mouseX >= keyBtnX && mouseX <= keyBtnX + 110 && mouseY >= keyBtnY && mouseY <= keyBtnY + 22;
        UiRender.roundedRect(keyBtnX, keyBtnY, 110, 22, 5, fx.color(KEYBIND_KEY, hoverKey, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
        UiRender.textCentered(UiRender.fit(keyName, 100, 8.5f), keyBtnX + 55, keyBtnY + 11, MenuTheme.TEXT, 8.5f);
        int bottom = keyBtnY + 22 + 10;

        if (customizingModule instanceof CrosshairModule) {
            CrosshairModule crosshair = (CrosshairModule) customizingModule;
            bottom = drawSettingsSection("CROSSHAIR", startX, bottom);
            int gridX = startX;
            int gridY = bottom;
            int gridSize = 16;
            crosshairGridX = gridX;
            crosshairGridY = gridY;
            crosshairControlsX = gridX + (7 * gridSize) + 20;

            UiRender.fill(gridX, gridY, 7 * gridSize, 7 * gridSize, MenuTheme.CARD);

            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 7; x++) {
                    int px = gridX + (x * gridSize);
                    int py = gridY + (y * gridSize);

                    UiRender.fill(px, py, gridSize, 1, MenuTheme.CONTROL);
                    UiRender.fill(px, py, 1, gridSize, MenuTheme.CONTROL);

                    if (crosshair.grid[x][y]) {
                        UiRender.fill(px + 1, py + 1, gridSize - 1, gridSize - 1, crosshair.color);
                    }
                }
            }

            int controlsX = crosshairControlsX;
            UiRender.text("Scale: " + crosshair.size, controlsX, gridY, MenuTheme.TEXT);

            boolean hoverMinus = mouseX >= controlsX && mouseX <= controlsX + 22 && mouseY >= gridY + 12 && mouseY <= gridY + 28;
            boolean hoverPlus = mouseX >= controlsX + 28 && mouseX <= controlsX + 50 && mouseY >= gridY + 12 && mouseY <= gridY + 28;
            UiRender.roundedRect(controlsX, gridY + 12, 22, 16, 4, fx.color(MINUS_KEY, hoverMinus, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            com.leatherclient.mod.util.UiIcons.minus(controlsX + 11, gridY + 20, 9f, MenuTheme.TEXT);
            UiRender.roundedRect(controlsX + 28, gridY + 12, 22, 16, 4, fx.color(PLUS_KEY, hoverPlus, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            com.leatherclient.mod.util.UiIcons.plus(controlsX + 39, gridY + 20, 9f, MenuTheme.TEXT);

            UiRender.text("Color", controlsX, gridY + 38, MenuTheme.TEXT);
            for (int i = 0; i < CROSSHAIR_COLORS.length; i++) {
                int sx = controlsX + (i % 4) * 24, sy = gridY + 52 + (i / 4) * 24;
                boolean hover = mouseX >= sx && mouseX <= sx + 20 && mouseY >= sy && mouseY <= sy + 20;
                if (crosshair.color == CROSSHAIR_COLORS[i] || hover) UiRender.roundedRect(sx - 2, sy - 2, 24, 24, 6, crosshair.color == CROSSHAIR_COLORS[i] ? MenuTheme.TEXT : MenuTheme.MUTED);
                UiRender.roundedRect(sx, sy, 20, 20, 4, MenuTheme.CONTROL);
                UiRender.roundedRect(sx + 1, sy + 1, 18, 18, 3, CROSSHAIR_COLORS[i]);
            }
            bottom = gridY + 7 * gridSize + 10;
        }

        List<HudModule.Option> options = customizingModule.getOptions();
        boolean hasModuleOptions = false, hasStyleOptions = false;
        for (HudModule.Option option : options) {
            if (HudModule.isStyleOption(option)) hasStyleOptions = true;
            else hasModuleOptions = true;
        }
        if (hasModuleOptions) {
            bottom = drawSettingsSection("GENERAL", startX, bottom);
            for (HudModule.Option option : options) {
                if (!HudModule.isStyleOption(option)) bottom = drawOptionRow(customizingModule, option, startX, bottom, panelW - 48, mouseX, mouseY);
            }
            bottom += 4;
        }
        if (hasStyleOptions) {
            bottom = drawSettingsSection("STYLE", startX, bottom);
            for (HudModule.Option option : options) {
                if (HudModule.isStyleOption(option)) bottom = drawOptionRow(customizingModule, option, startX, bottom, panelW - 48, mouseX, mouseY);
            }
        }
        UiRender.text("Right-click a setting to reset it.", startX, bottom + 2, MenuTheme.MUTED, 7.5f);
        return bottom + 16;
    }

    private int drawSettingsSection(String label, int x, int y) {
        UiRender.text(label, x, y, MenuTheme.MUTED, 7.5f);
        return y + 14;
    }

    private int drawOptionRow(HudModule module, HudModule.Option option, int x, int y, int w, int mouseX, int mouseY) {
        int rh = 40;
        boolean hover = in(mouseX, mouseY, x, y, w, rh);
        float t = fx.value(option, hover);
        UiRender.roundedRect(x, y, w, rh, 7, MenuTheme.mix(MenuTheme.CARD, MenuTheme.CARD_HOVER, t));
        int value = module.getOption(option.key);
        int extra = 0;

        if (option.kind == HudModule.Option.TOGGLE) {
            int tx = x + w - MenuToggle.W - 12, ty = y + (rh - MenuToggle.H) / 2;
            rowText(x, y, tx - 10 - x, option.label, option.desc);
            MenuToggle.draw(option, tx, ty, value != 0, hover);
            optionHits.add(new OptionHit(module, option, x, y, w, rh, 0));
        } else if (option.kind == HudModule.Option.STEPPER) {
            int bs = 20, plusX = x + w - bs - 12, valW = Math.max(38, UiRender.width(option.display(value), 8.5f) + 12);
            int valX = plusX - valW, minusX = valX - bs, by = y + (rh - bs) / 2;
            rowText(x, y, minusX - 10 - x, option.label, option.desc);
            boolean minusHover = in(mouseX, mouseY, minusX, by, bs, bs);
            boolean plusHover = in(mouseX, mouseY, plusX, by, bs, bs);
            UiRender.roundedRect(minusX, by, bs, bs, 5, fx.color(MINUS_KEY, minusHover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            com.leatherclient.mod.util.UiIcons.minus(minusX + bs / 2f, by + bs / 2f, 10f, MenuTheme.TEXT);
            UiRender.textCentered(option.display(value), valX + valW / 2f, by + bs / 2f, MenuTheme.TEXT, 8.5f);
            UiRender.roundedRect(plusX, by, bs, bs, 5, fx.color(PLUS_KEY, plusHover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            com.leatherclient.mod.util.UiIcons.plus(plusX + bs / 2f, by + bs / 2f, 10f, MenuTheme.TEXT);
            optionHits.add(new OptionHit(module, option, minusX, by, bs, bs, 1));
            optionHits.add(new OptionHit(module, option, plusX, by, bs, bs, 2));
            optionHits.add(new OptionHit(module, option, x, y, w, rh, 0));
        } else if (option.kind == HudModule.Option.COLOR) {
            String shown = option.display(value);
            boolean expanded = option.key.equals(expandedColorKey);
            int pw = Math.max(78, UiRender.width(shown, 8.5f) + 40), ph = 20;
            int px = x + w - pw - 12, py = y + (rh - ph) / 2;
            rowText(x, y, px - 10 - x, option.label, option.desc);
            UiRender.roundedRect(px, py, pw, ph, 5, fx.color(option, hover, MenuTheme.CONTROL, MenuTheme.CONTROL_HOVER));
            int swatch = value == -1 ? MenuTheme.ACCENT : (value | 0xFF000000);
            UiRender.roundedRect(px + pw - 18, py + 5, 10, 10, 3, swatch);
            UiRender.textCentered(UiRender.fit(shown, pw - 30, 8.5f), px + (pw - 12) / 2f, py + ph / 2f, MenuTheme.TEXT, 8.5f);
            optionHits.add(new OptionHit(module, option, x, y, w, rh, 0));
            if (expanded) {
                int base = value == -1 ? 0xFFFFFFFF : value;
                int tx = x + 58, tw = Math.max(40, w - 24 - 46 - 30), th = 10;
                int valueCx = x + w - 12 - 15;
                String[] names = {"Red", "Green", "Blue"};
                for (int c = 0; c < 3; c++) {
                    int shift = c == 0 ? 16 : c == 1 ? 8 : 0;
                    int ry = y + rh + 4 + c * 18;
                    int ty = ry + 4;
                    int kv = (base >> shift) & 0xFF;
                    UiRender.text(names[c], x + 12, ry + 4, MenuTheme.TEXT, 8.5f);
                    UiRender.roundedRect(tx, ty, tw, th, th / 2f, MenuTheme.CONTROL);
                    int innerX = tx + 3, innerW = tw - 6, segs = 32;
                    for (int i = 0; i < segs; i++) {
                        int v = Math.round(i * 255f / (segs - 1));
                        int seg = (base & ~(0xFF << shift)) | (v << shift);
                        int sx = innerX + Math.round(i * innerW / (float) segs);
                        int ex = innerX + Math.round((i + 1) * innerW / (float) segs);
                        UiRender.fill(sx, ty + 2, Math.max(1, ex - sx + 1), th - 4, 0xFF000000 | (seg & 0xFFFFFF));
                    }
                    int knobX = innerX + Math.round(kv / 255f * innerW) - 4;
                    UiRender.roundedRect(knobX - 1, ty - 3, 10, th + 6, 5, 0x80000000);
                    UiRender.roundedRect(knobX, ty - 2, 8, th + 4, 4, 0xFFFFFFFF);
                    UiRender.textCentered(String.valueOf(kv), valueCx, ry + 9, MenuTheme.TEXT, 8.5f);
                    optionHits.add(new OptionHit(module, option, tx, ry, tw, 18, 10 + c));
                }
                extra = 4 + 54;
            }
        } else {
            String shown = option.display(value);
            int pw = Math.max(68, UiRender.width(shown, 8.5f) + 22), ph = 20;
            int px = x + w - pw - 12, py = y + (rh - ph) / 2;
            rowText(x, y, px - 10 - x, option.label, option.desc);
            UiRender.roundedRect(px, py, pw, ph, ph / 2f, MenuTheme.mix(MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER, t));
            UiRender.textCentered(UiRender.fit(shown, pw - 12, 8.5f), px + pw / 2f, py + ph / 2f, MenuTheme.ON_ACCENT, 8.5f);
            optionHits.add(new OptionHit(module, option, x, y, w, rh, 0));
        }
        return y + rh + 8 + extra;
    }

    private void applyColorSlider(OptionHit hit, double mouseX) {
        int channel = hit.action - 10;
        int current = hit.module.getOption(hit.option.key);
        int rgb = (current == -1 ? 0xFFFFFF : current) & 0xFFFFFF;
        double t = Math.max(0, Math.min(1, (mouseX - hit.x - 3) / (hit.w - 6.0)));
        int v = (int) Math.round(t * 255.0);
        int shift = channel == 0 ? 16 : channel == 1 ? 8 : 0;
        rgb = (rgb & ~(0xFF << shift)) | (v << shift);
        hit.module.setOption(hit.option.key, rgb);
    }

    private void handleMouseClick(double mouseX, double mouseY, int button) {
        if (isEditingBadge) {
            if (button == 0 && badgeEditor.click((int) mouseX, (int) mouseY, vw(), vh())) isEditingBadge = false;
            return;
        }
        if (isEditingHud) {
            int btnWidth = 140;
            int btnHeight = 22;
            int btnX = vw() / 2 - btnWidth / 2;
            int btnY = 20;
            if (mouseX >= btnX && mouseX <= btnX + btnWidth && mouseY >= btnY && mouseY <= btnY + btnHeight) {
                isEditingHud = false;
                return;
            }
            // Use the exact boxes the editor drew last frame so hitboxes match 1:1.
            for (java.util.Map.Entry<HudModule, int[]> e : editorBoxes.entrySet()) {
                int[] b = e.getValue();
                if (mouseX >= b[0] && mouseX <= b[0] + b[2] && mouseY >= b[1] && mouseY <= b[1] + b[3]) {
                    draggingHudModule = e.getKey();
                    hudDragOffsetX = (int) (mouseX - b[0]);
                    hudDragOffsetY = (int) (mouseY - b[1]);
                    return;
                }
            }
            return;
        }

        draggingColorHit = null;
        int[] bounds = getPanelBounds();
        int fullPanelX = bounds[0], fullPanelY = bounds[1];

        // Profile-card settings gear (bottom of sidebar).
        if (in(mouseX, mouseY, profileGearX, profileGearY, profileGearS, profileGearS)) {
            setTab(TAB_SETTINGS); return;
        }

        // Sidebar nav: the rows renderSidebar() drew last frame (offline network rows aren't in the list).
        if (mouseX < fullPanelX + SIDEBAR_W) {
            for (int[] r : sidebarHits) {
                if (!in(mouseX, mouseY, r[0], r[1], r[2], r[3])) continue;
                if (r[4] == -1) isEditingHud = true; else setTab(r[4]);
                return;
            }
        }

        if (mouseX < fullPanelX + SIDEBAR_W) return; // clicked empty sidebar space - nothing to do

        // Everything below treats the content area (right of the sidebar) as if it were the
        // whole panel, same as render does - panelX/panelW here mean the content area, not
        // the full floating window.
        int[] content = getContentBounds();
        int panelX = content[0], panelY = content[1], panelW = content[2], panelH = content[3];

        if (activeTab == TAB_PROFILE) {
            com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
            if (net == null) return;
            for (Object[] hit : profileHits) {
                int[] r = (int[]) hit[0];
                if (mouseX < r[0] || mouseX > r[0] + r[2] || mouseY < r[1] || mouseY > r[1] + r[3]) continue;
                String kind = (String) hit[1];
                String id = (String) hit[2];
                if ("cape".equals(kind)) {
                    final String equipped = id;
                    net.equipCape(id.isEmpty() ? null : id, (ok, err) -> com.leatherclient.mod.network.LeatherNetworkClient.feedback(
                            ok ? (equipped.isEmpty() ? "Cape removed." : "Equipped " + net.capeName(equipped) + ".") : err, ok));
                } else if ("badge".equals(kind) && !id.isEmpty()) {
                    net.equipBadge(id, (ok, err) -> com.leatherclient.mod.network.LeatherNetworkClient.feedback(
                            ok ? "Badge equipped." : err, ok));
                }
                return;
            }
            return;
        }

        if (activeTab == TAB_SCREENSHOTS) {
            if (button == 0) screenshotsPage.clicked(mouseX, mouseY);
            return;
        }

        if (activeTab == TAB_BROWSE) {
            browsePage.mouseClicked(mouseX, mouseY, button);
            return;
        }

        if (activeTab == TAB_DCP) {
            if (!LeatherConfig.isDcpBetaAcknowledged()
                    && mouseX >= dcpAckX && mouseX <= dcpAckX + dcpAckW && mouseY >= dcpAckY && mouseY <= dcpAckY + dcpAckH) {
                LeatherConfig.setDcpBetaAcknowledged(true);
                LeatherConfig.save();
            } else if (LeatherConfig.isDcpBetaAcknowledged() && com.leatherclient.mod.dcp.DcpLink.state() == com.leatherclient.mod.dcp.DcpLink.State.LINKED) {
                dcpPage.mouseClicked(mouseX, mouseY, button);
            } else if (LeatherConfig.isDcpBetaAcknowledged() && dcpBtnW > 0
                    && mouseX >= dcpBtnX && mouseX <= dcpBtnX + dcpBtnW && mouseY >= dcpBtnY && mouseY <= dcpBtnY + dcpBtnH) {
                switch (com.leatherclient.mod.dcp.DcpLink.state()) {
                    case LINKED: com.leatherclient.mod.dcp.DcpLink.unlink(); break;
                    case WAITING: com.leatherclient.mod.dcp.DcpLink.cancel(); break;
                    default: com.leatherclient.mod.dcp.DcpLink.start();
                }
            }
            return;
        }

        if (activeTab == TAB_PRIVACY) {
            com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
            com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p = net != null ? net.getProfile() : null;
            for (int i = 0; i < privacyHits.size(); i++) {
                int[] r = privacyHits.get(i);
                if (mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3] && net != null && p != null) {
                    if (i == 0) { net.setFriendsOnlyMessages(!p.friendsOnlyMessages); p.friendsOnlyMessages = !p.friendsOnlyMessages; }
                    else if (i == 1) { net.setDiscordPublic(!p.discordPublic); p.discordPublic = !p.discordPublic; }
                    return;
                }
            }
            return;
        }

        if (activeTab == TAB_PARTIES) {
            com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
            if (mouseX >= partyInviteX && mouseX <= partyInviteX + partyInviteW && mouseY >= partyInviteY && mouseY <= partyInviteY + partyInviteH) {
                partyInviteFocused = true; return;
            }
            if (mouseX >= partyInviteBtnX && mouseX <= partyInviteBtnX + partyInviteBtnW && mouseY >= partyInviteY && mouseY <= partyInviteY + partyInviteH) {
                String t = partyInviteBuffer.trim(); partyInviteBuffer = "";
                if (!t.isEmpty() && net != null) net.inviteToParty(t);
                return;
            }
            if (partyLeaveW > 0 && mouseX >= partyLeaveX && mouseX <= partyLeaveX + partyLeaveW && mouseY >= partyLeaveY && mouseY <= partyLeaveY + partyLeaveH) {
                if (net != null) net.leaveParty();
                return;
            }
            partyInviteFocused = false;
            return;
        }

        if (activeTab == TAB_SETTINGS) {
            for (int i = 0; i < settingsHits.size(); i++) {
                int[] r = settingsHits.get(i);
                if (mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3]) {
                    switch (i) {
                        case 0: LeatherConfig.setSuperDuperFastMode(!LeatherConfig.isSuperDuperFastMode()); break;
                        case 1: LeatherConfig.setMenuBackdrop(!LeatherConfig.isMenuBackdrop()); break;
                        case 2: LeatherConfig.setMenuTransparent(!LeatherConfig.isMenuTransparent()); break;
                        case 3: LeatherConfig.setMenuIcons(!LeatherConfig.isMenuIcons()); break;
                        case 4: LeatherConfig.setHudBackgrounds(!LeatherConfig.isHudBackgrounds()); break;
                        case 5: LeatherConfig.cycleMessageAlerts(); break;
                        case 6: LeatherConfig.setCornerRadius(LeatherConfig.getCornerRadius() - 1); break;
                        case 7: LeatherConfig.setCornerRadius(LeatherConfig.getCornerRadius() + 1); break;
                        case 8: LeatherConfig.setBadgeCustom(!LeatherConfig.isBadgeCustom()); break;
                        case 9: isEditingBadge = true; break;
                    }
                    LeatherConfig.save();
                    return;
                }
            }
            return;
        }

        if (activeTab == TAB_SOCIAL) {
            socialPage.mouseClicked(mouseX, mouseY, button);
            return;
        }

        if (customizingModule == null) {
            int searchY = panelY + 40 + 6; // headerH + 6, matches renderBody
            int searchH = 20;
            int searchX = panelX + 16;
            int searchW = panelW - 32;
            if (!modSearchQuery.isEmpty()) {
                int clearW = 16;
                int clearX = searchX + searchW - clearW - 2;
                if (mouseX >= clearX && mouseX <= clearX + clearW && mouseY >= searchY && mouseY <= searchY + searchH) {
                    modSearchQuery = "";
                    modScroll.reset();
                    return;
                }
            }
        }

        if (customizingModule != null) {
            int settingsY1 = panelY + MODS_HEADER_H + 4;
            int settingsY2 = panelY + panelH - 8;
            if (mouseY < settingsY1 || mouseY > settingsY2) return;
            int startX = panelX + 24;
            int startY = panelY + 55 - settingsScroll.offset();

            // Back button
            int backX = panelX + panelW - 80;
            if (in(mouseX, mouseY, backX, startY - 4, 60, 20)) {
                customizingModule = null;
                listeningForKeybind = false;
                expandedColorKey = null;
                draggingColorHit = null;
                return;
            }

            // Keybind button
            int keyBtnX = startX + 70;
            int keyBtnY = startY + 25;
            if (mouseX >= keyBtnX && mouseX <= keyBtnX + 110 && mouseY >= keyBtnY && mouseY <= keyBtnY + 22) {
                if (button == 0) listeningForKeybind = true;
                else if (button == 1) {
                    customizingModule.setKeybind(-1);
                    listeningForKeybind = false;
                }
                return;
            }


            if (customizingModule instanceof CrosshairModule) {
                CrosshairModule crosshair = (CrosshairModule) customizingModule;
                int gridX = crosshairGridX;
                int gridY = crosshairGridY;
                int gridSize = 16;

                if (mouseX >= gridX && mouseX <= gridX + (7 * gridSize) && mouseY >= gridY && mouseY <= gridY + (7 * gridSize)) {
                    int gX = (int) (mouseX - gridX) / gridSize;
                    int gY = (int) (mouseY - gridY) / gridSize;
                    if (gX >= 0 && gX < 7 && gY >= 0 && gY < 7) {
                        if (button == 0) crosshair.grid[gX][gY] = true;
                        if (button == 1) crosshair.grid[gX][gY] = false;
                        LeatherConfig.markDirty();
                    }
                    return;
                }

                int controlsX = crosshairControlsX;
                if (button == 0) {
                    LeatherConfig.markDirty(); // size/colour buttons; an unchanged config isn't rewritten
                    if (mouseY >= gridY + 12 && mouseY <= gridY + 28) {
                        if (mouseX >= controlsX && mouseX <= controlsX + 22) crosshair.size = Math.max(1, crosshair.size - 1);
                        if (mouseX >= controlsX + 28 && mouseX <= controlsX + 50) crosshair.size++;
                    }
                    for (int i = 0; i < CROSSHAIR_COLORS.length; i++) {
                        int swatchX = controlsX + (i % 4) * 24, swatchY = gridY + 52 + (i / 4) * 24;
                        if (mouseX >= swatchX && mouseX <= swatchX + 20 && mouseY >= swatchY && mouseY <= swatchY + 20) crosshair.color = CROSSHAIR_COLORS[i];
                    }
                }
            }

            for (OptionHit hit : optionHits) {
                if (!in(mouseX, mouseY, hit.x, hit.y, hit.w, hit.h)) continue;
                if (button == 1) {
                    customizingModule.resetOption(hit.option.key);
                } else if (button == 0) {
                    if (hit.action >= 10) {
                        draggingColorHit = hit;
                        applyColorSlider(hit, mouseX);
                    } else if (hit.option.kind == HudModule.Option.COLOR && hit.action == 0) {
                        expandedColorKey = hit.option.key.equals(expandedColorKey) ? null : hit.option.key;
                    } else if (hit.option.kind == HudModule.Option.STEPPER) {
                        if (hit.action == 1 || hit.action == 2) {
                            int value = customizingModule.getOption(hit.option.key);
                            customizingModule.setOption(hit.option.key, hit.option.adjust(value, hit.action == 1 ? -1 : 1));
                        }
                    } else {
                        customizingModule.setOption(hit.option.key, hit.option.cycle(customizingModule.getOption(hit.option.key)));
                    }
                }
                return;
            }
            return;
        }

        // Mods Grid Clicks
        int headerH = MODS_HEADER_H;
        int searchY = panelY + headerH + 6;
        int searchH = 20;
        int viewportY1 = searchY + searchH + 6;
        int viewportY2 = panelY + panelH - 8; // matches renderBody

        if (mouseY < viewportY1 || mouseY > viewportY2) return;

        List<ModEntry> entries = getFilteredModEntries();
        int cols = getModGridCols(panelW);
        int availableW = panelW - 32;
        int gapX = 10;
        int gapY = 8;
        int cardW = (availableW - (cols - 1) * gapX) / cols;
        int cardH = MOD_CARD_H;

        int startX = panelX + 16;
        int startY = viewportY1 + 4;

        for (int i = 0; i < entries.size(); i++) {
            ModEntry entry = entries.get(i);
            int col = i % cols;
            int row = i / cols;

            int cx = startX + col * (cardW + gapX);
            int cy = startY + row * (cardH + gapY) - modScroll.offset();

            if (mouseX >= cx && mouseX <= cx + cardW && mouseY >= cy && mouseY <= cy + cardH) {
                // Click Gear Icon (same rect the card drew)
                int[] gear = modGearRect(entry, cx, cy, cardW);
                if (gear != null && in(mouseX, mouseY, gear[0], gear[1], gear[2], gear[3])) {
                    openModuleSettings(entry.module);
                    return;
                }

                // Click the switch or anywhere else on the card to toggle
                if (entry.isSuperFastMode) {
                    boolean fastMode = LeatherConfig.isSuperDuperFastMode();
                    LeatherConfig.setSuperDuperFastMode(!fastMode);
                } else if (entry.module != null) {
                    entry.module.setEnabled(!entry.module.isEnabled());
                }
                LeatherConfig.save();
                return;
            }
        }
    }

    private void handleMouseRelease(double mouseX, double mouseY, int button) {
        badgeEditor.released();
        draggingColorHit = null;
        if (activeTab == TAB_SCREENSHOTS && button == 0) {
            screenshotsPage.released();
        }
        if (isEditingHud && button == 0 && draggingHudModule != null) {
            draggingHudModule.snapAnchor();
            draggingHudModule = null;
            LeatherConfig.save();
        }
    }

    private void handleMouseDrag(double mouseX, double mouseY, int button) {
        if (draggingColorHit != null && button == 0) {
            applyColorSlider(draggingColorHit, mouseX);
            return;
        }
        if (isEditingBadge) {
            badgeEditor.held((int) mouseX, (int) mouseY);
            return;
        }
        if (activeTab == TAB_SCREENSHOTS && button == 0) {
            screenshotsPage.dragged(mouseX, mouseY);
            return;
        }
        if (isEditingHud && draggingHudModule != null && button == 0) {
            draggingHudModule.moveTo((int) mouseX - hudDragOffsetX, (int) mouseY - hudDragOffsetY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        vanillaKeys++;
        return handleKey(keyCode, scanCode, modifiers);
    }

    // Keyboard events can reach this screen two ways: the game's own dispatch (this override) and the mod's raw GLFW
    // fallback (needed on versions where that override is no longer called). On versions where BOTH work, every key
    // arrives twice. The fallback runs right after the game's own callback, so if the game already delivered an event
    // we haven't matched yet, the fallback's copy is a duplicate and is dropped.
    private int vanillaKeys = 0, fallbackKeysMatched = 0, vanillaChars = 0, fallbackCharsMatched = 0;

    public void keyPressedFallback(int keyCode, int scanCode, int modifiers) {
        if (fallbackKeysMatched < vanillaKeys) { fallbackKeysMatched++; return; }
        handleKey(keyCode, scanCode, modifiers);
    }

    public void charTypedFallback(char chr, int modifiers) {
        if (fallbackCharsMatched < vanillaChars) { fallbackCharsMatched++; return; }
        handleChar(chr, modifiers);
    }

    private boolean handleKey(int keyCode, int scanCode, int modifiers) {
        if (activeTab == TAB_SCREENSHOTS && keyCode == GLFW.GLFW_KEY_ESCAPE && screenshotsPage.closePreview()) {
            return true;
        }
        if (isEditingBadge) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                isEditingBadge = false;
                return true;
            }
            return badgeEditor.key(keyCode, modifiers);
        }
        if (listeningForKeybind && customizingModule != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                customizingModule.setKeybind(-1);
            } else {
                customizingModule.setKeybind(keyCode);
            }
            listeningForKeybind = false;
            return true;
        }

        if (activeTab == TAB_SOCIAL) {
            if (socialPage.keyPressed(keyCode)) {
                return true;
            }
        }

        if (activeTab == TAB_DCP && dcpChatActive() && dcpPage.keyPressed(keyCode)) {
            return true;
        }

        if (activeTab == TAB_BROWSE) {
            // While its search box has focus every key is text input: never close the menu or reach other binds.
            boolean typing = browsePage.typing();
            if (browsePage.keyPressed(keyCode) || typing) return true;
        }

        if (activeTab == TAB_PARTIES && partyInviteFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !partyInviteBuffer.isEmpty()) {
                partyInviteBuffer = partyInviteBuffer.substring(0, partyInviteBuffer.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) {
                String t = partyInviteBuffer.trim(); partyInviteBuffer = "";
                com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
                if (!t.isEmpty() && net != null) net.inviteToParty(t);
                return true;
            }
        }

        if (activeTab == TAB_MODS && customizingModule == null) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !modSearchQuery.isEmpty()) {
                modSearchQuery = modSearchQuery.substring(0, modSearchQuery.length() - 1);
                clampScroll();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && client != null) {
                String clipboard = com.leatherclient.bridge.RenderCompat.getClipboard(client);
                if (clipboard != null && !clipboard.isEmpty()) {
                    for (char c : clipboard.toCharArray()) {
                        if (c >= 32 && c != 127 && modSearchQuery.length() < MOD_SEARCH_MAX_LENGTH) {
                            modSearchQuery += c;
                        }
                    }
                    clampScroll();
                }
                return true;
            }
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        vanillaChars++;
        return handleChar(chr, modifiers);
    }

    private boolean handleChar(char chr, int modifiers) {
        if (activeTab == TAB_SOCIAL) {
            if (socialPage.charTyped(chr)) {
                return true;
            }
        }

        if (activeTab == TAB_DCP && dcpChatActive() && dcpPage.charTyped(chr)) {
            return true;
        }

        if (activeTab == TAB_BROWSE && (browsePage.charTyped(chr) || browsePage.typing())) {
            return true;
        }

        if (activeTab == TAB_PARTIES && partyInviteFocused && chr >= 32 && chr != 127) {
            partyInviteBuffer += chr;
            return true;
        }

        if (activeTab == TAB_MODS && customizingModule == null) {
            if (chr >= 32 && chr != 127 && modSearchQuery.length() < MOD_SEARCH_MAX_LENGTH) {
                modSearchQuery += chr;
                clampScroll();
                return true;
            }
        }

        return super.charTyped(chr, modifiers);
    }

    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        super.close();
        LeatherConfig.save();
    }

    @Override
    public void removed() {
        HudManager.suppressLive = false;
        super.removed();
        LeatherConfig.save();
    }

    // Draws each movable module's real (mock-data) HUD output via DrawContext, with no boxes or
    // labels. The drawn size becomes the invisible drag bounds used by click/drag.
    private void renderEditorPreviews(DrawContext context) {
        editorBoxes.clear();
        com.leatherclient.mod.util.RoundedUtil.beginBatch();
        try {
            for (HudModule module : HudManager.getModules()) {
                if (!module.isMovable() || !module.isEnabled()) continue;
                boolean scaled = module.beginScaled(context);
                try {
                    module.renderDummy(context);
                } catch (Throwable ignored) {
                } finally {
                    if (scaled) module.endScaled(context);
                }
                editorBoxes.put(module, new int[]{module.screenX(), module.screenY(), module.screenW(), module.screenH()});
            }
        } finally {
            com.leatherclient.mod.util.RoundedUtil.endBatch();
        }
    }

    private HudModule hudModuleAt(int x, int y) {
        for (java.util.Map.Entry<HudModule, int[]> e : editorBoxes.entrySet()) {
            int[] b = e.getValue();
            if (x >= b[0] && x <= b[0] + b[2] && y >= b[1] && y <= b[1] + b[3]) return e.getKey();
        }
        return null;
    }

    private void renderEditHudMode(int mouseX, int mouseY) {
        int btnWidth = 140;
        int btnHeight = 22;
        int btnX = vw() / 2 - btnWidth / 2;
        int btnY = 20;
        boolean hovered = mouseX >= btnX && mouseX <= btnX + btnWidth && mouseY >= btnY && mouseY <= btnY + btnHeight;
        UiRender.roundedRect(btnX, btnY, btnWidth, btnHeight, 6, fx.color(EXIT_EDIT_KEY, hovered, MenuTheme.ACCENT, MenuTheme.ACCENT_HOVER));
        UiRender.textCentered("Exit Edit Mode", btnX + btnWidth / 2f, btnY + btnHeight / 2f, MenuTheme.ON_ACCENT, UiRender.TEXT);

        HudModule hoveredModule = hudModuleAt(mouseX, mouseY);
        String hint = hoveredModule != null ? hoveredModule.getName() + "  " + hoveredModule.getScalePercent() + "%" : "Drag to move, scroll over a module to resize";
        UiRender.textCentered(hint, vw() / 2f, btnY + btnHeight + 12, MenuTheme.TEXT, 9f);
    }
}
