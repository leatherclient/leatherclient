package com.leatherclient.mod.gui;

import com.leatherclient.bridge.RenderCompat;
import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.BadgeText;
import com.leatherclient.mod.util.GuiScale;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.TextUtil;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;

// Full-screen badge editor opened from Settings. The preview card is real game text drawn through DrawContext, so it
// shows exactly what chat and the tab list will; the controls are NanoVG like the rest of the menu, which draws after
// the game frame, so nothing NanoVG may cover the card. Positions are virtual menu units (screen / uiScale).
public final class BadgeEditor {
    private static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3, CENTER = 4, SIZE_DOWN = 5, SIZE_UP = 6, GAP_DOWN = 7,
        GAP_UP = 8, RES = 9, CHAT = 10, TAB = 11, TAGS = 12, RESET = 13, DONE = 14;
    private static final String[] RES_NAMES = {"Low", "Native", "2x", "4x"};
    private static final int CONTROLS_W = 250, ACCENT = 0xFFF97316;
    private static final long REPEAT_DELAY = 300, REPEAT_EVERY = 70;

    private final List<int[]> hits = new ArrayList<>(); // {id, x, y, w, h}
    private float uiScale = 1f;
    private int zoom = 1;
    private int heldId = -1;
    private long nextRepeat;
    private boolean dragging;
    private int dragMouseX, dragMouseY, dragStartX, dragStartY;

    // {x, y, w, h} of the whole editor.
    private static int[] bounds(int vw, int vh) {
        int w = Math.min(640, vw - 24), h = Math.min(400, vh - 24);
        return new int[]{(vw - w) / 2, (vh - h) / 2, w, h};
    }

    private static int[] card(int vw, int vh) {
        int[] b = bounds(vw, vh);
        return new int[]{b[0], b[1], b[2] - CONTROLS_W - 10, b[3]};
    }

    // preview (game drawing)

    public void renderGame(GuiGraphicsExtractor ctx, float uiScale, int vw, int vh) {
        this.uiScale = uiScale;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        RenderCompat.fill(ctx, 0, 0, Math.round(vw * uiScale), Math.round(vh * uiScale), 0x99000000);

        int[] c = card(vw, vh);
        int x = Math.round(c[0] * uiScale), y = Math.round(c[1] * uiScale), w = Math.round(c[2] * uiScale), h = Math.round(c[3] * uiScale);
        RoundedUtil.drawRoundedRect(ctx, x, y, w, h, 8, 0xFF56708C); // mid tone, so dark and light badges both stand out

        String name = mc.getUser() != null ? mc.getUser().getName() : "Player";
        TextUtil.drawTextWithShadow(ctx, font, "Drag to move, scroll to resize", x + 10, y + 8, 0xFFE6E6EA);

        Component sample = BadgeText.preview(Component.literal(name), name);
        int sampleW = Math.max(1, font.width(sample));
        int z = Math.max(1, Math.min(5, (w - 24) / sampleW));
        int stageTop = y + 22, stageBottom = y + h - 62;
        int sy = stageTop + (stageBottom - stageTop - 9 * z) / 2;
        boolean zoomed = z > 1 && GuiScale.push(ctx, GuiScale.guiScale() * z);
        zoom = zoomed ? z : 1;
        TextUtil.drawText(ctx, font, sample, (x + 12) / zoom, sy / zoom, 0xFFFFFFFF, true);
        if (zoomed) GuiScale.pop(ctx);

        int rowY = y + h - 56;
        TextUtil.drawTextWithShadow(ctx, font, "Chat", x + 10, rowY, 0xFFE6E6EA);
        RenderCompat.fill(ctx, x + 10, rowY + 10, x + w - 10, rowY + 21, 0x66000000);
        TextUtil.drawText(ctx, font, BadgeText.preview(Component.literal(name + ": nice badge"), name), x + 12, rowY + 12, 0xFFFFFFFF, true);
        TextUtil.drawTextWithShadow(ctx, font, "Tab list", x + 10, rowY + 25, 0xFFE6E6EA);
        RenderCompat.fill(ctx, x + 10, rowY + 35, x + w - 10, rowY + 45, 0x55FFFFFF);
        TextUtil.drawText(ctx, font, BadgeText.preview(Component.literal(name), name), x + 12, rowY + 36, 0xFFFFFFFF, true);
    }

    // controls (NanoVG)

