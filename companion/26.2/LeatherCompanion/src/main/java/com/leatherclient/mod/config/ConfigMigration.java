package com.leatherclient.mod.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;

// Brings a saved config up to the current layout before Gson reads it. When a setting is renamed or changes type, bump
// CURRENT_VERSION and add a step to upgrade(); a test in ConfigMigrationTest should cover the old layout.
public final class ConfigMigration {
    private ConfigMigration() {}

    public static final int CURRENT_VERSION = 2;

    // Configs from before configVersion use ProGuard's letters as keys, in declaration order. Two layouts reached a
    // game: the 8 fields of every published mod, and a 23-field dev build.
    private static final String[] PUBLISHED_KEYS = {"modules", "windows", "superDuperFastMode", "zoomHoldToZoom",
        "crosshairGrid", "crosshairColor", "crosshairSize", "hotbarLoadout"};
    private static final String[] DEV_KEYS = {"modules", "windows", "superDuperFastMode", "dcpBetaAcknowledged",
        "cornerRadius", "nanoPopups", "messageAlerts", "menuBackdrop", "hudBackgrounds", "badgeCustom", "badgeSize",
        "badgeX", "badgeY", "badgeGap", "badgeInChat", "badgeInTab", "badgeOnNametags", "badgeRes", "zoomHoldToZoom",
        "crosshairGrid", "crosshairColor", "crosshairSize", "hotbarLoadout"};

    public static void upgrade(JsonObject raw) {
        int version = raw.has("configVersion") ? raw.get("configVersion").getAsInt() : 0;
        if (version < 1) renameObfuscatedKeys(raw);
        raw.addProperty("configVersion", Math.max(version, CURRENT_VERSION));
    }

    private static void renameObfuscatedKeys(JsonObject raw) {
        if (!raw.has("a") || raw.has("modules")) return;
        String[] names = raw.size() == PUBLISHED_KEYS.length ? PUBLISHED_KEYS : raw.size() == DEV_KEYS.length ? DEV_KEYS : new String[]{"modules", "windows"};
        for (int i = 0; i < names.length; i++) {
            String letter = String.valueOf((char) ('a' + i));
            if (raw.has(letter)) raw.add(names[i], raw.get(letter));
        }
        for (int i = 0; i < 26; i++) raw.remove(String.valueOf((char) ('a' + i)));
        renameEntries(raw, "modules", "x", "y", "enabled", "keybind");
        renameEntries(raw, "windows", "x", "y", "expanded");
    }

    private static void renameEntries(JsonObject raw, String map, String... names) {
        if (!raw.has(map) || !raw.get(map).isJsonObject()) return;
        for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject(map).entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject item = entry.getValue().getAsJsonObject();
            for (int i = 0; i < names.length; i++) {
                String letter = String.valueOf((char) ('a' + i));
                if (item.has(letter)) item.add(names[i], item.remove(letter));
            }
        }
    }

    public static boolean isCrosshairGrid(boolean[][] grid) {
        if (grid == null || grid.length != 7) return false;
        for (boolean[] column : grid) if (column == null || column.length != 7) return false;
        return true;
    }
}
