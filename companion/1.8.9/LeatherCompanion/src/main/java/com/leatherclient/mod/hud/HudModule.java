package com.leatherclient.mod.hud;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.TextUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

public abstract class HudModule {
    // Odd on purpose: vanilla caps/digits are 7px tall, so an odd box leaves an equal gap above and below.
    protected static final int PANEL_HEIGHT = 15;

    private final String name;
    // Where the module sits: an anchor on a 3x3 grid of the screen (column = anchor % 3, row = anchor / 3), and how
    // far it is from that edge, so a corner layout stays in the corner at any window size or GUI scale.
    private int anchor = 0;
    private int offsetX, offsetY;
    private int scalePercent = 100;
    private float drawScale = 1f; // non-1 only while drawing under a scaled matrix
    private boolean enabled;
    private int keybind = -1;
    private boolean wasKeybindPressed = false;

    private String cachedText = "";
    private int cachedWidth = 0;

    public HudModule(String name, int defaultX, int defaultY) {
        this.name = name;
        this.offsetX = defaultX;
        this.offsetY = defaultY;
        this.enabled = false;
    }

    // placement / state

    public String getName() {
        return name;
    }

    // Top-left of the module in the coordinates modules draw in, so drawing code never has to think about any of this.
    public int getX() {
        return Math.round(screenX() / drawScale);
    }

    public int getY() {
        return Math.round(screenY() / drawScale);
    }

    private static int guiWidth() {
        return com.leatherclient.bridge.RenderCompat.getScaledWidth(MinecraftClient.getInstance());
    }

    private static int guiHeight() {
        return com.leatherclient.bridge.RenderCompat.getScaledHeight(MinecraftClient.getInstance());
    }

    private static int resolve(int zone, int offset, int size, int screen) {
        int pos = zone == 0 ? offset : zone == 1 ? (screen - size) / 2 + offset : screen - size - offset;
        return screen <= 0 ? pos : Math.max(0, Math.min(pos, Math.max(0, screen - size))); // never off-screen
    }

    private static int offsetFor(int zone, int pos, int size, int screen) {
        return zone == 0 ? pos : zone == 1 ? pos - (screen - size) / 2 : screen - size - pos;
    }

    public int screenX() { return resolve(anchor % 3, offsetX, screenW(), guiWidth()); }
    public int screenY() { return resolve(anchor / 3, offsetY, screenH(), guiHeight()); }
    public int screenW() { return Math.round(boundsW() * scalePercent / 100f); }
    public int screenH() { return Math.round(boundsH() * scalePercent / 100f); }

    public void moveTo(int screenX, int screenY) {
        int ox = offsetFor(anchor % 3, screenX, screenW(), guiWidth());
        int oy = offsetFor(anchor / 3, screenY, screenH(), guiHeight());
        if (ox != offsetX || oy != offsetY) com.leatherclient.mod.config.LeatherConfig.markDirty();
        offsetX = ox;
        offsetY = oy;
    }

    // After a drag: attach to whichever third of the screen the module's centre landed in, without moving it.
    public void snapAnchor() {
        int x = screenX(), y = screenY(), w = guiWidth(), h = guiHeight();
        if (w <= 0 || h <= 0) return;
        int column = Math.min(2, (x + screenW() / 2) * 3 / w), row = Math.min(2, (y + screenH() / 2) * 3 / h);
        anchor = row * 3 + column;
        moveTo(x, y);
        com.leatherclient.mod.config.LeatherConfig.markDirty();
    }

    public int getAnchor() { return anchor; }
    public int getOffsetX() { return offsetX; }
    public int getOffsetY() { return offsetY; }
    public int getScalePercent() { return scalePercent; }

    public void setPlacement(int anchor, int offsetX, int offsetY, int scalePercent) {
        this.anchor = anchor >= 0 && anchor <= 8 ? anchor : 0;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.scalePercent = scalePercent > 0 ? clampScale(scalePercent) : 100; // 0 = saved before scale existed
    }

