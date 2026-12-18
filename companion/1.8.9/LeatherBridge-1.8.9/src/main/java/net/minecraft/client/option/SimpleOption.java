package net.minecraft.client.option;

public class SimpleOption<T> {
    private T val;
    public T getValue() { return val; }
    public void setValue(T val) { this.val = val; }
}
