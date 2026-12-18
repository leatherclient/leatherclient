package com.leatherclient.mod.gui;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.hud.modules.CrosshairModule;
import com.leatherclient.mod.hud.modules.LoadoutModule;
import com.leatherclient.mod.hud.modules.ZoomModule;
import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LeatherMenuScreen extends com.leatherclient.bridge.MenuScreenCompat {

    // Sidebar nav tabs (replaces the old top-tab Mods/Socials pair - matches the new mockups).
    // Position changer isn't a tab id; clicking it just flips isEditingHud like before.
    private static final int TAB_MODS = 0;
    private static final int TAB_SOCIAL = 1;
    private static final int TAB_SCREENSHOTS = 2;
    private static final int TAB_PROFILE = 3;
    private static final int TAB_PARTIES = 4;
    private static final int TAB_PRIVACY = 5;
    private static final int TAB_DCP = 7;      // DogeGage Chat (beta placeholder)
    private static final int TAB_SETTINGS = 6; // opened by the profile-card / Social gear, not a nav item

    private static final int SIDEBAR_W = 150;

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
    private boolean listeningForLoadKey = false;

    private boolean isEditingHud = false;
    private boolean isEditingBadge = false;
    private static final int[] CROSSHAIR_COLORS = {0xFFFFFFFF, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00, 0xFFFF00FF, 0xFF00FFFF, 0xFF000000};
    private final BadgeEditor badgeEditor = new BadgeEditor();
    private HudModule draggingHudModule = null;
    private int hudDragOffsetX = 0;
    private int hudDragOffsetY = 0;

    private boolean wasMouseDown = false;
    private boolean wasRightMouseDown = false;

    private double scrollAmount = 0;
    private static final Map<String, Integer> TEXT_WIDTH_CACHE = new HashMap<>();

    private String modSearchQuery = "";
    private static final int MOD_SEARCH_MAX_LENGTH = 40;

    public LeatherMenuScreen() {
        super("Leather Client");
    }

    // Lets chat-notification clicks (e.g. "Reply") jump straight to a tab instead of Mods.
    public LeatherMenuScreen(int initialTab) {
        this();
        this.activeTab = initialTab;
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
        if (activeTab == TAB_DCP && dcpChatActive() && dcpPage.scrolled(mouseX / uiScale, mouseY / uiScale, verticalAmount)) return true;
        if (activeTab == TAB_MODS && customizingModule == null && !isEditingHud) {
            scrollAmount -= verticalAmount * 20;
            clampScroll();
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
        int contentH = maxRows * (36 + 8);
        int viewportH = panelH - 85;
        int maxScroll = Math.max(0, contentH - viewportH + 10);
        if (scrollAmount < 0) scrollAmount = 0;
        if (scrollAmount > maxScroll) scrollAmount = maxScroll;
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
        uiScale = isEditingHud ? 1f : fitScale(); // the HUD editor works in real screen units, so it never scales
        int mouseX = Math.round(rawMouseX / uiScale), mouseY = Math.round(rawMouseY / uiScale); // virtual units from here on
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        lastDelta = delta;

        HudManager.suppressLive = isEditingHud;
        if (isEditingHud) renderEditorPreviews(context);
        if (isEditingBadge) badgeEditor.renderGame(context, uiScale, vw(), vh());

        boolean isMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        boolean isRightMouseDown = com.leatherclient.bridge.InputCompat.isMouseDown(1);

        if (isMouseDown && !wasMouseDown) {
            handleMouseClick(mouseX, mouseY, 0);
        } else if (isRightMouseDown && !wasRightMouseDown) {
            handleMouseClick(mouseX, mouseY, 1);
        } else if (!isMouseDown && wasMouseDown) {
            handleMouseRelease(mouseX, mouseY, 0);
        } else if (isMouseDown && wasMouseDown) {
            handleMouseDrag(mouseX, mouseY, 0);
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
        UiRender.saveScaled(uiScale);
        try {
            renderBody(lastMouseX, lastMouseY, lastDelta);
        } finally {
            UiRender.restoreScale();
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
        UiRender.roundedRect(panelX, panelY, panelW, panelH, 10, 0xF20B0B0D);

        int[] content = getContentBounds();
        int contentX = content[0], contentY = content[1], contentW = content[2], contentH = content[3];

        renderSidebar(mouseX, mouseY, panelX, panelY, panelH);

        // Divider between sidebar and content
        UiRender.fill(contentX, panelY + 10, 1, panelH - 20, 0xFF222226);

        int headerH = 40;

        if (activeTab == TAB_SOCIAL) {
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
            renderProfile(contentX + 16, contentY + 12, contentW - 32, contentH - 20);
        } else if (activeTab == TAB_SCREENSHOTS) {
            UiRender.text("Screenshots", contentX + 16, contentY + 16, 0xFFFFFFFF, 13f);
            UiRender.text("Coming soon.", contentX + 16, contentY + headerH, 0xFF888888);
        } else if (customizingModule != null) {
            int settingsY1 = contentY + headerH + 4;
            int settingsY2 = contentY + contentH - 8;

            UiRender.scissor(contentX + 8, settingsY1, contentW - 16, settingsY2 - settingsY1);
            renderModuleSettingsTab(mouseX, mouseY, contentX, contentY, contentW, contentH);
            UiRender.clearScissor();
        } else {
            UiRender.text("Mods", contentX + 16, contentY + 14, 0xFFFFFFFF);

            int searchY = contentY + headerH + 6;
            int searchH = 20;
            renderModSearchBox(mouseX, mouseY, contentX + 16, searchY, contentW - 32, searchH);

            int viewportY1 = searchY + searchH + 6;
            int viewportY2 = contentY + contentH - 8;

            UiRender.scissor(contentX + 8, viewportY1, contentW - 16, viewportY2 - viewportY1);
            renderModsGrid(mouseX, mouseY, contentX, contentY, contentW, contentH, viewportY1, viewportY2);
            UiRender.clearScissor();
        }
    }

    private boolean isNetworkTab(int tab) {
        return tab == TAB_SOCIAL || tab == TAB_PROFILE || tab == TAB_PARTIES || tab == TAB_PRIVACY;
    }

    // Clean settings screen (opened by the gear). Each row toggles a real client setting; the whole
    // row is the hitbox, and settingsHits index maps to the setting handled in handleMouseClick.
    private void renderSettings(int x, int y, int w, int h, int mouseX, int mouseY) {
        settingsHits.clear();
        UiRender.text("Settings", x, y + 2, 0xFFFFFFFF, 13f);
        int ry = y + 28;
        ry = settingRow(x, ry, w, "Performance mode", "Disables shadows and extras for max FPS.", LeatherConfig.isSuperDuperFastMode(), mouseX, mouseY);
        ry = settingRow(x, ry, w, "Menu backdrop", "Dim the game behind this menu.", LeatherConfig.isMenuBackdrop(), mouseX, mouseY);
        ry = settingRow(x, ry, w, "HUD backgrounds", "Dark panel behind your HUD modules.", LeatherConfig.isHudBackgrounds(), mouseX, mouseY);
        String[] modes = {"Popup", "Chat", "Both"};
        ry = drawCycleRow(settingsHits, x, ry, w, "Message alerts", "How new DogeGage and Leather messages show up.", modes[LeatherConfig.getMessageAlerts()], mouseX, mouseY);
        ry = drawStepperRow(settingsHits, x, ry, w, "HUD corner radius", "Roundness of mod boxes. 0 is square.", LeatherConfig.getCornerRadius(), mouseX, mouseY);
        ry = settingRow(x, ry, w, "Custom badge", "Change how your badges look in chat, tab and nametags.", LeatherConfig.isBadgeCustom(), mouseX, mouseY);
        if (LeatherConfig.isBadgeCustom()) drawCycleRow(settingsHits, x, ry, w, "Badge editor", "Move it, resize it and see it live.", "Open", mouseX, mouseY);
    }

    // [-] value [+] row; adds two hitboxes (minus, then plus) after the previous rows' hits. Shows a live sample of the radius.
    private int drawStepperRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, int value, int mouseX, int mouseY) {
        int rh = 40;
        UiRender.roundedRect(x, y, w, rh, 7, 0xFF141418);
        UiRender.text(label, x + 12, y + 8, 0xFFFFFFFF);
        UiRender.text(desc, x + 12, y + 22, 0xFF8A8A90, 7.5f);
        int bs = 20, plusX = x + w - bs - 12, valW = 28, valX = plusX - valW, minusX = valX - bs, by = y + (rh - bs) / 2;
        boolean mh = mouseX >= minusX && mouseX <= minusX + bs && mouseY >= by && mouseY <= by + bs;
        boolean ph = mouseX >= plusX && mouseX <= plusX + bs && mouseY >= by && mouseY <= by + bs;
        UiRender.roundedRect(minusX, by, bs, bs, 5, mh ? 0xFF3A3A42 : 0xFF26262C);
        UiRender.textCentered("-", minusX + bs / 2f, by + bs / 2f, 0xFFFFFFFF, 11f);
        UiRender.textCentered(String.valueOf(value), valX + valW / 2f, by + bs / 2f, 0xFFFFFFFF, 9f);
        UiRender.roundedRect(plusX, by, bs, bs, 5, ph ? 0xFF3A3A42 : 0xFF26262C);
        UiRender.textCentered("+", plusX + bs / 2f, by + bs / 2f, 0xFFFFFFFF, 11f);
        int sw = 44, sh = 22, sx = minusX - sw - 14, sy = y + (rh - sh) / 2; // live sample: a mod-style box at the chosen radius
        UiRender.roundedRect(sx, sy, sw, sh, Math.min(value, sh / 2f), 0x88000000);
        UiRender.roundedRect(sx, sy, sw, sh, Math.min(value, sh / 2f), 0x33FFFFFF);
        hits.add(new int[]{minusX, by, bs, bs});
        hits.add(new int[]{plusX, by, bs, bs});
        return y + rh + 8;
    }

    // A row whose button cycles through a few values (click anywhere on the row).
    private int drawCycleRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, String value, int mouseX, int mouseY) {
        int rh = 40;
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + rh;
        UiRender.roundedRect(x, y, w, rh, 7, hover ? 0xFF1A1A1F : 0xFF141418);
        UiRender.text(label, x + 12, y + 8, 0xFFFFFFFF);
        UiRender.text(desc, x + 12, y + 22, 0xFF8A8A90, 7.5f);
        int pw = Math.max(46, UiRender.width(value, 8.5f) + 20), ph = 18, px = x + w - pw - 12, py = y + (rh - ph) / 2;
        UiRender.roundedRect(px, py, pw, ph, ph / 2f, 0xFFF97316);
        UiRender.textCentered(value, px + pw / 2f, py + ph / 2f, 0xFF1A1206, 8.5f);
        hits.add(new int[]{x, y, w, rh});
        return y + rh + 8;
    }

    private int settingRow(int x, int y, int w, String label, String desc, boolean on, int mouseX, int mouseY) {
        return drawToggleRow(settingsHits, x, y, w, label, desc, on, mouseX, mouseY);
    }

    private int drawToggleRow(java.util.List<int[]> hits, int x, int y, int w, String label, String desc, boolean on, int mouseX, int mouseY) {
        int rh = 40;
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + rh;
        UiRender.roundedRect(x, y, w, rh, 7, hover ? 0xFF1A1A1F : 0xFF141418);
        UiRender.text(label, x + 12, y + 8, 0xFFFFFFFF);
        UiRender.text(desc, x + 12, y + 22, 0xFF8A8A90, 7.5f);
        int tw = 34, th = 16, tx = x + w - tw - 12, ty = y + (rh - th) / 2;
        UiRender.roundedRect(tx, ty, tw, th, th / 2f, on ? 0xFFF97316 : 0xFF3A3A42);
        int knob = th - 4;
        int kx = on ? tx + tw - knob - 2 : tx + 2;
        UiRender.roundedRect(kx, ty + 2, knob, knob, knob / 2f, 0xFFFFFFFF);
        hits.add(new int[]{x, y, w, rh});
        return y + rh + 8;
    }

    // Privacy / Parties / Profile (real Leather Network data)
    private void renderPrivacy(int x, int y, int w, int h, int mouseX, int mouseY) {
        privacyHits.clear();
        UiRender.text("Privacy settings", x, y + 2, 0xFFFFFFFF, 13f);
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
        UiRender.text("Parties", x, y + 2, 0xFFFFFFFF, 13f);
        UiRender.text(inParty ? party.members.size() + " members" : "You're not in a party", x, y + 20, 0xFF9A9AA0, 7.5f);

        int composerH = 22;
        int listY1 = y + 36;
        int listY2 = y + h - composerH - 10;

        if (inParty) {
            UiRender.scissor(x, listY1, w, listY2 - listY1);
            int ry = listY1;
            for (com.leatherclient.mod.network.LeatherNetworkClient.PartyMemberData m : party.members) {
                int rh = 32;
                UiRender.roundedRect(x, ry, w, rh, 6, 0xFF141418);
                int av = 24;
                UiRender.roundedRect(x + 4, ry + 4, av, av, av / 2, 0xFF3A3A42);
                String letter = (m.mcName != null && !m.mcName.isEmpty()) ? m.mcName.substring(0, 1).toUpperCase() : "?";
                UiRender.text(letter, x + 4 + (av - UiRender.width(letter)) / 2, ry + 12, 0xFFFFFFFF);
                UiRender.text(m.mcName, x + 36, ry + 7, 0xFFFFFFFF);
                boolean leader = party.leaderName != null && party.leaderName.equals(m.mcName);
                UiRender.text((leader ? "Leader" : "Member") + " · " + (m.online ? "Online" : "Offline"),
                        x + 36, ry + 19, m.online ? 0xFF22C55E : 0xFF66666C, 7.5f);
                ry += rh + 4;
            }
            UiRender.clearScissor();
        }

        // Footer: invite input + Invite button, and Leave party (if in one)
        partyInviteH = composerH; partyInviteY = y + h - composerH - 6;
        partyInviteBtnW = 52; partyLeaveW = inParty ? 72 : 0;
        int rightEnd = x + w;
        partyLeaveX = rightEnd - partyLeaveW;
        partyLeaveY = partyInviteY; partyLeaveH = composerH;
        partyInviteBtnX = (inParty ? partyLeaveX - 6 : rightEnd) - partyInviteBtnW;
        partyInviteX = x; partyInviteW = partyInviteBtnX - 6 - x;
        UiRender.roundedRect(partyInviteX, partyInviteY, partyInviteW, partyInviteH, 6, 0xFF0F0F12);
        if (partyInviteFocused || !partyInviteBuffer.isEmpty())
            UiRender.text(partyInviteBuffer + (partyInviteFocused ? "_" : ""), partyInviteX + 8, partyInviteY + 7, 0xFFFFFFFF);
        else
            UiRender.text("Invite player by name", partyInviteX + 8, partyInviteY + 7, 0xFF66666C);
        boolean invHover = mouseX >= partyInviteBtnX && mouseX <= partyInviteBtnX + partyInviteBtnW && mouseY >= partyInviteY && mouseY <= partyInviteY + partyInviteH;
        UiRender.roundedRect(partyInviteBtnX, partyInviteY, partyInviteBtnW, partyInviteH, 6, invHover ? 0xFFFB8A3E : 0xFFF97316);
        UiRender.text("Invite", partyInviteBtnX + (partyInviteBtnW - UiRender.width("Invite")) / 2, partyInviteY + 7, 0xFF1A1206);
        if (inParty) {
            boolean lvHover = mouseX >= partyLeaveX && mouseX <= partyLeaveX + partyLeaveW && mouseY >= partyLeaveY && mouseY <= partyLeaveY + partyLeaveH;
            UiRender.roundedRect(partyLeaveX, partyLeaveY, partyLeaveW, partyLeaveH, 6, lvHover ? 0xFF3A2020 : 0xFF221414);
            UiRender.text("Leave", partyLeaveX + (partyLeaveW - UiRender.width("Leave")) / 2, partyLeaveY + 7, 0xFFEF4444);
        }
    }

    private void renderProfile(int x, int y, int w, int h) {
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData p = profile();
        UiRender.text("Profile", x, y + 2, 0xFFFFFFFF, 13f);
        if (p == null) { UiRender.text("Loading profile…", x, y + 28, 0xFF888890); return; }
        int cardY = y + 28;
        UiRender.roundedRect(x, cardY, w, 70, 8, 0xFF141418);
        int av = 48, avX = x + 14, avY = cardY + 11;
        UiRender.roundedRect(avX, avY, av, av, av / 2, 0xFF3A3A42);
        String letter = (p.name != null && !p.name.isEmpty()) ? p.name.substring(0, 1).toUpperCase() : "?";
        UiRender.text(letter, avX + (av - UiRender.width(letter, 20f)) / 2, avY + 13, 0xFFFFFFFF, 20f);
        UiRender.text(p.name != null ? p.name : "", x + 74, cardY + 16, 0xFFFFFFFF, 12f);
        String sub = (p.rank != null ? p.rank : "Player") + (p.role != null && !p.role.isEmpty() ? " · " + p.role : "");
        UiRender.text(sub, x + 74, cardY + 36, 0xFFF97316);
        if (p.discordPublic && p.discordUsername != null && !p.discordUsername.isEmpty())
            UiRender.text("Discord: " + p.discordUsername, x + 74, cardY + 50, 0xFF9A9AA0, 7.5f);
    }

    // DogeGage Chat tab. Only the one-time beta warning exists so far; nothing else is wired up.
    private void renderDcp(int x, int y, int w, int h, int mouseX, int mouseY) {
        UiRender.text("DCP", x, y + 2, 0xFFFFFFFF, 13f);
        UiRender.text("DogeGage Chat", x, y + 20, 0xFF9A9AA0, 7.5f);

        if (LeatherConfig.isDcpBetaAcknowledged()) {
            if (com.leatherclient.mod.dcp.DcpLink.state() == com.leatherclient.mod.dcp.DcpLink.State.LINKED) {
                dcpPage.render(x, y + 40, w, h - 40, mouseX, mouseY);
                return;
            }
            renderDcpLink(x, y + 40, Math.min(360, w), mouseX, mouseY);
            return;
        }

        int cw = Math.min(320, w), ch = 132, cx = x + (w - cw) / 2, cy = y + Math.max(40, (h - ch) / 2 - 20);
        UiRender.roundedRect(cx, cy, cw, ch, 8, 0xFF141418);
        UiRender.roundedRect(cx, cy, 3, ch, 2, 0xFFF59E0B);
        UiRender.text("DCP is in beta", cx + 16, cy + 14, 0xFFFFFFFF, 11f);
        String[] lines = {
            "This feature is in beta. Some things may not work",
            "as expected, and there may be security issues.",
            "Don't rely on it for anything sensitive."
        };
        for (int i = 0; i < lines.length; i++) UiRender.text(lines[i], cx + 16, cy + 36 + i * 13, 0xFFB4B4BA, 8f);

        dcpAckW = 120; dcpAckH = 24; dcpAckX = cx + 16; dcpAckY = cy + ch - dcpAckH - 14;
        boolean hover = mouseX >= dcpAckX && mouseX <= dcpAckX + dcpAckW && mouseY >= dcpAckY && mouseY <= dcpAckY + dcpAckH;
        UiRender.roundedRect(dcpAckX, dcpAckY, dcpAckW, dcpAckH, 6, hover ? 0xFFFB8A3E : 0xFFF97316);
        UiRender.textCentered("I understand", dcpAckX + dcpAckW / 2f, dcpAckY + dcpAckH / 2f, 0xFF1A1206, 8.5f);
    }

    private boolean dcpChatActive() {
        return LeatherConfig.isDcpBetaAcknowledged() && com.leatherclient.mod.dcp.DcpLink.state() == com.leatherclient.mod.dcp.DcpLink.State.LINKED;
    }

    // Link card: shows the DogeGage Chat link state with one action button. Linking only; no chat yet.
    private void renderDcpLink(int x, int y, int w, int mouseX, int mouseY) {
        com.leatherclient.mod.dcp.DcpLink.State st = com.leatherclient.mod.dcp.DcpLink.state();
        com.leatherclient.mod.dcp.DcpLink.verifyAsync();
        String title, body, button = null;
        int bodyColor = 0xFFB4B4BA;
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
            case FAILED: title = "Link failed"; body = com.leatherclient.mod.dcp.DcpLink.message(); bodyColor = 0xFFEF4444; button = "Try again"; break;
            default: title = "Link DogeGage Chat"; body = "Connect your DogeGage Chat account. Your browser will open to approve it."; button = "Link account";
        }
        int ch = 96;
        UiRender.roundedRect(x, y, w, ch, 8, 0xFF141418);
        UiRender.text(title, x + 14, y + 12, 0xFFFFFFFF, 10f);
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
            UiRender.text("Revoke devices anytime at chat.dogegage.com/linkmc", x + 14, y + 66, 0xFF66666C, 7f);
        dcpBtnW = 0; dcpBtnH = 0;
        if (button != null) {
            dcpBtnW = 110; dcpBtnH = 22; dcpBtnX = x + 14; dcpBtnY = y + ch - dcpBtnH - 10;
            boolean hover = mouseX >= dcpBtnX && mouseX <= dcpBtnX + dcpBtnW && mouseY >= dcpBtnY && mouseY <= dcpBtnY + dcpBtnH;
            boolean secondary = st == com.leatherclient.mod.dcp.DcpLink.State.LINKED || st == com.leatherclient.mod.dcp.DcpLink.State.WAITING;
            UiRender.roundedRect(dcpBtnX, dcpBtnY, dcpBtnW, dcpBtnH, 6, secondary ? (hover ? 0xFF3A3A42 : 0xFF26262C) : (hover ? 0xFFFB8A3E : 0xFFF97316));
            UiRender.textCentered(button, dcpBtnX + dcpBtnW / 2f, dcpBtnY + dcpBtnH / 2f, secondary ? 0xFFFFFFFF : 0xFF1A1206, 8.5f);
        }
    }

    private com.leatherclient.mod.network.LeatherNetworkClient.ProfileData profile() {
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        return net != null ? net.getProfile() : null;
    }

    private String tabLabel(int tab) {
        switch (tab) {
            case TAB_SCREENSHOTS: return "Screenshots";
            case TAB_PROFILE: return "Profile";
            case TAB_PARTIES: return "Parties";
            case TAB_PRIVACY: return "Privacy settings";
            default: return "";
        }
    }

    private void renderSidebar(int mouseX, int mouseY, int panelX, int panelY, int panelH) {
        UiRender.text("Leather Client", panelX + 14, panelY + 14, 0xFFFFFFFF);

        // Compact network status dot, next to the title.
        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        boolean connected = net != null && net.isConnected();
        int dotColor = connected ? 0xFF22C55E : 0xFFEF4444;
        int titleW = getCachedWidth("Leather Client");
        int dotX = panelX + 14 + titleW + 8;
        int dotY = panelY + 15;
        UiRender.roundedRect(dotX, dotY, 6, 6, 3, dotColor);
        boolean hoverDot = mouseX >= dotX - 4 && mouseX <= dotX + 10 && mouseY >= dotY - 4 && mouseY <= dotY + 10;
        if (hoverDot) {
            String tooltip = connected ? "Network Online" : "Network Offline";
            UiRender.text(tooltip, dotX, dotY + 10, 0xFFCCCCCC);
        }

        // "Edit hub" group is always usable. "Leather Network" group (Profile/Social/Parties/
        // Privacy) is gated on an actual network connection - dimmed and unclickable when offline.
        int y = panelY + 44;
        y = renderSidebarSection(panelX, y, "Edit hub", true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Position changer", -1, true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Mods", TAB_MODS, true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Screenshots", TAB_SCREENSHOTS, true);

        y += 10;
        y = renderSidebarSection(panelX, y, "Leather Network", connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Profile", TAB_PROFILE, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Social", TAB_SOCIAL, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Parties", TAB_PARTIES, connected);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "Privacy settings", TAB_PRIVACY, connected);

        y += 10;
        y = renderSidebarSection(panelX, y, "DogeGage", true);
        y = renderSidebarItem(mouseX, mouseY, panelX, y, "DCP", TAB_DCP, true);

        renderProfileCard(mouseX, mouseY, panelX, panelY, panelH);
    }

    // Bottom-of-sidebar profile card (avatar + username + version + settings gear), per the mockup.
    private void renderProfileCard(int mouseX, int mouseY, int panelX, int panelY, int panelH) {
        int cardX = panelX + 8;
        int cardW = SIDEBAR_W - 16;
        int cardH = 36;
        int cardY = panelY + panelH - cardH - 8;
        UiRender.roundedRect(cardX, cardY, cardW, cardH, 7, 0xFF161619);

        // avatar (letter circle)
        String user = com.leatherclient.mod.network.LeatherNetworkClient.getLocalPlayerUsername();
        if (user == null || user.isEmpty()) user = "Player";
        int av = 24, avX = cardX + 6, avY = cardY + 6;
        int skinImg = UiRender.skin(user);
        if (skinImg >= 0) {
            UiRender.image(skinImg, avX, avY, av, av, 5);
        } else {
            UiRender.roundedRect(avX, avY, av, av, 5, 0xFF3A3A42);
            String letter = user.substring(0, 1).toUpperCase();
            UiRender.textCentered(letter, avX + av / 2f, avY + av / 2f, 0xFFFFFFFF, UiRender.TEXT);
        }

        UiRender.text(user, cardX + 38, cardY + 7, 0xFFFFFFFF);
        UiRender.text("Minecraft", cardX + 38, cardY + 20, 0xFF888890, 7.5f);

        // settings gear
        profileGearS = 20;
        profileGearX = cardX + cardW - profileGearS - 6;
        profileGearY = cardY + (cardH - profileGearS) / 2;
        boolean gHover = mouseX >= profileGearX && mouseX <= profileGearX + profileGearS
                && mouseY >= profileGearY && mouseY <= profileGearY + profileGearS;
        UiRender.roundedRect(profileGearX, profileGearY, profileGearS, profileGearS, 5, gHover ? 0xFF2A2A30 : 0xFF1E1E22);
        UiRender.text("⚙", profileGearX + 5, profileGearY + 5, gHover ? 0xFFFFFFFF : 0xFFAAAAAA);
    }

    private int renderSidebarSection(int panelX, int y, String label, boolean enabled) {
        UiRender.text(label, panelX + 14, y, enabled ? 0xFF666666 : 0xFF3A3A3A);
        return y + 16;
    }

    // tabId == -1 is the Position Changer row, which isn't a tab - it just flips isEditingHud.
    // enabled == false renders the row dimmed with no hover/active state (offline network gating).
    private int renderSidebarItem(int mouseX, int mouseY, int panelX, int y, String label, int tabId, boolean enabled) {
        int itemX = panelX + 8;
        int itemW = SIDEBAR_W - 16;
        int itemH = 20;
        boolean active = enabled && tabId != -1 && activeTab == tabId && customizingModule == null;
        boolean hover = enabled && mouseX >= itemX && mouseX <= itemX + itemW && mouseY >= y && mouseY <= y + itemH;

        if (active) {
            UiRender.roundedRect(itemX, y, itemW, itemH, 5, 0xFF221A0F);
            UiRender.fill(itemX, y + 2, 2, itemH - 4, 0xFFF97316);
        } else if (hover) {
            UiRender.roundedRect(itemX, y, itemW, itemH, 5, 0xFF1A1A1E);
        }

        int textColor = !enabled ? 0xFF4A4A4A : (active ? 0xFFF97316 : 0xFFCCCCCC);
        UiRender.text(label, itemX + 10, y + 6, textColor);
        return y + itemH + 2;
    }

    private static class ModEntry {
        String name;
        boolean isSuperFastMode;
        HudModule module;

        ModEntry(String name, HudModule module) {
            this.name = name;
            this.module = module;
            this.isSuperFastMode = false;
        }

        ModEntry(String name, boolean isSuperFastMode) {
            this.name = name;
            this.module = null;
            this.isSuperFastMode = isSuperFastMode;
        }
    }

    private List<ModEntry> getModEntries() {
        List<ModEntry> entries = new ArrayList<>();
        for (HudModule m : HudManager.getModules()) {
            entries.add(new ModEntry(m.getName(), m));
        }
        entries.add(new ModEntry("Super Fast Mode", true));
        return entries;
    }

    private List<ModEntry> getFilteredModEntries() {
        List<ModEntry> all = getModEntries();
        if (modSearchQuery.isEmpty()) return all;
        String q = modSearchQuery.toLowerCase();
        List<ModEntry> filtered = new ArrayList<>();
        for (ModEntry entry : all) {
            if (entry.name.toLowerCase().contains(q)) filtered.add(entry);
        }
        return filtered;
    }

    private void renderModSearchBox(int mouseX, int mouseY, int boxX, int boxY, int boxW, int boxH) {
        UiRender.roundedRect(boxX, boxY, boxW, boxH, 5, 0xFF18181C);

        boolean hasQuery = !modSearchQuery.isEmpty();
        String display = hasQuery ? modSearchQuery : "Search mods...";
        int textColor = hasQuery ? 0xFFFFFFFF : 0xFF666666;
        UiRender.text(display, boxX + 8, boxY + 6, textColor);

        if (hasQuery) {
            int clearW = 16;
            int clearX = boxX + boxW - clearW - 2;
            boolean clearHover = mouseX >= clearX && mouseX <= clearX + clearW && mouseY >= boxY && mouseY <= boxY + boxH;
            UiRender.text("×", clearX + 4, boxY + 6, clearHover ? 0xFFFFFFFF : 0xFF888888);
        }
    }

    private void renderModsGrid(int mouseX, int mouseY, int panelX, int panelY, int panelW, int panelH, int viewportY1, int viewportY2) {
        List<ModEntry> entries = getFilteredModEntries();

        int cols = getModGridCols(panelW);
        int availableW = panelW - 32;
        int gapX = 10;
        int gapY = 8;
        int cardW = (availableW - (cols - 1) * gapX) / cols;
        int cardH = 34;

        int startX = panelX + 16;
        int startY = viewportY1 + 4;

        if (entries.isEmpty()) {
            UiRender.text("No mods match \"" + modSearchQuery + "\".", startX, startY, 0xFF888888);
            return;
        }

        for (int i = 0; i < entries.size(); i++) {
            ModEntry entry = entries.get(i);
            int col = i % cols;
            int row = i / cols;

            int cx = startX + col * (cardW + gapX);
            int cy = (int) (startY + row * (cardH + gapY) - scrollAmount);

            if (cy + cardH < viewportY1 || cy > viewportY2) continue;

            boolean isEnabled = entry.isSuperFastMode ? LeatherConfig.isSuperDuperFastMode() : entry.module.isEnabled();
            boolean mouseInViewport = mouseY >= viewportY1 && mouseY <= viewportY2;

            // Simple Black Rounded Rectangle Card
            UiRender.roundedRect(cx, cy, cardW, cardH, 6, 0xFF141418);

            // Mod Name on Left
            UiRender.text(entry.name, cx + 12, cy + 11, 0xFFFFFFFF);

            // Settings Gear Icon (if customizeable module)
            int gearW = 20;
            int gearX = cx + cardW - gearW - 4;
            int gearY = cy + 6;
            boolean gearHover = mouseInViewport && mouseX >= gearX && mouseX <= gearX + gearW && mouseY >= gearY && mouseY <= gearY + 22;

            if (entry.module != null) {
                UiRender.roundedRect(gearX, gearY, gearW, 22, 5, gearHover ? 0xFF8B5CF6 : 0xFF222228);
                UiRender.text("⚙", gearX + 6, gearY + 6, 0xFFFFFFFF);
            }

            // ON / OFF Toggle Button on Right (next to settings icon)
            int btnW = 38;
            int btnX = entry.module != null ? gearX - btnW - 6 : cx + cardW - btnW - 6;
            int btnY = cy + 6;

            int toggleBg = isEnabled ? 0xFF22C55E : 0xFF2A2A30;
            String toggleText = isEnabled ? "ON" : "OFF";
            int textX = btnX + (btnW - getCachedWidth(toggleText)) / 2;

            UiRender.roundedRect(btnX, btnY, btnW, 22, 5, toggleBg);
            UiRender.text(toggleText, textX, btnY + 6, 0xFFFFFFFF);
        }
    }

    private void renderModuleSettingsTab(int mouseX, int mouseY, int panelX, int panelY, int panelW, int panelH) {
        if (customizingModule == null) return;

        int startX = panelX + 24;
        int startY = panelY + 55;

        UiRender.text(customizingModule.getName() + " Settings", startX, startY, 0xFFA78BFA);

        // Back Button
        int backX = panelX + panelW - 80;
        int backY = startY - 4;
        boolean hoverBack = mouseX >= backX && mouseX <= backX + 60 && mouseY >= backY && mouseY <= backY + 20;
        UiRender.roundedRect(backX, backY, 60, 20, 5, hoverBack ? 0xFF8B5CF6 : 0xFF2D2D35);
        UiRender.text("Back", backX + (60 - getCachedWidth("Back")) / 2, backY + 5, 0xFFFFFFFF);

        // Keybind Setting
        boolean loadoutModule = customizingModule instanceof LoadoutModule;
        UiRender.text(loadoutModule ? "Save key: " : "Keybind: ", startX, startY + 30, 0xFFFFFFFF);
        String keyName = customizingModule.getKeybind() > 0 ? GLFW.glfwGetKeyName(customizingModule.getKeybind(), 0) : "NONE";
        if (keyName == null && customizingModule.getKeybind() > 0) keyName = "KEY_" + customizingModule.getKeybind();
        if (listeningForKeybind) keyName = "PRESS KEY...";

        int keyBtnX = startX + 70;
        int keyBtnY = startY + 25;
        boolean hoverKey = mouseX >= keyBtnX && mouseX <= keyBtnX + 110 && mouseY >= keyBtnY && mouseY <= keyBtnY + 22;
        UiRender.roundedRect(keyBtnX, keyBtnY, 110, 22, 5, hoverKey ? 0xFF8B5CF6 : 0xFF222228);
        int kw = getCachedWidth(keyName);
        UiRender.text(keyName, keyBtnX + (110 - kw) / 2, keyBtnY + 6, 0xFFFFFFFF);

        if (loadoutModule) {
            int loadKey = LeatherConfig.getLoadoutLoadKey();
            String loadName = loadKey > 0 ? GLFW.glfwGetKeyName(loadKey, 0) : "NONE";
            if (loadName == null && loadKey > 0) loadName = "KEY_" + loadKey;
            if (listeningForLoadKey) loadName = "PRESS KEY...";
            int loadBtnY = keyBtnY + 30;
            boolean hoverLoad = mouseX >= keyBtnX && mouseX <= keyBtnX + 110 && mouseY >= loadBtnY && mouseY <= loadBtnY + 22;
            UiRender.text("Load key: ", startX, loadBtnY + 5, 0xFFFFFFFF);
            UiRender.roundedRect(keyBtnX, loadBtnY, 110, 22, 5, hoverLoad ? 0xFF8B5CF6 : 0xFF222228);
            UiRender.text(loadName, keyBtnX + (110 - getCachedWidth(loadName)) / 2, loadBtnY + 6, 0xFFFFFFFF);
            UiRender.text("Only works while this mod is on. Right-click a key to clear it.", startX, loadBtnY + 34, 0xFF8A8A90, 7.5f);
        }

        // Zoom Module Specific Settings (Hold to Zoom option!)
        if (customizingModule instanceof ZoomModule) {
            ZoomModule zoom = (ZoomModule) customizingModule;
            int zoomOptY = startY + 60;
            UiRender.text("Zoom Mode: ", startX, zoomOptY + 5, 0xFFFFFFFF);

            String modeText = zoom.holdToZoom ? "Hold to Zoom" : "Toggle Zoom";
            int modeBtnX = startX + 85;
            int modeBtnW = 110;
            boolean hoverMode = mouseX >= modeBtnX && mouseX <= modeBtnX + modeBtnW && mouseY >= zoomOptY && mouseY <= zoomOptY + 22;
            UiRender.roundedRect(modeBtnX, zoomOptY, modeBtnW, 22, 5, hoverMode ? 0xFF8B5CF6 : 0xFF222228);
            int mw = getCachedWidth(modeText);
            UiRender.text(modeText, modeBtnX + (modeBtnW - mw) / 2, zoomOptY + 6, 0xFFFFFFFF);
        }

        // Crosshair Grid Editor
        if (customizingModule instanceof CrosshairModule) {
            CrosshairModule crosshair = (CrosshairModule) customizingModule;
            int gridX = startX;
            int gridY = startY + 65;
            int gridSize = 16;

            UiRender.fill(gridX, gridY, 7 * gridSize, 7 * gridSize, 0xFF141418);

            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 7; x++) {
                    int px = gridX + (x * gridSize);
                    int py = gridY + (y * gridSize);

                    UiRender.fill(px, py, gridSize, 1, 0xFF222228);
                    UiRender.fill(px, py, 1, gridSize, 0xFF222228);

                    if (crosshair.grid[x][y]) {
                        UiRender.fill(px + 1, py + 1, gridSize - 1, gridSize - 1, crosshair.color);
                    }
                }
            }

            int controlsX = gridX + (7 * gridSize) + 20;
            UiRender.text("Scale: " + crosshair.size, controlsX, gridY, 0xFFFFFFFF);

            boolean hoverMinus = mouseX >= controlsX && mouseX <= controlsX + 22 && mouseY >= gridY + 12 && mouseY <= gridY + 28;
            boolean hoverPlus = mouseX >= controlsX + 28 && mouseX <= controlsX + 50 && mouseY >= gridY + 12 && mouseY <= gridY + 28;
            UiRender.roundedRect(controlsX, gridY + 12, 22, 16, 4, hoverMinus ? 0xFFA78BFA : 0xFF8B5CF6);
            UiRender.text("-", controlsX + 8, gridY + 15, 0xFFFFFFFF);
            UiRender.roundedRect(controlsX + 28, gridY + 12, 22, 16, 4, hoverPlus ? 0xFFA78BFA : 0xFF8B5CF6);
            UiRender.text("+", controlsX + 34, gridY + 15, 0xFFFFFFFF);

            UiRender.text("Color", controlsX, gridY + 38, 0xFFFFFFFF);
            for (int i = 0; i < CROSSHAIR_COLORS.length; i++) {
                int sx = controlsX + (i % 4) * 24, sy = gridY + 52 + (i / 4) * 24;
                boolean hover = mouseX >= sx && mouseX <= sx + 20 && mouseY >= sy && mouseY <= sy + 20;
                if (crosshair.color == CROSSHAIR_COLORS[i] || hover) UiRender.roundedRect(sx - 2, sy - 2, 24, 24, 6, crosshair.color == CROSSHAIR_COLORS[i] ? 0xFFFFFFFF : 0xFF6A6A72);
                UiRender.roundedRect(sx, sy, 20, 20, 4, 0xFF26262C);
                UiRender.roundedRect(sx + 1, sy + 1, 18, 18, 3, CROSSHAIR_COLORS[i]);
            }
        }
    }

    private boolean hitSidebarRow(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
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

        int[] bounds = getPanelBounds();
        int fullPanelX = bounds[0], fullPanelY = bounds[1];

        // Sidebar nav - hitboxes walk the exact same y-sequence renderSidebar() draws with,
        // so a click always lands on whatever's actually on screen.
        int sbX = fullPanelX + 8;
        int sbW = SIDEBAR_W - 16;
        int sbItemH = 20;
        int sy = fullPanelY + 44 + 16; // past the "Edit hub" section label

        // Profile-card settings gear (bottom of sidebar).
        if (mouseX >= profileGearX && mouseX <= profileGearX + profileGearS
                && mouseY >= profileGearY && mouseY <= profileGearY + profileGearS) {
            activeTab = TAB_SETTINGS; customizingModule = null; return;
        }

        if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { isEditingHud = true; return; }
        sy += sbItemH + 2;
        if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_MODS; customizingModule = null; return; }
        sy += sbItemH + 2;
        if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_SCREENSHOTS; customizingModule = null; return; }
        sy += sbItemH + 2 + 10 + 16; // past the "Leather Network" section label

        // Leather Network rows are only clickable while actually connected (match the dimmed render).
        com.leatherclient.mod.network.LeatherNetworkClient clickNet = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        boolean netConnected = clickNet != null && clickNet.isConnected();
        int netTop = sy;
        if (netConnected) {
            if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_PROFILE; customizingModule = null; return; }
            sy += sbItemH + 2;
            if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_SOCIAL; customizingModule = null; return; }
            sy += sbItemH + 2;
            if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_PARTIES; customizingModule = null; return; }
            sy += sbItemH + 2;
            if (hitSidebarRow(mouseX, mouseY, sbX, sy, sbW, sbItemH)) { activeTab = TAB_PRIVACY; customizingModule = null; return; }
        }

        // DogeGage > DCP row: below the 4 network rows + gap + section label (always clickable).
        int dcpRowY = netTop + 4 * (sbItemH + 2) + 10 + 16;
        if (hitSidebarRow(mouseX, mouseY, sbX, dcpRowY, sbW, sbItemH)) { activeTab = TAB_DCP; customizingModule = null; return; }

        if (mouseX < fullPanelX + SIDEBAR_W) return; // clicked empty sidebar space - nothing to do

        // Everything below treats the content area (right of the sidebar) as if it were the
        // whole panel, same as render does - panelX/panelW here mean the content area, not
        // the full floating window.
        int[] content = getContentBounds();
        int panelX = content[0], panelY = content[1], panelW = content[2], panelH = content[3];

        if (activeTab == TAB_PROFILE || activeTab == TAB_SCREENSHOTS) {
            return; // read-only / placeholder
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
                        case 2: LeatherConfig.setHudBackgrounds(!LeatherConfig.isHudBackgrounds()); break;
                        case 3: LeatherConfig.cycleMessageAlerts(); break;
                        case 4: LeatherConfig.setCornerRadius(LeatherConfig.getCornerRadius() - 1); break;
                        case 5: LeatherConfig.setCornerRadius(LeatherConfig.getCornerRadius() + 1); break;
                        case 6: LeatherConfig.setBadgeCustom(!LeatherConfig.isBadgeCustom()); break;
                        case 7: isEditingBadge = true; break;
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
                    scrollAmount = 0;
                    return;
                }
            }
        }

        if (customizingModule != null) {
            int startX = panelX + 24;
            int startY = panelY + 55;

            // Back button
            int backX = panelX + panelW - 80;
            if (mouseX >= backX && mouseX <= backX + 60 && mouseY >= startY - 4 && mouseY <= startY + 16) {
                customizingModule = null;
                listeningForKeybind = false;
                listeningForLoadKey = false;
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
                listeningForLoadKey = false;
                return;
            }

            if (customizingModule instanceof LoadoutModule && mouseX >= keyBtnX && mouseX <= keyBtnX + 110 && mouseY >= keyBtnY + 30 && mouseY <= keyBtnY + 52) {
                listeningForKeybind = false;
                listeningForLoadKey = button == 0;
                if (button == 1) LeatherConfig.setLoadoutLoadKey(-1);
                return;
            }

            // Zoom Module Mode Toggle
            if (customizingModule instanceof ZoomModule) {
                ZoomModule zoom = (ZoomModule) customizingModule;
                int zoomOptY = startY + 60;
                int modeBtnX = startX + 85;
                int modeBtnW = 110;
                if (mouseX >= modeBtnX && mouseX <= modeBtnX + modeBtnW && mouseY >= zoomOptY && mouseY <= zoomOptY + 22) {
                    zoom.holdToZoom = !zoom.holdToZoom;
                    LeatherConfig.markDirty();
                    return;
                }
            }

            if (customizingModule instanceof CrosshairModule) {
                CrosshairModule crosshair = (CrosshairModule) customizingModule;
                int gridX = startX;
                int gridY = startY + 65;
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

                int controlsX = gridX + (7 * gridSize) + 20;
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
            return;
        }

        // Mods Grid Clicks
        int headerH = 40;
        int searchY = panelY + headerH + 6;
        int searchH = 20;
        int viewportY1 = searchY + searchH + 6;
        int viewportY2 = panelY + panelH - 38;

        if (mouseY < viewportY1 || mouseY > viewportY2) return;

        List<ModEntry> entries = getFilteredModEntries();
        int cols = getModGridCols(panelW);
        int availableW = panelW - 32;
        int gapX = 10;
        int gapY = 8;
        int cardW = (availableW - (cols - 1) * gapX) / cols;
        int cardH = 34;

        int startX = panelX + 16;
        int startY = viewportY1 + 4;

        for (int i = 0; i < entries.size(); i++) {
            ModEntry entry = entries.get(i);
            int col = i % cols;
            int row = i / cols;

            int cx = startX + col * (cardW + gapX);
            int cy = (int) (startY + row * (cardH + gapY) - scrollAmount);

            if (mouseX >= cx && mouseX <= cx + cardW && mouseY >= cy && mouseY <= cy + cardH) {
                int gearW = 20;
                int gearX = cx + cardW - gearW - 4;
                int gearY = cy + 6;

                // Click Gear Icon
                if (entry.module != null && mouseX >= gearX && mouseX <= gearX + gearW && mouseY >= gearY && mouseY <= gearY + 22) {
                    customizingModule = entry.module;
                    return;
                }

                // Click ON/OFF Button or Card to toggle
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
        if (isEditingHud && button == 0 && draggingHudModule != null) {
            draggingHudModule.snapAnchor();
            draggingHudModule = null;
            LeatherConfig.save();
        }
    }

    private void handleMouseDrag(double mouseX, double mouseY, int button) {
        if (isEditingBadge) {
            badgeEditor.held((int) mouseX, (int) mouseY);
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
        if (isEditingBadge) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                isEditingBadge = false;
                return true;
            }
            return badgeEditor.key(keyCode, modifiers);
        }
        if (listeningForLoadKey) {
            LeatherConfig.setLoadoutLoadKey(keyCode == GLFW.GLFW_KEY_ESCAPE ? -1 : keyCode);
            listeningForLoadKey = false;
            return true;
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
        UiRender.roundedRect(btnX, btnY, btnWidth, btnHeight, 6, hovered ? 0xFFA78BFA : 0xFF8B5CF6);
        int textW = getCachedWidth("Exit Edit Mode");
        UiRender.text("Exit Edit Mode", btnX + (btnWidth - textW) / 2, btnY + 6, 0xFFFFFFFF);

        HudModule hoveredModule = hudModuleAt(mouseX, mouseY);
        String hint = hoveredModule != null ? hoveredModule.getName() + "  " + hoveredModule.getScalePercent() + "%" : "Drag to move, scroll over a module to resize";
        UiRender.textCentered(hint, vw() / 2f, btnY + btnHeight + 12, 0xFFFFFFFF, 9f);
    }
}
