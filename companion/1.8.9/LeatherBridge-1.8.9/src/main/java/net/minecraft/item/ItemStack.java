package net.minecraft.item;

public class ItemStack {
    public ItemStack() {}
    public ItemStack(Object item) {}
    public boolean isEmpty() { return false; }
    public int getCount() { return 1; }
    public int getMaxDamage() { return 100; }
    public int getDamage() { return 0; }
    public void setDamage(int damage) {}
    public Item getItem() { return new Item(); }
}
