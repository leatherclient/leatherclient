package net.minecraft.text;

public class LiteralText implements MutableText {
    private final String string;

    public LiteralText(String string) {
        this.string = string;
    }

    @Override
    public String getString() {
        return string;
    }
}
