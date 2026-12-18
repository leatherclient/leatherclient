package com.leatherclient.mod.util;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.gui.LeatherMenuScreen;
import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

// Automated in-world smoke test, opted into with -Dleather.playtest=1. It walks every menu tab and
// toggles every HUD module so a crash, an exception in a page render, or a HUD module that only
// breaks in-game shows up in the log instead of needing a human to click through all of it.
//
// It runs on the client tick, so it exercises exactly the paths the player would (extraction pass,
// overlay blit, module render) rather than calling draw methods outside a frame.
public final class Playtest {
    private static final boolean ENABLED = System.getProperty("leather.playtest") != null;

    private static final int TAB_COUNT = 9;

    private static final List<String> failures = new ArrayList<>();
    private static int step;
    private static int ticks;
    private static boolean started;
    private static boolean finished;
    private static LeatherMenuScreen menu;
    private static List<HudModule> modules;
    private static int moduleIndex;
    private static boolean moduleWasEnabled;
    private static int overlaysBefore;
    private static int stalledTicks;
    private static int elapsed;

    private Playtest() {}

    public static boolean enabled() {
        return ENABLED;
    }

    // Called every client tick from LeatherCompanionClient.
    public static void tick(Minecraft client) {
        if (!ENABLED || finished) return;
        elapsed++;
        if (elapsed > 4000) { // ~3.3 min: never leave a test run sitting in the menu forever
            finished = true;
            System.out.println("[LEATHER_PLAYTEST] FAIL - timed out at step " + step);
            client.stop();
            return;
        }

        if (!started) {
            if (client.player == null || client.gui.screen() != null) return; // wait for the world
            started = true;
            modules = HudManager.getModules();
            overlaysBefore = NanoOverlay.drawCount;
            System.out.println("[LEATHER_PLAYTEST] world loaded, starting (" + modules.size() + " HUD modules)");
            return;
        }

        if (ticks-- > 0) {
            stalledTicks++;
            if (stalledTicks > 600) { // 30s in one step: something is stuck, not slow
                record("step " + step + " stalled for 30s", null);
                finished = true;
                System.out.println("[LEATHER_PLAYTEST] FAIL - stalled at step " + step);
                client.stop();
            }
            return;
        }
        stalledTicks = 0;

        if (System.getProperty("leather.playtest.verbose") != null) {
            System.out.println("[LEATHER_PLAYTEST] step " + step + " (tick " + elapsed + ")");
        }
        try {
            runStep(client);
        } catch (Throwable t) {
            record("step " + step + " threw", t);
            ticks = 0; // move on rather than hanging on a broken step
        }
    }

    private static void runStep(Minecraft client) {
        // 0..TAB_COUNT-1: open the menu and render each tab for a few frames.
        if (step < TAB_COUNT) {
            if (step == 0) {
                menu = new LeatherMenuScreen();
                com.leatherclient.bridge.RenderCompat.openScreen(client, menu);
            } else {
                menu.playtestSetTab(step);
            }
            step++;
            ticks = 8;
            return;
        }

        // HUD editor (position changer) over the world.
        if (step == TAB_COUNT) {
            menu.playtestSetEditingHud(true);
            step++;
            ticks = 8;
            return;
        }
        if (step == TAB_COUNT + 1) {
            menu.playtestSetEditingHud(false);
            step++;
            ticks = 4;
            return;
        }

        // Close the menu, then toggle each module on (so it renders in-world) and off again.
        if (step == TAB_COUNT + 2) {
            menu.onClose();
            step++;
            ticks = 4;
            return;
        }

        if (step == TAB_COUNT + 3) {
            if (moduleIndex >= modules.size()) {
                step = TAB_COUNT + 5;
                ticks = 10;
                return;
            }
            HudModule module = modules.get(moduleIndex);
            moduleWasEnabled = module.isEnabled();
            module.setEnabled(true);
            step = TAB_COUNT + 4;
            ticks = 6;
            return;
        }

        if (step == TAB_COUNT + 4) {
            if (moduleIndex < modules.size()) {
                HudModule module = modules.get(moduleIndex);
                module.setEnabled(moduleWasEnabled);
                systemCheck();
                moduleIndex++;
            }
            step = TAB_COUNT + 3;
            ticks = 2;
            return;
        }

        // Final settle, then verdict.
        systemCheck();
        finished = true;
        int overlays = NanoOverlay.drawCount - overlaysBefore;
        boolean vulkan = NanoOverlay.vulkanMode();
        boolean ok = failures.isEmpty() && HudManager.renderErrors == 0 && (overlays > 0 || vulkan);
        // On Vulkan the NanoVG overlay is intentionally off (NanoVG is OpenGL-only), so zero
        // overlay frames is expected there - everything else still has to be clean.
        if (overlays == 0 && !vulkan) record("NanoVG overlay never rendered", null);
        if (HudManager.renderErrors > 0) record(HudManager.renderErrors + " HUD module render error(s), see log", null);
        System.out.println(ok
            ? "[LEATHER_PLAYTEST] PASS - " + TAB_COUNT + " tabs, " + modules.size() + " HUD modules, "
                + overlays + " overlay frame(s), no errors" + (vulkan ? " (Vulkan: NanoVG overlay skipped)" : "")
            : "[LEATHER_PLAYTEST] FAIL - " + failures.size() + " problem(s)");
        for (String failure : failures) System.out.println("[LEATHER_PLAYTEST]   " + failure);
        client.stop();
    }

    // Catches the "blood in the water" cases the game itself would swallow: a dead config and a
    // HUD manager that has stopped tracking modules.
    private static void systemCheck() {
        try {
            LeatherConfig.getCornerRadius();
        } catch (Throwable t) {
            record("config read threw", t);
        }
        if (HudManager.getModules().isEmpty()) record("no HUD modules registered", null);
    }

    private static void record(String what, Throwable t) {
        failures.add(what + (t == null ? "" : " (" + t + ")"));
        if (t != null) t.printStackTrace();
    }
}
