package com.leatherclient.mod.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigMigrationTest {
    private static LeatherConfig.ConfigData read(String json) {
        JsonObject raw = JsonParser.parseString(json).getAsJsonObject();
        ConfigMigration.upgrade(raw);
        return new Gson().fromJson(raw, LeatherConfig.ConfigData.class);
    }

    @Test
    void readsThePublishedObfuscatedLayout() {
        LeatherConfig.ConfigData c = read("{\"a\":{\"Speed\":{\"a\":10,\"b\":190,\"c\":true,\"d\":-1}},\"b\":{},\"c\":true,\"d\":false,"
            + "\"e\":[],\"f\":-65536,\"g\":3,\"h\":[]}");
        assertEquals(10, c.modules.get("Speed").x);
        assertEquals(190, c.modules.get("Speed").y);
        assertTrue(c.modules.get("Speed").enabled);
        assertTrue(c.superDuperFastMode);
        assertFalse(c.zoomHoldToZoom);
        assertEquals(0xFFFF0000, c.crosshairColor);
        assertEquals(3, c.crosshairSize);
    }

    @Test
    void readsTheDevBuildLayoutWithoutTypeErrors() {
        LeatherConfig.ConfigData c = read("{\"a\":{},\"b\":{},\"c\":false,\"d\":true,\"e\":4,\"f\":true,\"g\":0,\"h\":true,\"i\":true,"
            + "\"j\":true,\"k\":85,\"l\":6,\"m\":1,\"n\":20,\"o\":true,\"p\":true,\"q\":true,\"r\":1,\"s\":true,\"t\":[],\"u\":-1,\"v\":1,\"w\":[]}");
        assertTrue(c.badgeCustom);
        assertEquals(85, c.badgeSize);
        assertEquals(1, c.badgeY);
        assertEquals(4, c.cornerRadius);
    }

    @Test
    void leavesAConfigWithRealNamesAlone() {
        LeatherConfig.ConfigData c = read("{\"modules\":{\"FPS\":{\"x\":5,\"y\":6,\"enabled\":true,\"keybind\":-1}},\"crosshairSize\":4}");
        assertEquals(5, c.modules.get("FPS").x);
        assertEquals(4, c.crosshairSize);
        assertEquals(ConfigMigration.CURRENT_VERSION, c.configVersion);
    }

    @Test
    void savedConfigsRoundTrip() {
        LeatherConfig.ConfigData c = new LeatherConfig.ConfigData();
        c.badgeSize = 95;
        c.crosshairGrid[2][3] = true;
        LeatherConfig.ConfigData back = read(new Gson().toJson(c));
        assertEquals(95, back.badgeSize);
        assertTrue(back.crosshairGrid[2][3]);
    }

    @Test
    void oldModuleEntriesDefaultToTopLeftWithNoScaleSet() {
        LeatherConfig.ConfigData c = read("{\"modules\":{\"FPS\":{\"x\":5,\"y\":6,\"enabled\":true,\"keybind\":-1}}}");
        assertEquals(0, c.modules.get("FPS").anchor);
        assertEquals(0, c.modules.get("FPS").scale);
    }

    @Test
    void moduleAnchorAndScaleSurviveSaving() {
        LeatherConfig.ConfigData c = new LeatherConfig.ConfigData();
        c.modules.put("FPS", new LeatherConfig.ModuleState(8, 9, true, -1, 2, 150));
        LeatherConfig.ModuleState back = read(new Gson().toJson(c)).modules.get("FPS");
        assertEquals(2, back.anchor);
        assertEquals(150, back.scale);
        assertEquals(8, back.x);
    }

    @Test
    void mergesTheOldKitModulesIntoLoadout() {
        LeatherConfig.ConfigData c = read("{\"modules\":{\"Save Kit Loadout\":{\"x\":0,\"y\":0,\"enabled\":false,\"keybind\":71},"
            + "\"Sort Kit Loadout\":{\"x\":0,\"y\":0,\"enabled\":false,\"keybind\":72}}}");
        assertFalse(c.modules.containsKey("Save Kit Loadout"));
        assertFalse(c.modules.containsKey("Sort Kit Loadout"));
        assertTrue(c.modules.get("Loadout").enabled);
        assertEquals(71, c.modules.get("Loadout").keybind);
        assertEquals(72, c.loadoutLoadKey);
    }

    @Test
    void unboundKitModulesLeaveLoadoutOff() {
        LeatherConfig.ConfigData c = read("{\"modules\":{\"Save Kit Loadout\":{\"x\":0,\"y\":0,\"enabled\":false,\"keybind\":-1}}}");
        assertFalse(c.modules.containsKey("Loadout"));
        assertFalse(c.modules.containsKey("Save Kit Loadout"));
    }

    @Test
    void onlyAcceptsSevenBySevenCrosshairs() {
        assertTrue(ConfigMigration.isCrosshairGrid(new boolean[7][7]));
        assertFalse(ConfigMigration.isCrosshairGrid(new boolean[16][16]));
        assertFalse(ConfigMigration.isCrosshairGrid(null));
    }
}
