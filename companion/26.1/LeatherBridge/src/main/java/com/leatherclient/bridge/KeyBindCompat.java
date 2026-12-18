package com.leatherclient.bridge;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

// 26.x settled KeyMapping's shape: (String name, int keysym, KeyMapping.Category category), with
// categories being a registry entry built by KeyMapping.Category.register(Identifier). Fabric's
// helper module was renamed fabric-key-binding-api-v1 -> fabric-key-mapping-api-v1 to match.
// The public surface here is unchanged, so call sites in the mod don't care.
public class KeyBindCompat {
    // Cached so repeat registrations for the same category string reuse one Category instance
    // instead of re-registering (the registry rejects a duplicate Identifier).
    private static final Map<String, KeyMapping.Category> categoryCache = new HashMap<>();

    public static boolean isPressed(Object binding) {
        return binding instanceof KeyMapping keyMapping && keyMapping.isDown();
    }

    public static boolean wasPressed(Object binding) {
        return binding instanceof KeyMapping keyMapping && keyMapping.consumeClick();
    }

    // Registers a KeyMapping with the given translation key, default GLFW keycode, and category.
    // Returns null (never throws) so callers can fall back to raw GLFW polling.
    public static KeyMapping register(String translationKey, int defaultGlfwKey, String category) {
        try {
            KeyMapping binding = new KeyMapping(translationKey, defaultGlfwKey, categoryFor(category));
            return KeyMappingHelper.registerKeyMapping(binding);
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] KeyBindCompat.register(" + translationKey + ") failed: " + t);
            return null;
        }
    }

    // "category.leatherclient.general" -> leatherclient:general
    private static KeyMapping.Category categoryFor(String category) {
        return categoryCache.computeIfAbsent(category, key -> {
            String[] parts = key.replaceFirst("^category\\.", "").split("\\.", 2);
            String namespace = parts.length > 1 ? parts[0] : "leatherclient";
            String path = parts.length > 1 ? parts[1] : parts[0];
            return KeyMapping.Category.register(Identifier.fromNamespaceAndPath(namespace, path));
        });
    }
}
