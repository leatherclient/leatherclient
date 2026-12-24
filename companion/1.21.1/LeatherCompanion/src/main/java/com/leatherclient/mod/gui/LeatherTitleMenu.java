package com.leatherclient.mod.gui;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.util.UiIcons;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerWarningScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.option.SkinOptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;

// Custom in-game title screen (drawn with NanoVG in the framebuffer hook, like LeatherMenuScreen).
// The vanilla TitleScreen still renders the panorama background; TitleScreenMixin cancels the rest
// of its render and blocks its hidden widgets, while this class draws the menu on top and polls clicks.
public final class LeatherTitleMenu {

    private LeatherTitleMenu() {}

    private static final int DESIGN_W = 840, DESIGN_H = 472;

    // Clean neutral palette: near-black fills with gray rims.
    private static final int GLASS = 0xD918181B;
    private static final int GLASS_HOVER = 0xF22A2A2F;
    private static final int BORDER = 0x4D9A9AA2;
    private static final int BORDER_HOVER = 0xB3C6C6CE;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_SOFT = 0xE6FFFFFF;
    private static final int PANEL = 0xF2161619;

    private static final int ACT_NETWORK = 1, ACT_OPTIONS = 2, ACT_QUIT = 3,
            ACT_SINGLEPLAYER = 4, ACT_MULTIPLAYER = 5,
            ACT_ACCOUNT = 8, ACT_ACC_PROFILE = 9, ACT_ACC_SOCIAL = 10, ACT_ACC_SETTINGS = 11,
            ACT_ACC_MENU = 12, ACT_COSMETICS = 13, ACT_SKIN = 14,
            ACT_PERSONALIZE = 15, ACT_TAB_ELEMENTS = 16, ACT_TAB_STYLE = 17, ACT_MOVE_ELEMENTS = 18,
            ACT_SIZE_DOWN = 19, ACT_SIZE_UP = 20, ACT_RESET_HOME = 21, ACT_EXIT_MOVER = 22,
            ACT_DIM_DOWN = 23, ACT_DIM_UP = 24, ACT_TOGGLE_SPIN = 25, ACT_SHOW_ALL = 26,
            ACT_LOGO_DOWN = 27, ACT_LOGO_UP = 28, ACT_HIDE_ALL = 29, ACT_TOGGLE_LEATHER_UI = 30,
            ACT_TOGGLE_ELEMENT_BASE = 100;

    private static final String[] ELEMENT_KEYS = {
            "logo", "title", "singleplayer", "multiplayer", "options", "account",
            "network", "quit", "version", "skin", "buttons"
    };
    private static final String[] ELEMENT_LABELS = {
            "Logo", "Title", "Singleplayer", "Multiplayer", "Options", "Account",
            "Network icon", "Quit button", "Version", "Skin", "Skin buttons"
    };

    private static final int ICON_PLAY = 0, ICON_USERS = 1, ICON_SLIDERS = 2, ICON_POWER = 3,
            ICON_USER = 4, ICON_GEAR = 6, ICON_CHAT = 7, ICON_GRID = 8, ICON_CLOSE = 9, ICON_SHIRT = 10,
            ICON_MOVE = 11;

    // Hitboxes drawn last frame: {x, y, w, h, action} in virtual units.
    private static final java.util.List<int[]> hits = new java.util.ArrayList<>();
    // Movable elements in edit mode: {int[]{x,y,w,h}, key, int[]{baseX,baseY}}.
    private static final java.util.List<Object[]> moverRects = new java.util.ArrayList<>();
    private static final Anim.Group fx = new Anim.Group();

    private static float scale = 1f, vw = DESIGN_W, vh = DESIGN_H;
    private static float mouseX = -1, mouseY = -1;
    private static boolean mouseWasDown = false;
    private static boolean accountOpen = false;
    private static boolean personalizeOpen = false;
    private static int personalizeTab = 0;
    private static boolean buttonMover = false;
    private static int dragButton = -1; // legacy skin-button drag index
    private static String dragKey = null;
    private static String resizeKey = null;
    private static int dragBaseX, dragBaseY, dragW, dragH;
    private static int resizePressY, resizeStartPct, resizeStartH;
    private static float dragOffX, dragOffY;
    private static final int[][] buttonRects = {{-1, -1, 0, 0}, {-1, -1, 0, 0}};
    private static int exitEditX, exitEditY, exitEditW, exitEditH;
    private static Screen lastScreen;
    private static String versionLabel;

    public static boolean active() {
        return LeatherConfig.isTitleLeatherUi();
    }

    // Called from TitleScreenMixin at the head of TitleScreen.render.
    public static void onFrame(Screen screen, int rawMouseX, int rawMouseY) {
        lastScreen = screen;
        int sw = Math.max(1, screen.width), sh = Math.max(1, screen.height);
        scale = Math.min(sw / (float) DESIGN_W, sh / (float) DESIGN_H);
        if (!(scale > 0.05f)) scale = 1f;
        vw = sw / scale;
        vh = sh / scale;
        mouseX = rawMouseX / scale;
        mouseY = rawMouseY / scale;

        boolean down = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        if (!active()) {
            // Vanilla title is showing; only the small Personalize pill/panel is ours so the
            // Leather UI switch can be turned back on.
            if (down && !mouseWasDown) handleFallbackClick();
            mouseWasDown = down;
            return;
        }
        if (buttonMover) {
            handleMoverInput(down);
        } else if (personalizeOpen) {
            // Keep the panel focused: clicks outside close it instead of dragging the model behind it.
            if (down && !mouseWasDown) handleClick();
        } else {
            boolean modelDragged = TitlePlayerPreview.onInput(mouseX, mouseY, vw, vh, down)
                    && LeatherConfig.isTitleShowSkin();
            if (down && !mouseWasDown && (!modelDragged || accountOpen)) handleClick();
        }
        mouseWasDown = down;
    }

    public static void onScreenInit() {
        accountOpen = false;
        personalizeOpen = false;
        buttonMover = false;
        dragButton = -1;
        dragKey = null;
        resizeKey = null;
        hits.clear();
        moverRects.clear();
        mouseWasDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        TitlePlayerPreview.resetInput();
    }

