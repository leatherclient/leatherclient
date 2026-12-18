package net.minecraft.client.option;

public class KeyBinding {
    public String translationKey;
    public int code;
    public String category;

    public KeyBinding() {}
    public KeyBinding(String translationKey, int code, String category) {
        this.translationKey = translationKey;
        this.code = code;
        this.category = category;
    }
    public String getTranslationKey() { return translationKey; }
    public boolean isPressed() { return false; }
    public boolean wasPressed() { return false; }
    public void setPressed(boolean pressed) {}
}
