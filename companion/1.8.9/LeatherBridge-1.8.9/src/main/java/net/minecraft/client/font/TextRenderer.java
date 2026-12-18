package net.minecraft.client.font;

import net.minecraft.text.Text;

public class TextRenderer {
    public int draw(String text, float x, float y, int color) { return 0; }
    public int drawWithShadow(String text, float x, float y, int color) { return 0; }
    public int getWidth(String text) { return text != null ? text.length() * 6 : 0; }
    public int getWidth(Text text) { return 30; }
    public int getStringWidth(String text) { return getWidth(text); }
    public String trimToWidth(String text, int maxWidth) { return text; }
}