    private static int clampScale(int percent) {
        return Math.max(50, Math.min(300, percent));
    }

    // Resizes around the module's centre.
    public void changeScale(int percentDelta) {
        int x = screenX() + screenW() / 2, y = screenY() + screenH() / 2;
        int next = clampScale(scalePercent + percentDelta);
        if (next == scalePercent) return;
        scalePercent = next;
        moveTo(x - screenW() / 2, y - screenH() / 2);
        com.leatherclient.mod.config.LeatherConfig.markDirty();
    }

    // Everything drawn between these lands at this module's scale. The rounded-rect batch is deferred, so it has to
    // be flushed on both sides or shapes would draw under the wrong matrix.
    public boolean beginScaled(DrawContext context) {
        if (scalePercent == 100) return false;
        RoundedUtil.flushNow();
        float scale = scalePercent / 100f;
        if (!com.leatherclient.mod.util.GuiScale.push(context, com.leatherclient.mod.util.GuiScale.guiScale() * scale)) return false;
        drawScale = scale;
        return true;
    }

    public void endScaled(DrawContext context) {
        RoundedUtil.flushNow();
        com.leatherclient.mod.util.GuiScale.pop(context);
        drawScale = 1f;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled != enabled) com.leatherclient.mod.config.LeatherConfig.markDirty();
        this.enabled = enabled;
    }

    public int getKeybind() {
        return keybind;
    }

    public void setKeybind(int keybind) {
        if (this.keybind != keybind) com.leatherclient.mod.config.LeatherConfig.markDirty();
        this.keybind = keybind;
    }

    public boolean wasKeybindPressed() {
        return wasKeybindPressed;
    }

    public void setWasKeybindPressed(boolean wasKeybindPressed) {
        this.wasKeybindPressed = wasKeybindPressed;
    }

    // editor

    // Whether this module is a positionable on-screen HUD element (shown/draggable in the Position
    // Changer). Action/toggle modules (Zoom, Fullbright, etc.) and the centered crosshair override
    // this to false so the editor only shows things that can actually be moved.
    public boolean isMovable() {
        return true;
    }

    // False when the keybind triggers something itself instead of switching the module on and off.
    public boolean keybindTogglesModule() {
        return true;
    }

    // Mock label shown in the Position Changer so the module is visible/placeable even when its live
    // data is empty (e.g. Armor Status with no armor). Override for a richer mock if wanted.
    public String previewLabel() {
        return getName();
    }

    // lifecycle

    public abstract void render(DrawContext context, RenderTickCounter tickCounter);

    public void tick(MinecraftClient client) {
    }

    public void renderDummy(DrawContext context) {
        render(context, null);
    }

    // drawing

    // Size of the last drawBackground(), used by the Position Changer as the invisible drag bounds.
    private int lastW, lastH;

    public int boundsW() { return lastW > 0 ? lastW : 80; }
    public int boundsH() { return lastH > 0 ? lastH : 16; }

    protected void drawBackground(DrawContext context, int width, int height) {
        lastW = width;
        lastH = height;
        if (!LeatherConfig.isSuperDuperFastMode() && LeatherConfig.isHudBackgrounds()) {
            RoundedUtil.drawRoundedRect(context, getX(), getY(), width, height, LeatherConfig.getCornerRadius(), 0x88000000);
        }
    }

    /** Standard one-line panel. Text width is only remeasured when the string changes. */
    protected void drawPanel(DrawContext context, String text, int color) {
        MinecraftClient client = MinecraftClient.getInstance();

        if (!text.equals(cachedText)) {
            cachedText = text;
            // getStringWidth includes the 1px gap after the last glyph, so +7 leaves an equal 4px on both sides
            cachedWidth = com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, text) + 7;
        }

        drawBackground(context, cachedWidth, PANEL_HEIGHT);
        // glyph rows 4..10 of a 15px box: 4px above, 4px below
        TextUtil.drawTextWithShadow(context, client.textRenderer, text, getX() + 4, getY() + 4, color);
    }
}
