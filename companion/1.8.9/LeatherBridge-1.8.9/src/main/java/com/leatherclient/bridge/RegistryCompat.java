package com.leatherclient.bridge;

import net.minecraft.item.Item;
import net.minecraft.util.Identifier;

public class RegistryCompat {

    public static String itemId(Item item) {
        if (item == null) return "";
        Object regName = Item.REGISTRY.getIdentifier(item);
        return regName != null ? regName.toString() : "";
    }

    public static Item itemFromId(String id) {
        try {
            return (Item) Item.REGISTRY.get(new Identifier(id));
        } catch (Throwable t) {
            return null;
        }
    }
}
