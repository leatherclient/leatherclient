package com.leatherclient.bridge;

import com.mojang.authlib.GameProfile;

import java.lang.reflect.Method;

// GameProfile went from a plain class with getName()/getId() to a Java record with
// name()/id() partway through 1.21.x - a com.mojang:authlib change, not even a Yarn
// mapping thing, so Loom's remapper can't paper over it. Try both shapes at runtime.
public class ProfileCompat {
    private static Method nameMethod;
    private static Method idMethod;
    private static boolean initialized = false;

    private static void init() {
        if (initialized) return;
        initialized = true;
        for (Method m : GameProfile.class.getMethods()) {
            if (m.getParameterCount() != 0) continue;
            if (nameMethod == null && (m.getName().equals("name") || m.getName().equals("getName"))) {
                nameMethod = m;
            }
            if (idMethod == null && (m.getName().equals("id") || m.getName().equals("getId"))) {
                idMethod = m;
            }
        }
    }

    public static String profileName(GameProfile profile) {
        if (profile == null) return null;
        init();
        try {
            return nameMethod != null ? (String) nameMethod.invoke(profile) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static java.util.UUID profileId(GameProfile profile) {
        if (profile == null) return null;
        init();
        try {
            return idMethod != null ? (java.util.UUID) idMethod.invoke(profile) : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
