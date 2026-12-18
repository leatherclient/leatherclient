package com.leatherclient.bridge;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

public class RegistryCompat {

    public static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static Item itemFromId(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }
}
