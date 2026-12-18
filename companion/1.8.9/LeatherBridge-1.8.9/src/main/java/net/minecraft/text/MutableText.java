package net.minecraft.text;

public interface MutableText extends Text {
    default MutableText setStyle(Style style) {
        return this;
    }
}
