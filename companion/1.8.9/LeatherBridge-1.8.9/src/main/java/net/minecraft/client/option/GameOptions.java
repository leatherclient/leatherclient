package net.minecraft.client.option;

public class GameOptions {
    public KeyBinding forwardKey = new KeyBinding("key.forward", 87, "key.categories.movement");
    public KeyBinding leftKey = new KeyBinding("key.left", 65, "key.categories.movement");
    public KeyBinding backKey = new KeyBinding("key.back", 83, "key.categories.movement");
    public KeyBinding rightKey = new KeyBinding("key.right", 68, "key.categories.movement");
    public KeyBinding attackKey = new KeyBinding("key.attack", -100, "key.categories.gameplay");
    public KeyBinding useKey = new KeyBinding("key.use", -99, "key.categories.gameplay");
    public KeyBinding sprintKey = new KeyBinding("key.sprint", 29, "key.categories.movement");

    public boolean hudHidden = false;

    public SimpleOption<Double> getGamma() { return new SimpleOption<>(); }
    public SimpleOption<Integer> getFov() { return new SimpleOption<>(); }
}
