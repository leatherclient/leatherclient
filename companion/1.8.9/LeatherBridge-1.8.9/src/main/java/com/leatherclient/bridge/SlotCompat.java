package com.leatherclient.bridge;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;

public class SlotCompat {

    private static final int HOTBAR_SLOT_OFFSET = 36;

    public static void swapHotbar(Object client, int from, int target) {
    }

    public static ItemStack getHotbarStack(Object inventory, int hotbarSlot) {
        if (inventory instanceof PlayerInventory) {
            PlayerInventory inv = (PlayerInventory) inventory;
            return inv.getInvStack(hotbarSlot);
        }
        return null;
    }

    public static int maxDamage(ItemStack stack) {
        return stack != null ? stack.getMaxDamage() : 0;
    }

    public static int damage(ItemStack stack) {
        return stack != null ? stack.getDamage() : 0;
    }

    public static void setDamage(ItemStack stack, int damage) {
        if (stack != null) {
            stack.setDamage(damage);
        }
    }
}
