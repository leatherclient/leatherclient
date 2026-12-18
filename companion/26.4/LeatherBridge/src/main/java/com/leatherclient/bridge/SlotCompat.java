package com.leatherclient.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

public class SlotCompat {
    // Container slot id of hotbar index 0 in the player's own inventory menu. Stable since 1.9,
    // but named here instead of re-hardcoded at every call site.
    private static final int HOTBAR_SLOT_OFFSET = 36;

    // Swaps the item at hotbar slot `from` into hotbar slot `target`, the same way vanilla's
    // "press a number key over a slot" hotbar-swap works. Works without any GUI open and stays
    // server-synced. 26.x renamed clickSlot -> handleContainerInput and SlotActionType -> ContainerInput.
    public static void swapHotbar(Minecraft client, int from, int target) {
        if (client.player == null || client.gameMode == null) return;
        client.gameMode.handleContainerInput(0, HOTBAR_SLOT_OFFSET + from, target, ContainerInput.SWAP, client.player);
    }

    public static ItemStack getHotbarStack(Inventory inventory, int hotbarSlot) {
        return inventory.getItem(hotbarSlot);
    }

    public static int maxDamage(ItemStack stack) {
        return stack.getMaxDamage();
    }

    public static int damage(ItemStack stack) {
        return stack.getDamageValue();
    }

    public static void setDamage(ItemStack stack, int damage) {
        stack.setDamageValue(damage);
    }
}
