package com.leatherclient.bridge;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

public class RegistryCompat {

    public static String itemId(Item item) {
        return Registries.ITEM.getId(item).toString();
    }

    public static Item itemFromId(String id) {
        return Registries.ITEM.get(Identifier.of(id));
    }
}
