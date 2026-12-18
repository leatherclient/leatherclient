package net.minecraft.client.gui.screen;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

public class Screen {
    public int width;
    public int height;
    public TextRenderer textRenderer;
    public MinecraftClient client;

    public Screen() {
        this.client = MinecraftClient.getInstance();
        this.textRenderer = this.client != null ? this.client.textRenderer : new TextRenderer();
    }
    public Screen(Text title) {
        this();
    }
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {}
    public void render(int mouseX, int mouseY, float delta) {}
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) { return false; }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) { return false; }
    public boolean charTyped(char chr, int modifiers) { return false; }
    public void close() {}
    public void removed() {}
    public static String getClipboard() { return ""; }
}
