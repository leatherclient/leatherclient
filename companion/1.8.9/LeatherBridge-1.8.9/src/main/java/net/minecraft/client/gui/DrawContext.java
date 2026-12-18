package net.minecraft.client.gui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

public class DrawContext {
    public void fill(int x1, int y1, int x2, int y2, int color) {
        DrawableHelper.fill(x1, y1, x2, y2, color);
    }
    public void enableScissor(int x1, int y1, int x2, int y2) {}
    public void disableScissor() {}
    public void drawText(TextRenderer renderer, String text, int x, int y, int color, boolean shadow) {
        if (renderer != null) {
            if (shadow) renderer.drawWithShadow(text, (float) x, (float) y, color);
            else renderer.draw(text, x, y, color);
        }
    }
    public int drawText(TextRenderer renderer, Text text, int x, int y, int color, boolean shadow) {
        if (renderer != null && text != null) {
            if (shadow) renderer.drawWithShadow(text.getString(), (float) x, (float) y, color);
            else renderer.draw(text.getString(), x, y, color);
        }
        return 0;
    }
    public void drawItem(ItemStack stack, int x, int y) {}
    public void drawItemInSlot(TextRenderer renderer, ItemStack stack, int x, int y) {}
    public void drawSprite(int x, int y, int z, int w, int h, Sprite sprite) {}
    public MatrixStack getMatrices() { return new MatrixStack(); }
}