    public void renderNvg(int mouseX, int mouseY, int vw, int vh) {
        hits.clear();
        int[] b = bounds(vw, vh);
        int x = b[0] + b[2] - CONTROLS_W, y = b[1], w = CONTROLS_W, h = b[3];
        UiRender.roundedRect(x, y, w, h, 10, 0xF20B0B0D);
        UiRender.text("Badge Editor", x + 16, y + 14, 0xFFFFFFFF, 13f);

        // Position: arrows around a re-centre button, with the current offset beside them.
        int bs = 24, gap = 3, px = x + 16, py = y + 38;
        arrow(UP, px + bs + gap, py, bs, mouseX, mouseY);
        arrow(LEFT, px, py + bs + gap, bs, mouseX, mouseY);
        button(CENTER, px + bs + gap, py + bs + gap, bs, bs, "0", mouseX, mouseY, false);
        arrow(RIGHT, px + 2 * (bs + gap), py + bs + gap, bs, mouseX, mouseY);
        arrow(DOWN, px + bs + gap, py + 2 * (bs + gap), bs, mouseX, mouseY);
        int rx = px + 3 * (bs + gap) + 14;
        UiRender.text("Position", rx, py + 10, 0xFFFFFFFF);
        UiRender.text("Left/right  " + signed(LeatherConfig.getBadgeX()), rx, py + 28, 0xFF8A8A90, 8f);
        UiRender.text("Up/down  " + signed(-LeatherConfig.getBadgeY()), rx, py + 42, 0xFF8A8A90, 8f);
        UiRender.text("Arrow keys work too", rx, py + 60, 0xFF8A8A90, 7.5f);

        int ry = py + 3 * bs + 2 * gap + 14;
        ry = stepper(ry, x, w, "Size", LeatherConfig.getBadgeSize() + "%", SIZE_DOWN, SIZE_UP, mouseX, mouseY);
        ry = stepper(ry, x, w, "Space after", String.format("%.2f", LeatherConfig.getBadgeGap() / 4f), GAP_DOWN, GAP_UP, mouseX, mouseY);

        UiRender.text("Resolution", x + 16, ry + 7, 0xFFFFFFFF);
        button(RES, x + w - 16 - 74, ry, 74, 22, RES_NAMES[LeatherConfig.getBadgeRes()], mouseX, mouseY, true);
        ry += 30;

        UiRender.text("Show in", x + 16, ry + 7, 0xFFFFFFFF);
        int cw = 50, cx = x + w - 16 - 3 * cw - 8;
        button(CHAT, cx, ry, cw, 22, "Chat", mouseX, mouseY, LeatherConfig.isBadgeInChat());
        button(TAB, cx + cw + 4, ry, cw, 22, "Tab", mouseX, mouseY, LeatherConfig.isBadgeInTab());
        button(TAGS, cx + 2 * (cw + 4), ry, cw, 22, "Names", mouseX, mouseY, LeatherConfig.isBadgeOnNametags());

        int by = y + h - 40, half = (w - 32 - 8) / 2;
        button(RESET, x + 16, by, half, 26, "Reset all", mouseX, mouseY, false);
        button(DONE, x + 16 + half + 8, by, half, 26, "Done", mouseX, mouseY, true);
    }

    private int stepper(int y, int x, int w, String label, String value, int down, int up, int mouseX, int mouseY) {
        UiRender.text(label, x + 16, y + 7, 0xFFFFFFFF);
        int bs = 22, plusX = x + w - 16 - bs, valW = 46, minusX = plusX - valW - bs;
        button(down, minusX, y, bs, bs, "-", mouseX, mouseY, false);
        UiRender.textCentered(value, plusX - valW / 2f, y + bs / 2f, 0xFFFFFFFF, 9f);
        button(up, plusX, y, bs, bs, "+", mouseX, mouseY, false);
        return y + 30;
    }

    private void button(int id, int x, int y, int w, int h, String label, int mouseX, int mouseY, boolean on) {
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        int bg = on ? (hover ? 0xFFFB8A3C : ACCENT) : (hover ? 0xFF3A3A42 : 0xFF26262C);
        UiRender.roundedRect(x, y, w, h, 6, bg);
        UiRender.textCentered(label, x + w / 2f, y + h / 2f, on ? 0xFF1A1206 : 0xFFFFFFFF, 9f);
        hits.add(new int[]{id, x, y, w, h});
    }

    private void arrow(int id, int x, int y, int s, int mouseX, int mouseY) {
        button(id, x, y, s, s, "", mouseX, mouseY, false);
        int cx = x + s / 2, cy = y + s / 2;
        for (int i = 0; i < 5; i++) { // a small solid triangle, one row at a time
            int len = 2 * i + 1, off = i - 2;
            switch (id) {
                case UP: UiRender.fill(cx - i, cy + off, len, 1, 0xFFFFFFFF); break;
                case DOWN: UiRender.fill(cx - i, cy - off, len, 1, 0xFFFFFFFF); break;
                case LEFT: UiRender.fill(cx + off, cy - i, 1, len, 0xFFFFFFFF); break;
                default: UiRender.fill(cx - off, cy - i, 1, len, 0xFFFFFFFF); break;
            }
        }
    }

