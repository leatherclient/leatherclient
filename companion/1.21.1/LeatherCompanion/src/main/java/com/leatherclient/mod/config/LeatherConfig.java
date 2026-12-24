package com.leatherclient.mod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.leatherclient.mod.LeatherCompanionClient;
import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.HudModule;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public class LeatherConfig {
    private static final String LEATHER_NOTICE = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    // The launcher passes -Dleather.syncConfig=<path> for instances with "sync" turned on, so
    // they all read/write the same file instead of their own per-instance config - the launcher
    // enforces only one such instance runs at a time (sync.lock), since this file isn't safe for
    // concurrent writers.
    private static final File CONFIG_FILE = System.getProperty("leather.syncConfig") != null
        ? new File(System.getProperty("leather.syncConfig"))
        : new File(FabricLoader.getInstance().getConfigDir().toFile(), "leathercompanion_hud.json");

    public static class ModuleState {
        public int x;
        public int y;
        public boolean enabled;
        public int keybind = -1;
        public int anchor;   // x and y are measured from this point; see HudModule
        public int scale;    // percent; 0 in configs from before it existed

        public ModuleState(int x, int y, boolean enabled, int keybind, int anchor, int scale) {
            this.x = x;
            this.y = y;
            this.enabled = enabled;
            this.keybind = keybind;
            this.anchor = anchor;
            this.scale = scale;
        }
    }

    public static class WindowState {
        public int x;
        public int y;
        public boolean expanded;

        public WindowState(int x, int y, boolean expanded) {
            this.x = x;
            this.y = y;
            this.expanded = expanded;
        }
    }

    public static class ConfigData {
        public int configVersion = ConfigMigration.CURRENT_VERSION;
        public Map<String, ModuleState> modules = new HashMap<>();
        public Map<String, WindowState> windows = new HashMap<>();
        public boolean superDuperFastMode = false;
        public boolean dcpBetaAcknowledged = false; // one-time DCP beta warning dismissed
        public int cornerRadius = 4;            // HUD module corner radius in GUI pixels (0 = square)
        public boolean nanoPopups = true;       // draw message popups through NanoVG (sharp at any GUI scale); off = game drawing
        public int messageAlerts = 0;           // how incoming messages show: 0 popup, 1 game chat, 2 both
        public boolean menuBackdrop = true;     // dim behind the in-game menu
        public boolean menuIcons = true;        // show icons on sidebar items
        public boolean menuTransparent = true;  // transparent menu panel background (off = solid opaque)
        // Whether the player picked these two themselves. Until they do, the launcher's theme (MenuTheme) supplies
        // the value. Old configs without the flags count a non-default value as picked (see load()).
        public boolean cornerRadiusSet = false;
        public boolean menuBackdropSet = false;
        public boolean hudBackgrounds = true;   // dark panel behind HUD modules
        public boolean badgeCustom = false;     // use badgeSize/badgeRes instead of the built-in badge
        public int badgeSize = 70;              // badge height as % of the chat line, 40-120 in steps of 5
        public int badgeX = 0;                  // sideways offset in quarter GUI units, -16..16
        public int badgeY = 0;                  // vertical offset in quarter GUI units, -16..16 (positive is down)
        public int badgeGap = 20;               // space after the badge in quarter GUI units, 0..48
        public boolean badgeInChat = true;
        public boolean badgeInTab = true;
        public boolean badgeOnNametags = true;
        public int badgeRes = 1;                // raster resolution: 0 low (0.5x), 1 native, 2 2x, 3 4x
        public boolean zoomHoldToZoom = true;
        public boolean[][] crosshairGrid = new boolean[7][7];
        public int crosshairColor = 0xFFFFFFFF;
        public int crosshairSize = 2;
        // Home/title screen personalization
        public boolean titleLeatherUi = true;   // custom Leather home screen; off = vanilla title
        public boolean titleShowSkin = true;
        public boolean titleShowButtons = true;
        public int titleSkinScale = 100;       // percent, 40..110 in steps of 5
        public int titleCosDx = 0, titleCosDy = 0;       // Leather Cosmetics button offset from default
        public int titleSkinBtnDx = 0, titleSkinBtnDy = 0; // Skin button offset from default
        public boolean titleShowLogo = true, titleShowTitle = true;
        public boolean titleShowSingleplayer = true, titleShowMultiplayer = true, titleShowOptions = true;
        public boolean titleShowAccount = true, titleShowNetwork = true, titleShowQuit = true, titleShowVersion = true;
        public int titleDim = 0;               // background dim percent, 0..80 in steps of 5
        public boolean titleDimSet = false;
        public boolean titleSpin = true;       // idle model turntable spin
        public int titleLogoSize = 64;         // logo size in GUI units, 36..96 in steps of 4
        public Map<String, int[]> titleOffsets = new HashMap<>();
        public Map<String, int[]> titleSizes = new HashMap<>();
        public Map<String, ScreenTheme> screenThemes = new HashMap<>();
    }

    public static boolean isTitleLeatherUi() { return configInstance == null || configInstance.titleLeatherUi; }
    public static void setTitleLeatherUi(boolean v) { if (configInstance != null) { configInstance.titleLeatherUi = v; markDirty(); } }
    public static boolean isTitleShowLogo() { return configInstance == null || configInstance.titleShowLogo; }
    public static void setTitleShowLogo(boolean v) { if (configInstance != null) configInstance.titleShowLogo = v; markDirty(); }
    public static boolean isTitleShowTitle() { return configInstance == null || configInstance.titleShowTitle; }
    public static void setTitleShowTitle(boolean v) { if (configInstance != null) configInstance.titleShowTitle = v; markDirty(); }
    public static boolean isTitleShowSingleplayer() { return configInstance == null || configInstance.titleShowSingleplayer; }
    public static void setTitleShowSingleplayer(boolean v) { if (configInstance != null) configInstance.titleShowSingleplayer = v; markDirty(); }
    public static boolean isTitleShowMultiplayer() { return configInstance == null || configInstance.titleShowMultiplayer; }
    public static void setTitleShowMultiplayer(boolean v) { if (configInstance != null) configInstance.titleShowMultiplayer = v; markDirty(); }
    public static boolean isTitleShowOptions() { return configInstance == null || configInstance.titleShowOptions; }
    public static void setTitleShowOptions(boolean v) { if (configInstance != null) configInstance.titleShowOptions = v; markDirty(); }
    public static boolean isTitleShowAccount() { return configInstance == null || configInstance.titleShowAccount; }
    public static void setTitleShowAccount(boolean v) { if (configInstance != null) configInstance.titleShowAccount = v; markDirty(); }
    public static boolean isTitleShowNetwork() { return configInstance == null || configInstance.titleShowNetwork; }
    public static void setTitleShowNetwork(boolean v) { if (configInstance != null) configInstance.titleShowNetwork = v; markDirty(); }
    public static boolean isTitleShowQuit() { return configInstance == null || configInstance.titleShowQuit; }
    public static void setTitleShowQuit(boolean v) { if (configInstance != null) configInstance.titleShowQuit = v; markDirty(); }
    public static boolean isTitleShowVersion() { return configInstance == null || configInstance.titleShowVersion; }
    public static void setTitleShowVersion(boolean v) { if (configInstance != null) configInstance.titleShowVersion = v; markDirty(); }

    public static boolean isTitleElementVisible(String key) {
        if (key == null) return true;
        switch (key) {
            case "logo": return isTitleShowLogo();
            case "title": return isTitleShowTitle();
            case "singleplayer": return isTitleShowSingleplayer();
            case "multiplayer": return isTitleShowMultiplayer();
            case "options": return isTitleShowOptions();
            case "account": return isTitleShowAccount();
            case "network": return isTitleShowNetwork();
            case "quit": return isTitleShowQuit();
            case "version": return isTitleShowVersion();
            case "skin": return isTitleShowSkin();
            case "buttons": return isTitleShowButtons();
            default: return true;
        }
    }

    public static void toggleTitleElement(String key) {
        if (key == null) return;
        switch (key) {
            case "logo": setTitleShowLogo(!isTitleShowLogo()); break;
            case "title": setTitleShowTitle(!isTitleShowTitle()); break;
            case "singleplayer": setTitleShowSingleplayer(!isTitleShowSingleplayer()); break;
            case "multiplayer": setTitleShowMultiplayer(!isTitleShowMultiplayer()); break;
            case "options": setTitleShowOptions(!isTitleShowOptions()); break;
            case "account": setTitleShowAccount(!isTitleShowAccount()); break;
            case "network": setTitleShowNetwork(!isTitleShowNetwork()); break;
            case "quit": setTitleShowQuit(!isTitleShowQuit()); break;
            case "version": setTitleShowVersion(!isTitleShowVersion()); break;
            case "skin": setTitleShowSkin(!isTitleShowSkin()); break;
            case "buttons": setTitleShowButtons(!isTitleShowButtons()); break;
            default: break;
        }
    }


    public static void hideAllTitleElements() {
        if (configInstance != null) {
            configInstance.titleShowLogo = false; configInstance.titleShowTitle = false;
            configInstance.titleShowSingleplayer = false; configInstance.titleShowMultiplayer = false; configInstance.titleShowOptions = false;
            configInstance.titleShowAccount = false; configInstance.titleShowNetwork = false; configInstance.titleShowQuit = false;
            configInstance.titleShowVersion = false; configInstance.titleShowSkin = false; configInstance.titleShowButtons = false;
        }
        markDirty();
    }

    public static void showAllTitleElements() {
        if (configInstance != null) {
            configInstance.titleShowLogo = true; configInstance.titleShowTitle = true;
            configInstance.titleShowSingleplayer = true; configInstance.titleShowMultiplayer = true; configInstance.titleShowOptions = true;
            configInstance.titleShowAccount = true; configInstance.titleShowNetwork = true; configInstance.titleShowQuit = true;
            configInstance.titleShowVersion = true; configInstance.titleShowSkin = true; configInstance.titleShowButtons = true;
        }
        markDirty();
    }

    public static int getTitleDim() {
        int v = configInstance == null ? 30 : configInstance.titleDim;
        return Math.max(0, Math.min(80, Math.round(v / 5f) * 5));
    }
    public static void adjustTitleDim(int delta) {
        if (configInstance != null) {
            configInstance.titleDim = Math.max(0, Math.min(80, getTitleDim() + delta));
            configInstance.titleDimSet = true;
        }
        markDirty();
    }
    public static boolean isTitleSpin() { return configInstance == null || configInstance.titleSpin; }
    public static void setTitleSpin(boolean v) { if (configInstance != null) configInstance.titleSpin = v; markDirty(); }
    public static int getTitleLogoSize() {
        int v = configInstance == null ? 64 : configInstance.titleLogoSize;
        v = Math.max(36, Math.min(96, v));
        return Math.round(v / 4f) * 4;
    }
    public static void adjustTitleLogoSize(int delta) {
        if (configInstance != null) configInstance.titleLogoSize = Math.max(36, Math.min(96, getTitleLogoSize() + delta));
        markDirty();
    }

    public static int getTitleOffsetDx(String key) {
        if ("cosmetics".equals(key)) return getTitleCosDx();
        if ("skinBtn".equals(key)) return getTitleSkinBtnDx();
        if (configInstance == null || configInstance.titleOffsets == null) return 0;
        int[] o = configInstance.titleOffsets.get(key);
        return o == null || o.length < 2 ? 0 : clampOffset(o[0]);
    }

    public static int getTitleOffsetDy(String key) {
        if ("cosmetics".equals(key)) return getTitleCosDy();
        if ("skinBtn".equals(key)) return getTitleSkinBtnDy();
        if (configInstance == null || configInstance.titleOffsets == null) return 0;
        int[] o = configInstance.titleOffsets.get(key);
        return o == null || o.length < 2 ? 0 : clampOffset(o[1]);
    }

    public static void setTitleOffset(String key, int dx, int dy) {
        if ("cosmetics".equals(key)) { setTitleCosOffset(dx, dy); return; }
        if ("skinBtn".equals(key)) { setTitleSkinBtnOffset(dx, dy); return; }
        if (configInstance != null) {
            if (configInstance.titleOffsets == null) configInstance.titleOffsets = new HashMap<>();
            configInstance.titleOffsets.put(key, new int[]{clampOffset(dx), clampOffset(dy)});
        }
        markDirty();
    }


    public static class ScreenTheme {
        public boolean leatherUi = true; // use the Leather theme on this screen
        public int dim = 0; // background dim percent, 0..80 in steps of 5
        public String background = ""; // optional per-screen background image file path
        public Map<String, Boolean> hidden = new HashMap<>();      // widget index -> hidden
        public Map<String, int[]> offsets = new HashMap<>();       // widget index -> {dx,dy}
        public Map<String, Integer> scales = new HashMap<>();      // widget index -> percent
        public Map<String, int[]> sizes = new HashMap<>();         // widget index -> {w,h} pixel override
    }

    // ---------- Per-vanilla-screen theme profiles ----------
    private static ScreenTheme screenTheme(String id, boolean create) {
        if (configInstance == null) return new ScreenTheme();
        if (configInstance.screenThemes == null) {
            if (!create) return new ScreenTheme();
            configInstance.screenThemes = new HashMap<>();
        }
        ScreenTheme t = configInstance.screenThemes.get(id);
        if (t == null && create) {
            t = new ScreenTheme();
            configInstance.screenThemes.put(id, t);
        }
        return t == null ? new ScreenTheme() : t;
    }

    public static boolean isScreenLeatherUi(String id) {
        return screenTheme(id, false).leatherUi;
    }

    public static void setScreenLeatherUi(String id, boolean on) {
        ScreenTheme t = screenTheme(id, true);
        t.leatherUi = on;
        markDirty();
    }

    public static int getScreenDim(String id) {
        int v = screenTheme(id, false).dim;
        return Math.max(0, Math.min(80, Math.round(v / 5f) * 5));
    }

    public static void adjustScreenDim(String id, int delta) {
        ScreenTheme t = screenTheme(id, true);
        t.dim = Math.max(0, Math.min(80, Math.round((getScreenDim(id) + delta) / 5f) * 5));
        markDirty();
    }

    public static String getScreenBackground(String id) {
        ScreenTheme t = screenTheme(id, false);
        return t.background == null ? "" : t.background;
    }

    public static void setScreenBackground(String id, String path) {
        ScreenTheme t = screenTheme(id, true);
        t.background = path == null ? "" : path.trim();
        markDirty();
    }

    public static boolean isScreenWidgetHidden(String id, int index) {
        Boolean b = screenTheme(id, false).hidden == null ? null : screenTheme(id, false).hidden.get(String.valueOf(index));
        return b != null && b;
    }

    public static void toggleScreenWidgetHidden(String id, int index) {
        ScreenTheme t = screenTheme(id, true);
        if (t.hidden == null) t.hidden = new HashMap<>();
        String k = String.valueOf(index);
        t.hidden.put(k, !(t.hidden.get(k) != null && t.hidden.get(k)));
        markDirty();
    }

    public static void showAllScreenWidgets(String id) {
        ScreenTheme t = screenTheme(id, true);
        if (t.hidden != null) t.hidden.clear();
        markDirty();
    }

    public static int getScreenWidgetDx(String id, int index) {
        int[] o = screenTheme(id, false).offsets == null ? null : screenTheme(id, false).offsets.get(String.valueOf(index));
        return o == null || o.length < 2 ? 0 : clampOffset(o[0]);
    }

    public static int getScreenWidgetDy(String id, int index) {
        int[] o = screenTheme(id, false).offsets == null ? null : screenTheme(id, false).offsets.get(String.valueOf(index));
        return o == null || o.length < 2 ? 0 : clampOffset(o[1]);
    }

    public static void setScreenWidgetOffset(String id, int index, int dx, int dy) {
        ScreenTheme t = screenTheme(id, true);
        if (t.offsets == null) t.offsets = new HashMap<>();
        t.offsets.put(String.valueOf(index), new int[]{clampOffset(dx), clampOffset(dy)});
        markDirty();
    }

    public static int getScreenWidgetScale(String id, int index) {
        Integer s = screenTheme(id, false).scales == null ? null : screenTheme(id, false).scales.get(String.valueOf(index));
        int v = s == null ? 100 : s;
        v = Math.max(50, Math.min(150, v));
        return Math.round(v / 5f) * 5;
    }

    public static void adjustScreenWidgetScale(String id, int index, int delta) {
        ScreenTheme t = screenTheme(id, true);
        if (t.sizes != null) t.sizes.remove(String.valueOf(index));
        if (t.scales == null) t.scales = new HashMap<>();
        int v = Math.max(50, Math.min(150, Math.round((getScreenWidgetScale(id, index) + delta) / 5f) * 5));
        t.scales.put(String.valueOf(index), v);
        markDirty();
    }

    public static int[] getScreenWidgetSize(String id, int index) {
        ScreenTheme t = screenTheme(id, false);
        int[] sz = t.sizes == null ? null : t.sizes.get(String.valueOf(index));
        return sz == null || sz.length < 2 ? null : sz;
    }

    public static void setScreenWidgetSize(String id, int index, int w, int h) {
        ScreenTheme t = screenTheme(id, true);
        if (t.sizes == null) t.sizes = new HashMap<>();
        t.sizes.put(String.valueOf(index), new int[]{Math.max(8, Math.min(1600, w)), Math.max(8, Math.min(1200, h))});
        markDirty();
    }

    public static void clearScreenWidgetSize(String id, int index) {
        ScreenTheme t = screenTheme(id, false);
        if (t.sizes != null) t.sizes.remove(String.valueOf(index));
        markDirty();
    }

    public static void resetScreenTheme(String id) {
        if (configInstance != null && configInstance.screenThemes != null) configInstance.screenThemes.remove(id);
        markDirty();
    }

    public static boolean isTitleShowSkin() {
        return configInstance == null || configInstance.titleShowSkin;
    }

    public static void setTitleShowSkin(boolean v) {
        if (configInstance != null) configInstance.titleShowSkin = v;
        markDirty();
    }

    public static boolean isTitleShowButtons() {
        return configInstance == null || configInstance.titleShowButtons;
    }

    public static void setTitleShowButtons(boolean v) {
        if (configInstance != null) configInstance.titleShowButtons = v;
        markDirty();
    }

    public static int getTitleSkinScale() {
        int v = configInstance == null ? 100 : configInstance.titleSkinScale;
        v = Math.max(40, Math.min(110, v));
        return Math.round(v / 5f) * 5;
    }

    public static void setTitleSkinScale(int v) {
        if (configInstance != null) configInstance.titleSkinScale = Math.max(40, Math.min(110, Math.round(v / 5f) * 5));
        markDirty();
    }

    public static void adjustTitleSkinScale(int delta) {
        setTitleSkinScale(getTitleSkinScale() + delta);
    }

    public static int getTitleCosDx() { return configInstance == null ? 0 : clampOffset(configInstance.titleCosDx); }
    public static int getTitleCosDy() { return configInstance == null ? 0 : clampOffset(configInstance.titleCosDy); }
    public static int getTitleSkinBtnDx() { return configInstance == null ? 0 : clampOffset(configInstance.titleSkinBtnDx); }
    public static int getTitleSkinBtnDy() { return configInstance == null ? 0 : clampOffset(configInstance.titleSkinBtnDy); }

    private static int clampOffset(int v) { return Math.max(-3000, Math.min(3000, v)); }

    public static void setTitleCosOffset(int dx, int dy) {
        if (configInstance != null) { configInstance.titleCosDx = clampOffset(dx); configInstance.titleCosDy = clampOffset(dy); }
        markDirty();
    }

    public static void setTitleSkinBtnOffset(int dx, int dy) {
        if (configInstance != null) { configInstance.titleSkinBtnDx = clampOffset(dx); configInstance.titleSkinBtnDy = clampOffset(dy); }
        markDirty();
    }

    public static int[] getTitleElementSize(String key) {
        if (configInstance == null || configInstance.titleSizes == null || key == null) return null;
        int[] sz = configInstance.titleSizes.get(key);
        return sz == null || sz.length < 2 ? null : new int[]{Math.max(20, sz[0]), Math.max(16, sz[1])};
    }

    public static void setTitleElementSize(String key, int w, int h) {
        if (configInstance != null && key != null) {
            if (configInstance.titleSizes == null) configInstance.titleSizes = new HashMap<>();
            configInstance.titleSizes.put(key, new int[]{Math.max(20, Math.min(500, w)), Math.max(16, Math.min(300, h))});
        }
        markDirty();
    }

    public static void resetTitleLayout() {
        if (configInstance != null) {
            configInstance.titleShowSkin = true;
            configInstance.titleShowButtons = true;
            configInstance.titleSkinScale = 100;
            configInstance.titleCosDx = 0; configInstance.titleCosDy = 0;
            configInstance.titleSkinBtnDx = 0; configInstance.titleSkinBtnDy = 0;
            configInstance.titleShowLogo = true; configInstance.titleShowTitle = true;
            configInstance.titleShowSingleplayer = true; configInstance.titleShowMultiplayer = true; configInstance.titleShowOptions = true;
            configInstance.titleShowAccount = true; configInstance.titleShowNetwork = true; configInstance.titleShowQuit = true;
            configInstance.titleShowVersion = true;
            configInstance.titleDim = 30;
            configInstance.titleSpin = true;
            configInstance.titleLogoSize = 64;
            configInstance.titleOffsets = new HashMap<>();
            configInstance.titleSizes = new HashMap<>();
        }
        markDirty();
    }

public static boolean isSuperDuperFastMode() {
        return configInstance != null && configInstance.superDuperFastMode;
    }

    public static void setSuperDuperFastMode(boolean fast) {
        if (configInstance != null) {
            configInstance.superDuperFastMode = fast;
        }
        markDirty();
    }

    public static boolean isDcpBetaAcknowledged() {
        return configInstance != null && configInstance.dcpBetaAcknowledged;
    }

    public static void setDcpBetaAcknowledged(boolean v) {
        if (configInstance != null) configInstance.dcpBetaAcknowledged = v;
        markDirty();
    }

    public static int getCornerRadius() {
        Integer launcher = com.leatherclient.mod.gui.MenuTheme.launcherHudRadius();
        if (configInstance == null || !configInstance.cornerRadiusSet) {
            if (launcher != null) return launcher;
            if (configInstance == null) return 4;
        }
        return Math.max(0, Math.min(10, configInstance.cornerRadius));
    }

    public static void setCornerRadius(int r) {
        if (configInstance != null) { configInstance.cornerRadius = Math.max(0, Math.min(10, r)); configInstance.cornerRadiusSet = true; }
        markDirty();
    }

    public static boolean getNanoPopups() {
        return configInstance == null || configInstance.nanoPopups;
    }

    public static int getMessageAlerts() {
        return configInstance == null ? 0 : Math.max(0, Math.min(2, configInstance.messageAlerts));
    }

    public static void cycleMessageAlerts() {
        if (configInstance != null) configInstance.messageAlerts = (getMessageAlerts() + 1) % 3;
        markDirty();
    }

    public static boolean isMenuBackdrop() {
        Boolean launcher = com.leatherclient.mod.gui.MenuTheme.launcherBackdrop();
        if ((configInstance == null || !configInstance.menuBackdropSet) && launcher != null) return launcher;
        return configInstance == null || configInstance.menuBackdrop;
    }

    public static void setMenuBackdrop(boolean v) {
        if (configInstance != null) { configInstance.menuBackdrop = v; configInstance.menuBackdropSet = true; }
        markDirty();
    }

    public static boolean isMenuIcons() {
        return configInstance == null || configInstance.menuIcons;
    }

    public static void setMenuIcons(boolean v) {
        if (configInstance != null) configInstance.menuIcons = v;
        markDirty();
    }

    public static boolean isMenuTransparent() {
        return configInstance == null || configInstance.menuTransparent;
    }

    public static void setMenuTransparent(boolean v) {
        if (configInstance != null) configInstance.menuTransparent = v;
        markDirty();
    }

    public static boolean isHudBackgrounds() {
        return configInstance == null || configInstance.hudBackgrounds;
    }

    public static void setHudBackgrounds(boolean v) {
        if (configInstance != null) configInstance.hudBackgrounds = v;
        markDirty();
    }

    public static boolean isBadgeCustom() {
        return configInstance != null && configInstance.badgeCustom;
    }

    public static void setBadgeCustom(boolean v) {
        if (configInstance != null) configInstance.badgeCustom = v;
        markDirty();
    }

    public static int getBadgeSize() {
        if (configInstance == null) return 70;
        int v = Math.max(40, Math.min(120, configInstance.badgeSize));
        return v - v % 5;
    }

    public static void setBadgeSize(int pct) {
        if (configInstance != null) configInstance.badgeSize = Math.max(40, Math.min(120, pct));
        markDirty();
    }

    public static int getBadgeX() {
        return configInstance == null ? 0 : Math.max(-16, Math.min(16, configInstance.badgeX));
    }

    public static void setBadgeX(int quarters) {
        if (configInstance != null) configInstance.badgeX = Math.max(-16, Math.min(16, quarters));
        markDirty();
    }

    public static int getBadgeY() {
        return configInstance == null ? 0 : Math.max(-16, Math.min(16, configInstance.badgeY));
    }

    public static void setBadgeY(int quarters) {
        if (configInstance != null) configInstance.badgeY = Math.max(-16, Math.min(16, quarters));
        markDirty();
    }

    public static int getBadgeGap() {
        return configInstance == null ? 20 : Math.max(0, Math.min(48, configInstance.badgeGap));
    }

    public static void setBadgeGap(int quarters) {
        if (configInstance != null) configInstance.badgeGap = Math.max(0, Math.min(48, quarters));
        markDirty();
    }

    public static boolean isBadgeInChat() {
        return configInstance == null || configInstance.badgeInChat;
    }

    public static void setBadgeInChat(boolean v) {
        if (configInstance != null) configInstance.badgeInChat = v;
        markDirty();
    }

    public static boolean isBadgeInTab() {
        return configInstance == null || configInstance.badgeInTab;
    }

    public static void setBadgeInTab(boolean v) {
        if (configInstance != null) configInstance.badgeInTab = v;
        markDirty();
    }

    public static boolean isBadgeOnNametags() {
        return configInstance == null || configInstance.badgeOnNametags;
    }

    public static void setBadgeOnNametags(boolean v) {
        if (configInstance != null) configInstance.badgeOnNametags = v;
        markDirty();
    }

    // Everything the editor changes, back to the built-in look. Leaves the custom toggle itself alone.
    public static void resetBadge() {
        if (configInstance != null) {
            configInstance.badgeSize = 70;
            configInstance.badgeRes = 1;
            configInstance.badgeX = 0;
            configInstance.badgeY = 0;
            configInstance.badgeGap = 20;
            configInstance.badgeInChat = true;
            configInstance.badgeInTab = true;
            configInstance.badgeOnNametags = true;
        }
        markDirty();
    }

    public static int getBadgeRes() {
        return configInstance == null ? 1 : Math.max(0, Math.min(3, configInstance.badgeRes));
    }

    public static void cycleBadgeRes() {
        if (configInstance != null) configInstance.badgeRes = (getBadgeRes() + 1) % 4;
        markDirty();
    }

    private static ConfigData configInstance = new ConfigData();

    static {
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(LeatherConfig::saveNow, "LeatherConfig-ShutdownHook"));
        } catch (Throwable ignored) {}
    }

    // Defaults get saved over the file on the next change, so keep what couldn't be read.
    private static void backUpUnreadableConfig() {
        try {
            java.nio.file.Files.copy(CONFIG_FILE.toPath(), new File(CONFIG_FILE.getPath() + ".unreadable").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable ignored) {}
    }

    public static void load() {
        if (!CONFIG_FILE.exists()) return;

        loading = true;
        try (FileReader reader = new FileReader(CONFIG_FILE)) {
            com.google.gson.JsonObject raw = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            ConfigMigration.upgrade(raw);
            ConfigData config = GSON.fromJson(raw, ConfigData.class);
            
            if (config != null) {
                if (config.modules == null) config.modules = new HashMap<>();
                if (config.windows == null) config.windows = new HashMap<>();
                if (config.titleOffsets == null) config.titleOffsets = new HashMap<>();
                if (config.titleSizes == null) config.titleSizes = new HashMap<>();
                if (!config.titleDimSet && config.titleDim == 30) config.titleDim = 0;
                if (config.screenThemes == null) config.screenThemes = new HashMap<>();
                if (!ConfigMigration.isCrosshairGrid(config.crosshairGrid)) config.crosshairGrid = null; // keep the module's default
                // Saved before the "picked by the player" flags existed: a non-default value can only have come from them.
                if (!raw.has("cornerRadiusSet")) config.cornerRadiusSet = config.cornerRadius != 4;
                if (!raw.has("menuBackdropSet")) config.menuBackdropSet = !config.menuBackdrop;
                configInstance = config;
                for (HudModule module : HudManager.getModules()) {
                    ModuleState state = config.modules.get(module.getName());
                    if (state != null) {
                        module.setPlacement(state.anchor, state.x, state.y, state.scale);
                        module.setEnabled(state.enabled);
                        module.setKeybind(state.keybind);
                    }
                }
                
                com.leatherclient.mod.hud.modules.CrosshairModule crosshair = HudManager.getModule(com.leatherclient.mod.hud.modules.CrosshairModule.class);
                if (crosshair != null) {
                    if (config.crosshairGrid != null) crosshair.grid = config.crosshairGrid;
                    crosshair.color = config.crosshairColor;
                    crosshair.size = config.crosshairSize;
                }

                com.leatherclient.mod.hud.modules.ZoomModule zoom = HudManager.getModule(com.leatherclient.mod.hud.modules.ZoomModule.class);
                if (zoom != null) {
                    zoom.holdToZoom = config.zoomHoldToZoom;
                }
            }
            LeatherCompanionClient.LOGGER.info("Loaded Leather config from " + CONFIG_FILE.getAbsolutePath());
        } catch (Throwable e) {
            LeatherCompanionClient.LOGGER.error("Failed to load Leather config", e);
            backUpUnreadableConfig();
        } finally {
            loading = false;
        }
    }

    // Save-on-change: anything that changes a setting calls markDirty(); the next tick after things have been quiet
    // for a moment serialises the config and a background thread writes it. When nothing changes, the per-tick cost
    // is one boolean check. The debounce keeps a drag in the HUD editor from writing on every mouse move.
    private static final long DEBOUNCE_MS = 250;
    private static volatile boolean dirty = false;
    private static volatile long dirtyAt = 0;
    private static boolean loading = false;
    private static String lastWritten = null; // last JSON handed to the writer, so unchanged state isn't rewritten
    private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LeatherConfig-Writer");
        t.setDaemon(true);
        return t;
    });

    public static void markDirty() {
        if (loading) return;
        dirtyAt = System.currentTimeMillis();
        dirty = true;
    }

    // Called every client tick.
    public static void autosaveTick() {
        if (!dirty || System.currentTimeMillis() - dirtyAt < DEBOUNCE_MS) return;
        dirty = false;
        save();
    }

    // Snapshot now, write in the background (used everywhere during play).
    public static void save() {
        String json = snapshot();
        if (json != null) WRITER.execute(() -> write(json));
    }

    // Snapshot and write on this thread (shutdown hook: the background writer may not get to run).
    public static void saveNow() {
        String json = snapshot();
        if (json != null) write(json);
    }

    private static synchronized String snapshot() {
        try {
            for (HudModule module : HudManager.getModules()) {
                configInstance.modules.put(module.getName(), new ModuleState(module.getOffsetX(), module.getOffsetY(), module.isEnabled(), module.getKeybind(), module.getAnchor(), module.getScalePercent()));
            }

            com.leatherclient.mod.hud.modules.CrosshairModule crosshair = HudManager.getModule(com.leatherclient.mod.hud.modules.CrosshairModule.class);
            if (crosshair != null) {
                configInstance.crosshairGrid = crosshair.grid;
                configInstance.crosshairColor = crosshair.color;
                configInstance.crosshairSize = crosshair.size;
            }

            com.leatherclient.mod.hud.modules.ZoomModule zoom = HudManager.getModule(com.leatherclient.mod.hud.modules.ZoomModule.class);
            if (zoom != null) {
                configInstance.zoomHoldToZoom = zoom.holdToZoom;
            }

            String json = GSON.toJson(configInstance);
            if (json.equals(lastWritten) && CONFIG_FILE.exists()) return null; // nothing changed
            lastWritten = json;
            return json;
        } catch (Throwable e) {
            LeatherCompanionClient.LOGGER.error("Failed to snapshot Leather HUD config", e);
            return null;
        }
    }

    // Temp file, flushed to disk, then swapped in - a kill mid-write can't leave a half-written config.
    private static synchronized void write(String json) {
        try {
            if (CONFIG_FILE.getParentFile() != null && !CONFIG_FILE.getParentFile().exists()) {
                CONFIG_FILE.getParentFile().mkdirs();
            }
            File tempFile = new File(CONFIG_FILE.getPath() + "." + Long.toUnsignedString(System.nanoTime()) + ".tmp");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(tempFile)) {
                out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            try {
                Files.move(tempFile.toPath(), CONFIG_FILE.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile.toPath(), CONFIG_FILE.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable e) {
            LeatherCompanionClient.LOGGER.error("Failed to save Leather HUD config", e);
        }
    }
}
