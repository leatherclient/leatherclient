package net.minecraft.text;

import net.minecraft.util.Formatting;

public class Style {
    public static final Style EMPTY = new Style();

    public Style withColor(Formatting color) {
        return this;
    }
    public Style withBold(boolean bold) {
        return this;
    }
    public Style withItalic(boolean italic) {
        return this;
    }
    public Style setFormatting(Formatting color) {
        return this;
    }
    public Style setBold(boolean bold) {
        return this;
    }
}