    private static String signed(int quarters) {
        return String.format("%+.2f", quarters / 4f);
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    // input

    // Returns true when the editor should close.
    public boolean click(int mouseX, int mouseY, int vw, int vh) {
        for (int[] r : hits) {
            if (!inside(mouseX, mouseY, r[1], r[2], r[3], r[4])) continue;
            if (r[0] == DONE) return true;
            apply(r[0]);
            if (r[0] <= RIGHT || (r[0] >= SIZE_DOWN && r[0] <= GAP_UP)) {
                heldId = r[0];
                nextRepeat = System.currentTimeMillis() + REPEAT_DELAY;
            }
            return false;
        }
        int[] c = card(vw, vh);
        if (inside(mouseX, mouseY, c[0], c[1], c[2], c[3])) {
            dragging = true;
            dragMouseX = mouseX;
            dragMouseY = mouseY;
            dragStartX = LeatherConfig.getBadgeX();
            dragStartY = LeatherConfig.getBadgeY();
        }
        return false;
    }

    // Called every frame the left button stays down.
    public void held(int mouseX, int mouseY) {
        if (dragging) {
            float perUnit = 4f * uiScale / zoom; // virtual mouse units -> quarter GUI units at the preview's zoom
            LeatherConfig.setBadgeX(dragStartX + Math.round((mouseX - dragMouseX) * perUnit));
            LeatherConfig.setBadgeY(dragStartY + Math.round((mouseY - dragMouseY) * perUnit));
        } else if (heldId >= 0 && System.currentTimeMillis() >= nextRepeat) {
            apply(heldId);
            nextRepeat = System.currentTimeMillis() + REPEAT_EVERY;
        }
    }

    public void released() {
        dragging = false;
        heldId = -1;
    }

    public void scrolled(double amount) {
        apply(amount > 0 ? SIZE_UP : SIZE_DOWN);
    }

    // Arrow keys move a quarter unit, or a whole unit with shift.
    public boolean key(int keyCode, int modifiers) {
        int step = (modifiers & InputConstants.MOD_SHIFT) != 0 ? 4 : 1;
        switch (keyCode) {
            case InputConstants.KEY_UP: LeatherConfig.setBadgeY(LeatherConfig.getBadgeY() - step); return true;
            case InputConstants.KEY_DOWN: LeatherConfig.setBadgeY(LeatherConfig.getBadgeY() + step); return true;
            case InputConstants.KEY_LEFT: LeatherConfig.setBadgeX(LeatherConfig.getBadgeX() - step); return true;
            case InputConstants.KEY_RIGHT: LeatherConfig.setBadgeX(LeatherConfig.getBadgeX() + step); return true;
            default: return false;
        }
    }

    private void apply(int id) {
        switch (id) {
            case UP: LeatherConfig.setBadgeY(LeatherConfig.getBadgeY() - 1); break;
            case DOWN: LeatherConfig.setBadgeY(LeatherConfig.getBadgeY() + 1); break;
            case LEFT: LeatherConfig.setBadgeX(LeatherConfig.getBadgeX() - 1); break;
            case RIGHT: LeatherConfig.setBadgeX(LeatherConfig.getBadgeX() + 1); break;
            case CENTER: LeatherConfig.setBadgeX(0); LeatherConfig.setBadgeY(0); break;
            case SIZE_DOWN: LeatherConfig.setBadgeSize(LeatherConfig.getBadgeSize() - 5); break;
            case SIZE_UP: LeatherConfig.setBadgeSize(LeatherConfig.getBadgeSize() + 5); break;
            case GAP_DOWN: LeatherConfig.setBadgeGap(LeatherConfig.getBadgeGap() - 1); break;
            case GAP_UP: LeatherConfig.setBadgeGap(LeatherConfig.getBadgeGap() + 1); break;
            case RES: LeatherConfig.cycleBadgeRes(); break;
            case CHAT: LeatherConfig.setBadgeInChat(!LeatherConfig.isBadgeInChat()); break;
            case TAB: LeatherConfig.setBadgeInTab(!LeatherConfig.isBadgeInTab()); break;
            case TAGS: LeatherConfig.setBadgeOnNametags(!LeatherConfig.isBadgeOnNametags()); break;
            case RESET: LeatherConfig.resetBadge(); break;
            default: break;
        }
    }
}
