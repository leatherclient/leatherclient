package com.leatherclient.mod.hud;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.TextUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public abstract class HudModule {
    // Odd on purpose: vanilla caps/digits are 7px tall, so an odd box leaves an equal gap above and below.
    protected static final int PANEL_HEIGHT = 15;

    // Shared style options every movable HUD module gets.
    public static final String OPT_BG = "bg", OPT_BG_OPACITY = "bgOpacity", OPT_BG_COLOR = "bgColor",
            OPT_TEXT_COLOR = "textColor", OPT_TEXT_SHADOW = "textShadow", OPT_CORNERS = "corners";

    public static final class Option {
        public static final int TOGGLE = 0, STEPPER = 1, CHOICE = 2, COLOR = 3;

        public final String key, label, desc, suffix;
        public final int kind, def, min, max, step;
        public final String[] values;

        private Option(String key, String label, String desc, int kind, int def, int min, int max, int step,
                       String suffix, String[] values) {
            this.key = key;
            this.label = label;
            this.desc = desc;
            this.kind = kind;
            this.def = def;
            this.min = min;
            this.max = max;
            this.step = step;
            this.suffix = suffix;
            this.values = values;
        }

        public static Option toggle(String key, String label, String desc, boolean def) {
            return new Option(key, label, desc, TOGGLE, def ? 1 : 0, 0, 1, 1, null, null);
        }

        public static Option stepper(String key, String label, String desc, int def, int min, int max, int step, String suffix) {
            return new Option(key, label, desc, STEPPER, def, min, max, step, suffix, null);
        }

        public static Option choice(String key, String label, String desc, int def, String... values) {
            return new Option(key, label, desc, CHOICE, def, 0, values.length - 1, 1, null, values);
        }

        public static Option color(String key, String label, String desc, int def) {
            return new Option(key, label, desc, COLOR, def, 0, 0xFFFFFF, 1, null, null);
        }

        public int clamp(int value) {
            if (kind == CHOICE) return Math.max(0, Math.min(values.length - 1, value));
            if (kind == COLOR) return value == -1 && def == -1 ? -1 : value & 0xFFFFFF;
            return Math.max(min, Math.min(max, value));
        }

        public int adjust(int value, int direction) {
            return Math.max(min, Math.min(max, value + direction * step));
        }

        public int cycle(int value) {
            if (kind == TOGGLE) return value == 0 ? 1 : 0;
            if (kind == CHOICE) return (Math.max(0, value) + 1) % values.length;
            return value;
        }

        public String display(int value) {
            if (kind == TOGGLE) return value != 0 ? "On" : "Off";
            if (kind == CHOICE) return values[Math.max(0, Math.min(values.length - 1, value))];
            if (kind == COLOR) return value == -1 ? "Default" : String.format("#%06X", value & 0xFFFFFF);
            if (OPT_CORNERS.equals(key) && value < 0) return "Auto";
            return value + (suffix == null ? "" : suffix);
        }

    }

    private List<Option> optionList;
    private final Map<String, Option> optionIndex = new LinkedHashMap<>();
    private final Map<String, Integer> optionValues = new LinkedHashMap<>();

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

    protected void defineOptions(List<Option> out) {
    }

    protected boolean hasStyleOptions() {
        return isMovable();
    }

    public static boolean isStyleOption(Option option) {
        if (option == null) return false;
        switch (option.key) {
            case OPT_BG: case OPT_BG_OPACITY: case OPT_BG_COLOR:
            case OPT_TEXT_COLOR: case OPT_TEXT_SHADOW: case OPT_CORNERS:
                return true;
            default:
                return false;
        }
    }

    public final List<Option> getOptions() {
        if (optionList == null) {
            List<Option> list = new ArrayList<>();
            defineOptions(list);
            if (hasStyleOptions()) {
                list.add(Option.toggle(OPT_BG, "Background", "Draw the dark panel behind this module.", true));
                list.add(Option.stepper(OPT_BG_OPACITY, "Background opacity", "Panel transparency, 0 to 100%.", 55, 0, 100, 5, "%"));
                list.add(Option.color(OPT_BG_COLOR, "Background color", "Click to pick a panel color.", 0x000000));
                list.add(Option.color(OPT_TEXT_COLOR, "Text color", "Click to pick a text color.", -1));
                list.add(Option.toggle(OPT_TEXT_SHADOW, "Text shadow", "Draw a drop shadow behind text.", true));
                list.add(Option.stepper(OPT_CORNERS, "Corner radius", "Box roundness; Auto follows the global HUD setting.", -1, -1, 12, 1, null));
            }
            optionList = Collections.unmodifiableList(list);
            for (Option option : optionList) optionIndex.put(option.key, option);
        }
        return optionList;
    }

    public int getOption(String key) {
        getOptions();
        Option option = optionIndex.get(key);
        if (option == null) return 0;
        Integer value = optionValues.get(key);
        return value == null ? option.def : value;
    }

    public void setOption(String key, int value) {
        getOptions();
        Option option = optionIndex.get(key);
        if (option == null) return;
        int next = option.clamp(value);
        if (getOption(key) == next) return;
        optionValues.put(key, next);
        LeatherConfig.markDirty();
    }

    public void resetOption(String key) {
        getOptions();
        if (optionValues.remove(key) != null) LeatherConfig.markDirty();
    }

    public void loadOptionValues(Map<String, Integer> saved) {
        getOptions();
        optionValues.clear();
        if (saved == null) return;
        for (Option option : optionList) {
            Integer value = saved.get(option.key);
            if (value == null) continue;
            int clamped = option.clamp(value);
            if (clamped != option.def) optionValues.put(option.key, clamped);
        }
    }

    public Map<String, Integer> exportOptionValues() {
        getOptions();
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Option option : optionList) {
            int value = getOption(option.key);
            if (value != option.def) out.put(option.key, value);
        }
        return out;
    }

    protected int styledTextColor(int original) {
        int chosen = getOption(OPT_TEXT_COLOR);
        return chosen == -1 ? original : chosen | 0xFF000000;
    }

    protected boolean styledTextShadow() {
        return getOption(OPT_TEXT_SHADOW) != 0 && !LeatherConfig.isSuperDuperFastMode();
    }

    protected int styledCornerRadius() {
        int radius = getOption(OPT_CORNERS);
        return radius < 0 ? LeatherConfig.getCornerRadius() : radius;
    }

    protected int styledBackgroundColor() {
        int opacity = Math.max(0, Math.min(100, getOption(OPT_BG_OPACITY)));
        int alpha = Math.round(opacity / 100f * 255f) << 24;
        return alpha | (getOption(OPT_BG_COLOR) & 0xFFFFFF);
    }

    protected void drawStyledText(DrawContext context, net.minecraft.client.font.TextRenderer renderer,
                                  String text, int x, int y, int color) {
        TextUtil.drawText(context, renderer, text, x, y, styledTextColor(color), styledTextShadow());
    }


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


    public abstract void render(DrawContext context, RenderTickCounter tickCounter);

    public void tick(MinecraftClient client) {
    }

    public void renderDummy(DrawContext context) {
        render(context, null);
    }


    // Size of the last drawBackground(), used by the Position Changer as the invisible drag bounds.
    private int lastW, lastH;

    public int boundsW() { return lastW > 0 ? lastW : 80; }
    public int boundsH() { return lastH > 0 ? lastH : 16; }

    protected void drawBackground(DrawContext context, int width, int height) {
        lastW = width;
        lastH = height;
        if (!LeatherConfig.isSuperDuperFastMode() && LeatherConfig.isHudBackgrounds() && getOption(OPT_BG) != 0) {
            RoundedUtil.drawRoundedRect(context, getX(), getY(), width, height, styledCornerRadius(), styledBackgroundColor());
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
        drawStyledText(context, client.textRenderer, text, getX() + 4, getY() + 4, color);
    }
}