    private static boolean in(float mx, float my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static boolean connected() {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        return net != null && net.isConnected();
    }

    private static boolean isPersonalizeAction(int act) {
        return (act >= ACT_PERSONALIZE && act <= ACT_TOGGLE_LEATHER_UI)
                || (act >= ACT_TOGGLE_ELEMENT_BASE && act < ACT_TOGGLE_ELEMENT_BASE + ELEMENT_KEYS.length);
    }

    private static void handleFallbackClick() {
        for (int i = hits.size() - 1; i >= 0; i--) {
            int[] h = hits.get(i);
            if (!in(mouseX, mouseY, h[0], h[1], h[2], h[3])) continue;
            int act = h[4];
            if (act == ACT_PERSONALIZE || act == ACT_TOGGLE_LEATHER_UI) {
                perform(act);
                return;
            }
        }
        personalizeOpen = false;
    }

    private static void handleClick() {
        if (personalizeOpen) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                int[] h = hits.get(i);
                if (!in(mouseX, mouseY, h[0], h[1], h[2], h[3])) continue;
                int act = h[4];
                if (act == ACT_PERSONALIZE || isPersonalizeAction(act)) {
                    perform(act);
                    return;
                }
            }
            personalizeOpen = false;
            return;
        }
        if (accountOpen) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                int[] h = hits.get(i);
                if (!in(mouseX, mouseY, h[0], h[1], h[2], h[3])) continue;
                int act = h[4];
                if (act == ACT_ACCOUNT) {
                    accountOpen = false;
                    return;
                }
                if (act >= ACT_ACC_PROFILE && act <= ACT_ACC_MENU) {
                    accountOpen = false;
                    perform(act);
                    return;
                }
            }
            accountOpen = false;
            return;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            int[] h = hits.get(i);
            if (in(mouseX, mouseY, h[0], h[1], h[2], h[3])) {
                perform(h[4]);
                return;
            }
        }
    }

    private static void perform(int action) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        Screen parent = lastScreen;
        if (action >= ACT_TOGGLE_ELEMENT_BASE && action < ACT_TOGGLE_ELEMENT_BASE + ELEMENT_KEYS.length) {
            LeatherConfig.toggleTitleElement(ELEMENT_KEYS[action - ACT_TOGGLE_ELEMENT_BASE]);
            return;
        }
        switch (action) {
            case ACT_HIDE_ALL:
                LeatherConfig.hideAllTitleElements();
                break;
            case ACT_ACCOUNT:
                accountOpen = !accountOpen;
                if (accountOpen) personalizeOpen = false;
                break;
            case ACT_PERSONALIZE:
                personalizeOpen = !personalizeOpen;
                if (personalizeOpen) accountOpen = false;
                break;
            case ACT_TOGGLE_LEATHER_UI: {
                boolean on = !LeatherConfig.isTitleLeatherUi();
                LeatherConfig.setTitleLeatherUi(on);
                personalizeOpen = true;
                if (!on) {
                    accountOpen = false;
                    buttonMover = false;
                    dragKey = null;
                    resizeKey = null;
                    dragButton = -1;
                }
                break;
            }
            case ACT_TAB_ELEMENTS:
                personalizeTab = 0;
                break;
            case ACT_TAB_STYLE:
                personalizeTab = 1;
                break;
            case ACT_MOVE_ELEMENTS:
                personalizeOpen = false;
                dragKey = null;
                dragButton = -1;
                buttonMover = true;
                break;
            case ACT_SIZE_DOWN:
                LeatherConfig.adjustTitleSkinScale(-5);
                break;
            case ACT_SIZE_UP:
                LeatherConfig.adjustTitleSkinScale(5);
                break;
            case ACT_LOGO_DOWN:
                LeatherConfig.adjustTitleLogoSize(-4);
                break;
            case ACT_LOGO_UP:
                LeatherConfig.adjustTitleLogoSize(4);
                break;
            case ACT_DIM_DOWN:
                LeatherConfig.adjustTitleDim(-5);
                break;
            case ACT_DIM_UP:
                LeatherConfig.adjustTitleDim(5);
                break;
            case ACT_TOGGLE_SPIN:
                LeatherConfig.setTitleSpin(!LeatherConfig.isTitleSpin());
                break;
            case ACT_SHOW_ALL:
                LeatherConfig.showAllTitleElements();
                break;
            case ACT_RESET_HOME:
                LeatherConfig.resetTitleLayout();
                break;
            case ACT_EXIT_MOVER:
                buttonMover = false;
                dragKey = null;
                dragButton = -1;
                break;
            case ACT_NETWORK:
                openMenu(LeatherMenuScreen.TAB_SOCIAL);
                break;
            case ACT_OPTIONS:
                com.leatherclient.bridge.RenderCompat.openScreen(mc, new OptionsScreen(parent, mc.options));
                break;
            case ACT_QUIT:
                mc.scheduleStop();
                break;
            case ACT_SINGLEPLAYER:
                com.leatherclient.bridge.RenderCompat.openScreen(mc, new SelectWorldScreen(parent));
                break;
            case ACT_MULTIPLAYER: {
                Screen next = mc.options != null && mc.options.skipMultiplayerWarning
                        ? new MultiplayerScreen(parent)
                        : new MultiplayerWarningScreen(parent);
                com.leatherclient.bridge.RenderCompat.openScreen(mc, next);
                break;
            }
            case ACT_ACC_PROFILE:
                openMenu(LeatherMenuScreen.TAB_PROFILE);
                break;
            case ACT_ACC_SOCIAL:
                if (connected()) openMenu(LeatherMenuScreen.TAB_SOCIAL);
                break;
            case ACT_ACC_SETTINGS:
                openMenu(LeatherMenuScreen.TAB_SETTINGS);
                break;
            case ACT_ACC_MENU:
                openMenu(0);
                break;
            case ACT_COSMETICS:
                openMenu(LeatherMenuScreen.TAB_PROFILE);
                break;
            case ACT_SKIN:
                com.leatherclient.bridge.RenderCompat.openScreen(mc, new SkinOptionsScreen(parent, mc.options));
                break;
            default:
                break;
        }
    }

    private static void openMenu(int tab) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        com.leatherclient.bridge.RenderCompat.openScreen(mc, new LeatherMenuScreen(tab));
    }

    // Called from FramebufferMixin inside a NanoVgRenderer begin()/end() frame.
    public static void renderNvg() {
        Anim.frame();
        UiRender.saveScaled(scale);
        UiRender.beginTheme(MenuTheme.FONT_SCALE, MenuTheme.RADIUS_SCALE);
        try {
            if (active()) render();
            else renderFallback();
        } finally {
            UiRender.endTheme();
            UiRender.restoreScale();
        }
    }

    private static void renderFallback() {
        hits.clear();
        moverRects.clear();
        drawPersonalizeButton();
        if (personalizeOpen) drawFallbackPanel();
    }

    private static void drawFallbackPanel() {
        int px = 18, py = 54, pw = 268, ph = 96;
        drawGlass(px, py, pw, ph, 10, PANEL, BORDER_HOVER);
        UiRender.text("Personalize Home", px + 12, py + 9, TEXT, 10.5f);
        drawToggleRow(px + 8, py + 32, pw - 16, 30, "Leather UI", LeatherConfig.isTitleLeatherUi(), ACT_TOGGLE_LEATHER_UI);
        UiRender.text("Off: vanilla Minecraft title screen", px + 12, py + 72, 0x99FFFFFF, 8f);
    }

    private static void addMoverRect(int x, int y, int w, int h, String key, int baseX, int baseY) {
        moverRects.add(new Object[]{new int[]{x, y, w, h}, key, new int[]{baseX, baseY}});
    }

    private static int[] elementPos(String key, int baseX, int baseY) {
        return new int[]{baseX + LeatherConfig.getTitleOffsetDx(key), baseY + LeatherConfig.getTitleOffsetDy(key)};
    }

    private static void render() {
        hits.clear();
        moverRects.clear();

        // Background dim (personalizable 0-80%).
        int dim = LeatherConfig.getTitleDim();
        if (dim > 0) {
            UiRender.fill(0, 0, Math.round(vw), Math.round(vh), (Math.round(dim / 100f * 255f) << 24));
        }

        float cx = vw / 2f;
        boolean connected = connected();

        // --- Left side: draggable player preview + skin buttons ---
        String previewUser = LeatherNetworkClient.getLocalPlayerUsername();
        if (LeatherConfig.isTitleShowSkin()) {
            TitlePlayerPreview.render(vw, vh, previewUser);
            int[] mr = TitlePlayerPreview.modelRect(vw, vh);
            int[] mb = TitlePlayerPreview.modelBaseRect(vw, vh);
            addMoverRect(mr[0], mr[1], mr[2], mr[3], "skinModel", mb[0], mb[1]);
        }
        drawPlayerButtons(vw, vh);

        // --- Center column: logo, wordmark, three stacked main buttons ---
        int logoSize = LeatherConfig.getTitleLogoSize();
        float logoY = Math.max(16f, (vh - (logoSize + 184f)) / 2f);
        float titleY = logoY + logoSize + 12f + 11f;
        float btnY = titleY + 11f + 26f;

        if (LeatherConfig.isTitleShowLogo()) {
            int baseX = Math.round(cx - logoSize / 2f), baseY = Math.round(logoY);
            int[] pos = elementPos("logo", baseX, baseY);
            int[] lsz = LeatherConfig.getTitleElementSize("logo");
            int lw = lsz != null ? lsz[0] : logoSize, lh = lsz != null ? lsz[1] : logoSize;
            int logo = UiRender.asyncImage("leather-title-logo", LeatherTitleMenu::loadLogoBytes);
            if (logo >= 0) {
                UiRender.image(logo, pos[0], pos[1], lw, lh, 0f, 1f);
            } else {
                UiRender.roundedRect(pos[0] + lw / 4, pos[1] + lh / 4,
                        Math.max(2, lw / 2), Math.max(2, lh / 2), 12, 0xFFFFFFFF);
            }
            addMoverRect(pos[0], pos[1], lw, lh, "logo", baseX, baseY);
        }
        if (LeatherConfig.isTitleShowTitle()) {
            String title = "Leather Client";
            float tw = UiRender.width(title, 22f);
            int baseX = Math.round(cx - tw / 2f), baseY = Math.round(titleY - 13f);
            int[] pos = elementPos("title", baseX, baseY);
            int[] tsz = LeatherConfig.getTitleElementSize("title");
            int tidW = tsz != null ? tsz[0] : Math.max(1, Math.round(tw));
            int tidH = tsz != null ? tsz[1] : 26;
            float k = Math.max(0.35f, Math.min(3f, tidH / 26f));
            UiRender.textCentered(title, pos[0] + tidW / 2f, pos[1] + tidH / 2f, TEXT, 22f * k);
            addMoverRect(pos[0], pos[1], tidW, tidH, "title", baseX, baseY);
        }

        float btnW = 214f, btnH = 34f, btnGap = 11f;
        int baseBX = Math.round(cx - btnW / 2f);
        if (LeatherConfig.isTitleShowSingleplayer()) {
            drawMainButton("singleplayer", "Singleplayer", ICON_PLAY, ACT_SINGLEPLAYER, baseBX, Math.round(btnY));
        }
        if (LeatherConfig.isTitleShowMultiplayer()) {
            drawMainButton("multiplayer", "Multiplayer", ICON_USERS, ACT_MULTIPLAYER, baseBX, Math.round(btnY + btnH + btnGap));
        }
        if (LeatherConfig.isTitleShowOptions()) {
            drawMainButton("options", "Options...", ICON_SLIDERS, ACT_OPTIONS, baseBX, Math.round(btnY + (btnH + btnGap) * 2f));
        }

        // --- Bottom-right version ---
        if (LeatherConfig.isTitleShowVersion()) {
            String ver = versionText();
            float verSize = 8.5f;
            float verW = UiRender.width(ver, verSize);
            int baseX = Math.round(vw - 18f - verW), baseY = Math.round(vh - 22f);
            int[] pos = elementPos("version", baseX, baseY);
            int[] vsz = LeatherConfig.getTitleElementSize("version");
            int vw0 = vsz != null ? vsz[0] : Math.max(1, Math.round(verW)), vh0 = vsz != null ? vsz[1] : 14;
            float k = Math.max(0.4f, Math.min(3f, vh0 / 14f));
            UiRender.text(ver, pos[0], Math.round(pos[1] + (vh0 - 8.5f * k) / 2f), 0x99FFFFFF, 8.5f * k);
            addMoverRect(pos[0], pos[1], vw0, vh0, "version", baseX, baseY);
        }

        // --- Top-right: account pill, Leather Network button, small Quit button ---
        drawTopRight(connected);

        // --- Top-left: home personalization panel / element mover ---
        if (buttonMover) {
            drawMoverUi(vw, vh);
        } else {
            drawPersonalizeButton();
            if (personalizeOpen) drawPersonalizePanel();
        }
    }

    private static void drawMainButton(String key, String label, int iconKind, int action, int baseX, int baseY) {
        int[] sz = LeatherConfig.getTitleElementSize(key);
        int w = sz != null ? sz[0] : 214, h = sz != null ? sz[1] : 34;
        int[] pos = elementPos(key, baseX, baseY);
        drawActionButton(pos[0], pos[1], w, h, label, iconKind, action);
        addMoverRect(pos[0], pos[1], w, h, key, baseX, baseY);
    }

    private static void drawTopRight(boolean connected) {
        String user = LeatherNetworkClient.getLocalPlayerUsername();
        if (user == null || user.isEmpty()) user = "Player";

        int iconS = 30, iconGap = 7, margin = 18, top = 16;
        int quitBaseX = Math.round(vw - margin - iconS);
        int netBaseX = quitBaseX - iconGap - iconS;

        float fs = 10f;
        float nameW = UiRender.width(user, fs);
        int pillH = 30, av = 20;
        int pillW = Math.round(8 + av + 7 + nameW + 6 + 9 + 8);
        int pillBaseX = netBaseX - 8 - pillW;

        int[] pillPos = elementPos("account", pillBaseX, top);
        int[] netPos = elementPos("network", netBaseX, top);
        int[] quitPos = elementPos("quit", quitBaseX, top);
        int[] asz = LeatherConfig.getTitleElementSize("account");
        int aw = asz != null ? asz[0] : pillW, ah = asz != null ? asz[1] : pillH;
        int[] nsz = LeatherConfig.getTitleElementSize("network");
        int nw = nsz != null ? nsz[0] : iconS, nh = nsz != null ? nsz[1] : iconS;
        int[] qsz = LeatherConfig.getTitleElementSize("quit");
        int qw = qsz != null ? qsz[0] : iconS, qh = qsz != null ? qsz[1] : iconS;
        int pillX = pillPos[0], pillY = pillPos[1], netX = netPos[0], netY = netPos[1], quitX = quitPos[0], quitY = quitPos[1];

        if (!LeatherConfig.isTitleShowAccount()) accountOpen = false;

        if (LeatherConfig.isTitleShowAccount()) {
            float k = Math.max(0.5f, Math.min(2f, ah / 30f));
            boolean pillHover = in(mouseX, mouseY, pillX, pillY, aw, ah);
            float pt = fx.value("account", pillHover || accountOpen);
            drawGlass(pillX, pillY, aw, ah, 8 * k,
                    MenuTheme.mix(GLASS, GLASS_HOVER, pt), MenuTheme.mix(BORDER, BORDER_HOVER, pt));
            int av0 = Math.round(20 * k), pad0 = Math.round(8 * k);
            int avX = pillX + pad0, avY = pillY + (ah - av0) / 2;
            int skin = UiRender.skin(user);
            if (skin >= 0) {
                UiRender.image(skin, avX, avY, av0, av0, 2f, 1f);
            } else {
                UiRender.roundedRect(avX, avY, av0, av0, 2f, 0xFF2B3D31);
                UiRender.textCentered(user.substring(0, 1).toUpperCase(), avX + av0 / 2f, avY + av0 / 2f, TEXT, 10f * k);
            }
            float nameFs = fs * k;
            float nameWk = UiRender.width(user, nameFs);
            float nameCx = pillX + pad0 + av0 + 7 * k + nameWk / 2f;
            UiRender.textCentered(UiRender.fit(user, Math.max(8, aw - av0 - pad0 * 2 - 26), nameFs), nameCx, pillY + ah / 2f, TEXT, nameFs);
            float chevCx = pillX + aw - Math.round(8 * k) - 4.5f * k;
            if (accountOpen) UiIcons.chevronUp(chevCx, pillY + ah / 2f, 9f * k, TEXT_SOFT);
            else UiIcons.chevronDown(chevCx, pillY + ah / 2f, 9f * k, TEXT_SOFT);
            hits.add(new int[]{pillX, pillY, aw, ah, ACT_ACCOUNT});
            addMoverRect(pillX, pillY, aw, ah, "account", pillBaseX, top);
        }
        int anchorW = LeatherConfig.isTitleShowAccount() ? aw : 0;
        int anchorX = LeatherConfig.isTitleShowAccount() ? pillX : Math.round(vw - margin - anchorW);

        if (LeatherConfig.isTitleShowNetwork()) {
            float k = Math.max(0.5f, Math.min(2f, Math.min(nw, nh) / 30f));
            boolean netHover = in(mouseX, mouseY, netX, netY, nw, nh);
            float nt = fx.value("networkIcon", netHover);
            drawGlass(netX, netY, nw, nh, 8 * k,
                    MenuTheme.mix(GLASS, GLASS_HOVER, nt), MenuTheme.mix(BORDER, BORDER_HOVER, nt));
            int logo = UiRender.asyncImage("leather-title-logo", LeatherTitleMenu::loadLogoBytes);
            int mark = Math.max(6, Math.round(16 * k));
            if (logo >= 0) {
                UiRender.image(logo, Math.round(netX + (nw - mark) / 2f), Math.round(netY + (nh - mark) / 2f),
                        mark, mark, 0f, 1f);
            } else {
                int mk = Math.max(4, Math.round(11 * k));
                UiRender.roundedRect(netX + (nw - mk) / 2, netY + (nh - mk) / 2, mk, mk, 3, 0xFFFFFFFF);
            }
            hits.add(new int[]{netX, netY, nw, nh, ACT_NETWORK});
            addMoverRect(netX, netY, nw, nh, "network", netBaseX, top);
            if (netHover && !buttonMover) drawTooltip("Leather Network", netX + nw / 2, netY + nh + 8);
        }

        if (LeatherConfig.isTitleShowQuit()) {
            float k = Math.max(0.5f, Math.min(2f, Math.min(qw, qh) / 30f));
            boolean quitHover = in(mouseX, mouseY, quitX, quitY, qw, qh);
            float qt = fx.value("quitBtn", quitHover);
            drawGlass(quitX, quitY, qw, qh, 8 * k,
                    MenuTheme.mix(GLASS, GLASS_HOVER, qt), MenuTheme.mix(BORDER, BORDER_HOVER, qt));
            drawIcon(ICON_CLOSE, quitX + qw / 2f, quitY + qh / 2f, 13f * k, TEXT);
            hits.add(new int[]{quitX, quitY, qw, qh, ACT_QUIT});
            addMoverRect(quitX, quitY, qw, qh, "quit", quitBaseX, top);
            if (quitHover && !buttonMover) drawTooltip("Quit Game", quitX + qw / 2, quitY + qh + 8);
        }

        if (!accountOpen) return;

        int dw = 198;
        int dx = Math.max(18, Math.min(Math.round(vw - margin - dw), anchorX + anchorW - dw));
        int dy = pillY + ah + 8;
        int pad = 7, headerH = 42, rowH = 29;
        String[] labels = {"Profile & cosmetics", "Social", "Settings", "Client menu"};
        int[] icons = {ICON_USER, ICON_CHAT, ICON_GEAR, ICON_GRID};
        int[] actions = {ACT_ACC_PROFILE, ACT_ACC_SOCIAL, ACT_ACC_SETTINGS, ACT_ACC_MENU};
        boolean[] enabled = {true, connected, true, true};
        int dh = pad + headerH + 1 + rowH * labels.length + pad;
        drawGlass(dx, dy, dw, dh, 10, PANEL, BORDER_HOVER);

        UiRender.text(UiRender.fit(user, dw - 28, 10f), dx + 12, dy + 10, TEXT, 10f);
        int statusDot = connected ? MenuTheme.ONLINE : MenuTheme.DANGER;
        UiRender.roundedRect(dx + 12, dy + 29, 6, 6, 3f, statusDot);
        String status = connected ? "Leather Network online" : "Leather Network offline";
        UiRender.text(UiRender.fit(status, dw - 46, 7.5f), dx + 23, dy + 27, TEXT_SOFT, 7.5f);
        UiRender.fill(dx + pad, dy + pad + headerH, dw - pad * 2, 1, 0x22FFFFFF);

        int ry = dy + pad + headerH + 1;
        for (int i = 0; i < labels.length; i++) {
            int rx = dx + 5, rw = dw - 10;
            boolean rowHover = enabled[i] && in(mouseX, mouseY, rx, ry, rw, rowH);
            if (rowHover) UiRender.roundedRect(rx, ry, rw, rowH, 6, 0x26FFFFFF);
            int color = enabled[i] ? (rowHover ? TEXT : TEXT_SOFT) : 0x66FFFFFF;
            drawIcon(icons[i], rx + 17, ry + rowH / 2f, 12f, color);
            UiRender.text(labels[i], rx + 32, ry + (rowH - 9) / 2, color, 9f);
            if (enabled[i]) hits.add(new int[]{rx, ry, rw, rowH, actions[i]});
            ry += rowH;
        }
    }

    private static int[] buttonDefaults(float vw, float vh) {
        float modelCx = TitlePlayerPreview.centerX(vw);
        float feet = TitlePlayerPreview.feetY(vh);
        int bw = 134, bh = 30, gap = 8;
        int bx = Math.round(modelCx - (bw * 2 + gap) / 2f);
        int by = Math.round(feet + 10f);
        return new int[]{bx, by, bx + bw + gap, by, bw, bh};
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void drawPlayerButtons(float vw, float vh) {
        if (!LeatherConfig.isTitleShowButtons()) {
            buttonRects[0][2] = 0;
            buttonRects[1][2] = 0;
            return;
        }
        int[] d = buttonDefaults(vw, vh);
        int[] sz0 = LeatherConfig.getTitleElementSize("cosmetics");
        int[] sz1 = LeatherConfig.getTitleElementSize("skinBtn");
        int w0 = sz0 != null ? sz0[0] : d[4], h0 = sz0 != null ? sz0[1] : d[5];
        int w1 = sz1 != null ? sz1[0] : d[4], h1 = sz1 != null ? sz1[1] : d[5];
        int vwi = Math.round(vw), vhi = Math.round(vh);
        int x0 = clampInt(d[0] + LeatherConfig.getTitleOffsetDx("cosmetics"), 6, Math.max(6, vwi - w0 - 6));
        int y0 = clampInt(d[1] + LeatherConfig.getTitleOffsetDy("cosmetics"), 6, Math.max(6, vhi - h0 - 6));
        int x1 = clampInt(d[2] + LeatherConfig.getTitleOffsetDx("skinBtn"), 6, Math.max(6, vwi - w1 - 6));
        int y1 = clampInt(d[3] + LeatherConfig.getTitleOffsetDy("skinBtn"), 6, Math.max(6, vhi - h1 - 6));
        buttonRects[0] = new int[]{x0, y0, w0, h0};
        buttonRects[1] = new int[]{x1, y1, w1, h1};
        drawTextButton(x0, y0, w0, h0, "Leather Cosmetics", ICON_SHIRT, ACT_COSMETICS);
        addMoverRect(x0, y0, w0, h0, "cosmetics", d[0], d[1]);
        drawTextButton(x1, y1, w1, h1, "Skin", ICON_USER, ACT_SKIN);
        addMoverRect(x1, y1, w1, h1, "skinBtn", d[2], d[3]);
    }

    private static void drawTextButton(int x, int y, int w, int h, String label, int iconKind, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        boolean dragged = buttonMover && (("cosmetics".equals(dragKey) && action == ACT_COSMETICS)
                || ("skinBtn".equals(dragKey) && action == ACT_SKIN));
        float t = fx.value("btn:" + action, hover || dragged);
        int bg = MenuTheme.mix(GLASS, GLASS_HOVER, t);
        int border = MenuTheme.mix(BORDER, BORDER_HOVER, t);
        if (buttonMover) border = MenuTheme.mix(border, BORDER_HOVER, 0.55f);
        drawGlass(x, y, w, h, 8, bg, border);
        float k = Math.max(0.65f, Math.min(1.8f, Math.min(w / 134f, h / 30f)));
        float fs = 9.5f * k, iconSize = 12f * k, iconGap = 6f * k;
        float tw = UiRender.width(label, fs);
        float total = iconSize + iconGap + tw;
        float start = x + (w - total) / 2f;
        float midY = y + h / 2f;
        drawIcon(iconKind, start + iconSize / 2f, midY, iconSize, TEXT);
        UiRender.textCentered(label, start + iconSize + iconGap + tw / 2f, midY, TEXT, fs);
        hits.add(new int[]{x, y, w, h, action});
    }

    // ---------- Home personalization UI ----------

    private static void drawPersonalizeButton() {
        int x = 18, y = 16, size = 30;
        boolean hover = in(mouseX, mouseY, x, y, size, size);
        float t = fx.value("personalize", hover || personalizeOpen);
        drawGlass(x, y, size, size, 8, MenuTheme.mix(GLASS, GLASS_HOVER, t), MenuTheme.mix(BORDER, BORDER_HOVER, t));
        drawIcon(ICON_SLIDERS, x + size / 2f, y + size / 2f, 14f, hover || personalizeOpen ? TEXT : TEXT_SOFT);
        hits.add(new int[]{x, y, size, size, ACT_PERSONALIZE});
        if (hover && !personalizeOpen) drawTooltip("Personalize Home", x + size / 2, y + size + 8);
    }

    private static void drawPanelRow(int x, int y, int w, int h, boolean hover) {
        UiRender.roundedRect(x, y, w, h, 7, hover ? 0x99232328 : 0x660F0F12);
    }

    private static void drawSwitch(int x, int y, boolean on, boolean hover) {
        int sw = 26, sh = 14;
        int track = on ? 0xFFD9D9DF : 0xFF333338;
        if (hover) track = MenuTheme.mix(track, 0xFFFFFFFF, 0.10f);
        UiRender.roundedRect(x, y, sw, sh, sh / 2f, track);
        int knob = 10;
        int kx = Math.round(x + 2 + (on ? sw - knob - 4 : 0));
        UiRender.roundedRect(kx, y + 2, knob, knob, knob / 2f, on ? 0xFF18181B : 0xFFA8A8B0);
    }

    private static void drawToggleRow(int x, int y, int w, int h, String label, boolean on, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        drawPanelRow(x, y, w, h, hover);
        UiRender.text(UiRender.fit(label, w - 10 - 26 - 8, 9.5f), x + 10, y + (h - 10) / 2, TEXT, 9.5f);
        drawSwitch(x + w - 8 - 26, y + (h - 14) / 2, on, hover);
        hits.add(new int[]{x, y, w, h, action});
    }

    private static void drawToggleCell(int x, int y, int w, int h, String label, boolean on, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        drawPanelRow(x, y, w, h, hover);
        UiRender.text(UiRender.fit(label, w - 8 - 26 - 6, 8.5f), x + 8, y + (h - 9) / 2, TEXT, 8.5f);
        drawSwitch(x + w - 7 - 26, y + (h - 14) / 2, on, hover);
        hits.add(new int[]{x, y, w, h, action});
    }

    private static void drawPanelActionRow(int x, int y, int w, int h, String label, String right, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        drawPanelRow(x, y, w, h, hover);
        UiRender.text(label, x + 10, y + (h - 10) / 2, TEXT, 9.5f);
        if (right != null && !right.isEmpty()) {
            UiRender.text(right, x + w - 10 - UiRender.width(right, 9f), y + (h - 9) / 2, TEXT_SOFT, 9f);
        }
        hits.add(new int[]{x, y, w, h, action});
    }

    private static void drawStepperRow(int x, int y, int w, int h, String label, String value,
                                       int downAct, int upAct, boolean canDown, boolean canUp) {
        drawPanelRow(x, y, w, h, false);
        UiRender.text(label, x + 10, y + (h - 10) / 2, TEXT, 9.5f);
        int btn = 22, valW = 44, gap = 4;
        int controlsW = btn * 2 + valW + gap * 2;
        int sx = x + w - 8 - controlsW;
        int sy = y + (h - btn) / 2;
        drawStepperButton(sx, sy, btn, false, canDown, downAct);
        UiRender.textCentered(value, sx + btn + gap + valW / 2f, y + h / 2f, TEXT, 9f);
        drawStepperButton(sx + btn + gap + valW + gap, sy, btn, true, canUp, upAct);
    }

    private static void drawPersonalizePanel() {
        int px = 18, py = 54, pw = 268, ph = 320;
        drawGlass(px, py, pw, ph, 10, PANEL, BORDER_HOVER);
        UiRender.text("Personalize Home", px + 12, py + 9, TEXT, 10.5f);

        // Master switch: off restores the vanilla Minecraft title screen.
        drawToggleRow(px + 8, py + 26, pw - 16, 28, "Leather UI", LeatherConfig.isTitleLeatherUi(), ACT_TOGGLE_LEATHER_UI);

        // Tabs
        int tabY = py + 60, tabH = 19;
        drawTab(px + 8, tabY, 82, tabH, "Elements", personalizeTab == 0, ACT_TAB_ELEMENTS);
        drawTab(px + 94, tabY, 70, tabH, "Style", personalizeTab == 1, ACT_TAB_STYLE);
        UiRender.fill(px + 8, py + 82, pw - 16, 1, 0x22FFFFFF);

        int x0 = px + 8, contentY = py + 89;
        if (personalizeTab == 0) {
            int cellW = (pw - 16 - 4) / 2, cellH = 24, rowStep = 27;
            for (int i = 0; i < ELEMENT_KEYS.length; i++) {
                int col = i % 2, row = i / 2;
                int x = x0 + col * (cellW + 4), y = contentY + row * rowStep;
                drawToggleCell(x, y, cellW, cellH, ELEMENT_LABELS[i],
                        LeatherConfig.isTitleElementVisible(ELEMENT_KEYS[i]),
                        ACT_TOGGLE_ELEMENT_BASE + i);
            }
            int hx = x0 + (cellW + 4), hy = contentY + 5 * rowStep;
            boolean hHover = in(mouseX, mouseY, hx, hy, cellW, cellH);
            drawPanelRow(hx, hy, cellW, cellH, hHover);
            UiRender.textCentered("Hide all", hx + cellW / 2f, hy + cellH / 2f, TEXT, 8.5f);
            hits.add(new int[]{hx, hy, cellW, cellH, ACT_HIDE_ALL});
            int sy = contentY + 6 * rowStep + 3;
            drawPanelActionRow(x0, sy, pw - 16, 24, "Show all elements", null, ACT_SHOW_ALL);
            drawPanelActionRow(x0, sy + 29, pw - 16, 28, "Move elements", "Open", ACT_MOVE_ELEMENTS);
        } else {
            int w = pw - 16, y = contentY;
            drawStepperRow(x0, y, w, 32, "Skin size", LeatherConfig.getTitleSkinScale() + "%",
                    ACT_SIZE_DOWN, ACT_SIZE_UP,
                    LeatherConfig.getTitleSkinScale() > 40, LeatherConfig.getTitleSkinScale() < 110);
            y += 38;
            drawStepperRow(x0, y, w, 32, "Logo size", LeatherConfig.getTitleLogoSize() + "px",
                    ACT_LOGO_DOWN, ACT_LOGO_UP,
                    LeatherConfig.getTitleLogoSize() > 36, LeatherConfig.getTitleLogoSize() < 96);
            y += 38;
            drawStepperRow(x0, y, w, 32, "Background dim", LeatherConfig.getTitleDim() + "%",
                    ACT_DIM_DOWN, ACT_DIM_UP,
                    LeatherConfig.getTitleDim() > 0, LeatherConfig.getTitleDim() < 80);
            y += 38;
            drawToggleRow(x0, y, w, 30, "Idle model spin", LeatherConfig.isTitleSpin(), ACT_TOGGLE_SPIN);
            y += 36;
            drawPanelActionRow(x0, y, w, 28, "Reset all home settings", null, ACT_RESET_HOME);
        }
    }

    private static void drawTab(int x, int y, int w, int h, String label, boolean active, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        if (active) UiRender.roundedRect(x, y, w, h, 6, 0x992A2A30);
        else if (hover) UiRender.roundedRect(x, y, w, h, 6, 0x551C1C20);
        UiRender.textCentered(label, x + w / 2f, y + h / 2f, active ? TEXT : TEXT_SOFT, 9f);
        hits.add(new int[]{x, y, w, h, action});
    }

    private static void drawStepperButton(int x, int y, int size, boolean plus, boolean enabled, int action) {
        boolean hover = enabled && in(mouseX, mouseY, x, y, size, size);
        float t = fx.value("step:" + action, hover);
        drawGlass(x, y, size, size, 6, MenuTheme.mix(GLASS, GLASS_HOVER, t),
                enabled ? MenuTheme.mix(BORDER, BORDER_HOVER, t) : 0x33FFFFFF);
        int col = enabled ? TEXT : 0x55FFFFFF;
        if (plus) UiIcons.plus(x + size / 2f, y + size / 2f, 11f, col);
        else UiIcons.minus(x + size / 2f, y + size / 2f, 11f, col);
        if (enabled) hits.add(new int[]{x, y, size, size, action});
    }

    private static String elementLabel(String key) {
        for (int i = 0; i < ELEMENT_KEYS.length; i++) if (ELEMENT_KEYS[i].equals(key)) return ELEMENT_LABELS[i];
        if ("cosmetics".equals(key)) return "Leather Cosmetics";
        if ("skinBtn".equals(key)) return "Skin";
        if ("skinModel".equals(key)) return "Skin Model";
        return key == null ? "" : key;
    }

    private static void drawMoverUi(float vw, float vh) {
        int w = 150, h = 24;
        exitEditW = w; exitEditH = h;
        exitEditX = Math.round(vw / 2f - w / 2f);
        exitEditY = 16;
        boolean hover = in(mouseX, mouseY, exitEditX, exitEditY, w, h);
        drawGlass(exitEditX, exitEditY, w, h, 8, hover ? GLASS_HOVER : GLASS, hover ? BORDER_HOVER : BORDER);
        UiRender.textCentered("Exit Edit Mode", exitEditX + w / 2f, exitEditY + h / 2f, TEXT, 9.5f);

        // Outline the element under the cursor (or being dragged).
        String hoveredKey = dragKey;
        int[] outline = null;
        if (dragKey != null) {
            for (Object[] e : moverRects) {
                if (dragKey.equals(e[1])) { outline = (int[]) e[0]; break; }
            }
        } else {
            for (int i = moverRects.size() - 1; i >= 0; i--) {
                Object[] e = moverRects.get(i);
                int[] r = (int[]) e[0];
                if (in(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
                    outline = r;
                    hoveredKey = (String) e[1];
                    break;
                }
            }
        }
        for (Object[] e : moverRects) {
            int[] r = (int[]) e[0];
            if (r == outline) continue;
            drawRectOutline(r[0] - 2, r[1] - 2, r[2] + 4, r[3] + 4, 0x38FFFFFF);
        }
        if (outline != null) {
            drawRectOutline(outline[0] - 3, outline[1] - 3, outline[2] + 6, outline[3] + 6, 0xE6FFFFFF);
        }
        // Corner resize handles on resizable buttons
        for (Object[] e : moverRects) {
            int[] r = (int[]) e[0];
            String k = (String) e[1];
            boolean active = k.equals(hoveredKey) || k.equals(resizeKey);
            int hs = active ? 9 : 7;
            int hx = r[0] + r[2] - hs + 2, hy = r[1] + r[3] - hs + 2;
            UiRender.roundedRect(hx, hy, hs, hs, 2f, active ? 0xFFFFFFFF : 0x99FFFFFF);
            UiRender.roundedRect(hx + 2, hy + 2, hs - 4, hs - 4, 1f, 0xFF18181B);
        }
        String hint;
        if (resizeKey != null) hint = elementLabel(resizeKey) + "  ·  drag to resize";
        else if (hoveredKey != null) hint = elementLabel(hoveredKey) + "  ·  drag to move · corner to resize";
        else hint = "Drag elements to move  ·  drag a corner handle to resize";
        UiRender.textCentered(UiRender.fit(hint, Math.round(vw - 40), 9f), vw / 2f, exitEditY + h + 11, 0xCCFFFFFF, 9f);
    }

    private static void drawRectOutline(int bx, int by, int bw, int bh, int col) {
        UiRender.fill(bx, by, bw, 1, col);
        UiRender.fill(bx, by + bh - 1, bw, 1, col);
        UiRender.fill(bx, by, 1, bh, col);
        UiRender.fill(bx + bw - 1, by, 1, bh, col);
    }

    private static boolean isResizableKey(String key) {
        return key != null;
    }

    private static void handleMoverInput(boolean down) {
        if (down && !mouseWasDown) {
            if (in(mouseX, mouseY, exitEditX, exitEditY, exitEditW, exitEditH)) {
                buttonMover = false;
                dragKey = null;
                dragButton = -1;
                return;
            }
            dragKey = null;
            resizeKey = null;
            dragButton = -1;
            for (int i = moverRects.size() - 1; i >= 0; i--) {
                Object[] e = moverRects.get(i);
                int[] r = (int[]) e[0];
                if (!in(mouseX, mouseY, r[0], r[1], r[2], r[3])) continue;
                String key = (String) e[1];
                if (isResizableKey(key) && mouseX >= r[0] + r[2] - 11 && mouseX <= r[0] + r[2] + 4
                        && mouseY >= r[1] + r[3] - 11 && mouseY <= r[1] + r[3] + 4) {
                    resizeKey = key;
                    resizePressY = Math.round(mouseY);
                    resizeStartPct = LeatherConfig.getTitleSkinScale();
                    resizeStartH = r[3];
                    return;
                }
                dragKey = key;
                int[] base = (int[]) e[2];
                dragBaseX = base[0];
                dragBaseY = base[1];
                dragW = r[2];
                dragH = r[3];
                dragOffX = mouseX - r[0];
                dragOffY = mouseY - r[1];
                return;
            }
        }
        if (resizeKey != null) {
            if (!down) {
                resizeKey = null;
                return;
            }
            int[] rr = null;
            for (Object[] e : moverRects) {
                if (resizeKey.equals(e[1])) { rr = (int[]) e[0]; break; }
            }
            if ("skinModel".equals(resizeKey)) {
                int dy = Math.round(mouseY) - resizePressY;
                int newH = Math.max(30, resizeStartH + dy);
                int pct = Math.round((resizeStartPct * newH / (float) Math.max(1, resizeStartH)) / 5f) * 5;
                LeatherConfig.setTitleSkinScale(pct);
                return;
            }
            if (rr != null) {
                int minW, minH;
                if ("cosmetics".equals(resizeKey) || "skinBtn".equals(resizeKey)) { minW = 80; minH = 24; }
                else if ("singleplayer".equals(resizeKey) || "multiplayer".equals(resizeKey) || "options".equals(resizeKey)) { minW = 120; minH = 26; }
                else if ("logo".equals(resizeKey)) { minW = 24; minH = 24; }
                else if ("title".equals(resizeKey)) { minW = 60; minH = 16; }
                else if ("version".equals(resizeKey)) { minW = 40; minH = 10; }
                else if ("account".equals(resizeKey)) { minW = 60; minH = 22; }
                else { minW = 18; minH = 18; }
                int maxW = Math.max(minW, Math.round(vw) - rr[0] - 6);
                int maxH = Math.max(minH, Math.round(vh) - rr[1] - 6);
                int nw = clampInt(Math.round(mouseX - rr[0]), minW, maxW);
                int nh = clampInt(Math.round(mouseY - rr[1]), minH, maxH);
                LeatherConfig.setTitleElementSize(resizeKey, nw, nh);
            }
            return;
        }
        if (dragKey == null) return;
        if (!down) {
            dragKey = null;
            resizeKey = null;
            return;
        }
        int vwi = Math.round(vw), vhi = Math.round(vh);
        int nx = clampInt(Math.round(mouseX - dragOffX), 6, Math.max(6, vwi - dragW - 6));
        int ny = clampInt(Math.round(mouseY - dragOffY), 6, Math.max(6, vhi - dragH - 6));
        LeatherConfig.setTitleOffset(dragKey, nx - dragBaseX, ny - dragBaseY);
    }

    // ---------- Shared clean button style ----------

    private static void drawActionButton(int x, int y, int w, int h, String label, int iconKind, int action) {
        boolean hover = in(mouseX, mouseY, x, y, w, h);
        float t = fx.value("btn:" + action, hover);
        int bg = MenuTheme.mix(GLASS, GLASS_HOVER, t);
        int border = MenuTheme.mix(BORDER, BORDER_HOVER, t);
        drawGlass(x, y, w, h, 8, bg, border);
        float k = Math.max(0.6f, Math.min(2f, Math.min(w / 214f, h / 34f)));
        float fs = 12f * k, iconSize = 13f * k, iconGap = 8f * k;
        float tw = UiRender.width(label, fs);
        float total = iconSize + iconGap + tw;
        float start = x + (w - total) / 2f;
        float midY = y + h / 2f;
        drawIcon(iconKind, start + iconSize / 2f, midY, iconSize, TEXT);
        UiRender.textCentered(label, start + iconSize + iconGap + tw / 2f, midY, TEXT, fs);
        hits.add(new int[]{x, y, w, h, action});
    }

    // Clean flat button: simple rounded fill with a thin border.
    private static void drawGlass(int x, int y, int w, int h, float radius, int bg, int border) {
        UiRender.roundedOutline(x, y, w, h, radius, 1, border, bg);
    }

    private static void drawTooltip(String tip, int centerX, int topY) {
        float ts = 8f;
        int tw = Math.round(UiRender.width(tip, ts)) + 16, th = 20;
        int tx = Math.max(18, Math.min(Math.round(vw - 18 - tw), centerX - tw / 2));
        drawGlass(tx, topY, tw, th, 7, PANEL, BORDER);
        UiRender.textCentered(tip, tx + tw / 2f, topY + th / 2f, TEXT, ts);
    }

    private static void drawIcon(int icon, float cx, float cy, float size, int color) {
        switch (icon) {
            case ICON_PLAY: UiIcons.play(cx, cy, size, color); break;
            case ICON_USERS: UiIcons.users(cx, cy, size, color); break;
            case ICON_SLIDERS: UiIcons.sliders(cx, cy, size, color); break;
            case ICON_POWER: UiIcons.power(cx, cy, size, color); break;
            case ICON_USER: UiIcons.user(cx, cy, size, color); break;
            case ICON_GEAR: UiIcons.gear(cx, cy, size, color); break;
            case ICON_CHAT: UiIcons.chat(cx, cy, size, color); break;
            case ICON_GRID: UiIcons.grid(cx, cy, size, color); break;
            case ICON_CLOSE: UiIcons.close(cx, cy, size, color); break;
            case ICON_SHIRT: UiIcons.shirt(cx, cy, size, color); break;
            case ICON_MOVE: UiIcons.move(cx, cy, size, color); break;
            default: break;
        }
    }

    private static byte[] loadLogoBytes() throws Exception {
        try (java.io.InputStream in = LeatherTitleMenu.class.getResourceAsStream(
                "/assets/leathercompanion/textures/title_logo.png")) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private static String versionText() {
        if (versionLabel != null) return versionLabel;
        String v = "";
        try {
            v = net.fabricmc.loader.api.FabricLoader.getInstance()
                    .getModContainer("leathercompanion")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("");
        } catch (Throwable ignored) {
        }
        versionLabel = v.isEmpty() ? "Leather Client" : "Leather Client v" + v;
        return versionLabel;
    }
}
