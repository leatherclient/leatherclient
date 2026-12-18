package com.leatherclient.bridge;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.Identifier;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

// KeyBinding's constructor shape has changed release to release (raw GLFW int vs an enum-typed
// InputUtil.Key vs a plain InputUtil type, and - as of 1.21.11 - a plain String category swapped
// for a KeyBinding.Category record). Probes for whichever shape the running version has and
// registers through it, so mod init doesn't hard-fail if the shape moved again.
public class KeyBindCompat {
    // Cached so repeat registrations for the same category string reuse one Category instance
    // instead of re-registering (some registries reject a duplicate Identifier).
    private static final Map<String, Object> categoryCache = new HashMap<>();

    public static boolean isPressed(Object binding) {
        return binding instanceof KeyBinding keyBinding && keyBinding.isPressed();
    }

    public static boolean wasPressed(Object binding) {
        return binding instanceof KeyBinding keyBinding && keyBinding.wasPressed();
    }

    // Registers a KeyBinding with the given translation key, default GLFW keycode, and category.
    // Returns null (never throws) if no known constructor shape matched, so callers can fall
    // back to raw GLFW polling the way LeatherCompanionClient already does.
    public static KeyBinding register(String translationKey, int defaultGlfwKey, String category) {
        try {
            Constructor<?> targetConstructor = null;
            Object[] targetArgs = null;

            for (Constructor<?> c : KeyBinding.class.getConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length == 3 && p[0] == String.class && (p[1] == int.class || p[1] == Integer.class) && isCategoryType(p[2])) {
                    targetConstructor = c;
                    targetArgs = new Object[]{translationKey, defaultGlfwKey, resolveCategory(p[2], category)};
                    break;
                }
                if (p.length == 4 && p[0] == String.class && p[2] == int.class && isCategoryType(p[3])) {
                    Object typeSym = enumConstant(p[1], "KEYSYM");
                    if (typeSym != null) {
                        targetConstructor = c;
                        targetArgs = new Object[]{translationKey, typeSym, defaultGlfwKey, resolveCategory(p[3], category)};
                        break;
                    }
                }
                if (p.length == 3 && p[0] == String.class && p[1].getName().contains("InputUtil") && isCategoryType(p[2])) {
                    Object keyObj = buildInputUtilKey(p[1], defaultGlfwKey);
                    if (keyObj != null) {
                        targetConstructor = c;
                        targetArgs = new Object[]{translationKey, keyObj, resolveCategory(p[2], category)};
                        break;
                    }
                }
            }

            if (targetConstructor != null) {
                KeyBinding binding = (KeyBinding) targetConstructor.newInstance(targetArgs);
                KeyBindingHelper.registerKeyBinding(binding);
                return binding;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isCategoryType(Class<?> type) {
        return type == String.class || type.getSimpleName().equals("Category");
    }

    // Old shape: category is just the translation-key string, passed through as-is.
    // New shape (1.21.11+): category is a Category record, built via whichever static method on
    // the Category class returns a Category from a single Identifier argument - matched by shape
    // rather than a hardcoded method name, since that name isn't confirmed stable across builds.
    private static Object resolveCategory(Class<?> paramType, String category) {
        if (paramType == String.class) return category;
        return categoryCache.computeIfAbsent(category, key -> {
            try {
                String[] parts = key.replaceFirst("^category\\.", "").split("\\.", 2);
                String namespace = parts.length > 1 ? parts[0] : "leatherclient";
                String path = parts.length > 1 ? parts[1] : parts[0];
                Identifier id = Identifier.of(namespace, path);
                for (Method m : paramType.getMethods()) {
                    if (Modifier.isStatic(m.getModifiers())
                        && paramType.isAssignableFrom(m.getReturnType())
                        && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == Identifier.class) {
                        return m.invoke(null, id);
                    }
                }
            } catch (Throwable ignored) {
            }
            return null;
        });
    }

    private static Object enumConstant(Class<?> enumClass, String name) {
        if (!enumClass.isEnum()) return null;
        for (Object c : enumClass.getEnumConstants()) {
            if (name.equals(c.toString())) return c;
        }
        return null;
    }

    private static Object buildInputUtilKey(Class<?> keyType, int glfwKey) {
        try {
            for (Method m : net.minecraft.client.util.InputUtil.class.getMethods()) {
                if (m.getParameterCount() == 2 && m.getParameterTypes()[0] == int.class && m.getParameterTypes()[1] == int.class && m.getReturnType() == keyType) {
                    return m.invoke(null, glfwKey, -1);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
