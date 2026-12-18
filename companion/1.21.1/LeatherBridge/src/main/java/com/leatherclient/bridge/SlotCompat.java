package com.leatherclient.bridge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;

public class SlotCompat {
    // PlayerScreenHandler slot id of hotbar index 0. Stable since 1.9, but named here instead
    // of re-hardcoded at every call site.
    private static final int HOTBAR_SLOT_OFFSET = 36;

    // Swaps the item at PlayerInventory hotbar slot `from` into hotbar slot `target`, the same
    // way vanilla's "press a number key over a slot" hotbar-swap works. Works without any GUI
    // open and stays server-synced.
    public static void swapHotbar(MinecraftClient client, int from, int target) {
        if (client.player == null || client.interactionManager == null) return;
        client.interactionManager.clickSlot(0, HOTBAR_SLOT_OFFSET + from, target, SlotActionType.SWAP, client.player);
    }

    public static ItemStack getHotbarStack(PlayerInventory inventory, int hotbarSlot) {
        return inventory.getStack(hotbarSlot);
    }

    public static int maxDamage(ItemStack stack) {
        return stack.getMaxDamage();
    }

    public static int damage(ItemStack stack) {
        return stack.getDamage();
    }

    public static void setDamage(ItemStack stack, int damage) {
        stack.setDamage(damage);
    }
}
