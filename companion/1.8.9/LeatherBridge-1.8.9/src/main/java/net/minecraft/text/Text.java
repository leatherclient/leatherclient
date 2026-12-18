package net.minecraft.text;

public interface Text {
    static MutableText literal(String text) {
        return new LiteralText(text);
    }
    static MutableText empty() {
        return new LiteralText("");
    }
    default MutableText copy() {
        return (MutableText) this;
    }
    default Text append(Text text) {
        return this;
    }
    default String getString() {
        return "";
    }
    default MutableText setStyle(Style style) {
        return (MutableText) this;
    }
}
