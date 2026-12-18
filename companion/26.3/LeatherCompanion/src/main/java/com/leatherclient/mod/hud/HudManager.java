package com.leatherclient.mod.hud;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.hud.modules.*;
import com.leatherclient.mod.util.RoundedUtil;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.util.ArrayList;
import java.util.List;

public class HudManager {
    private static final List<HudModule> modules = new ArrayList<>();
    // Counted so the automated playtest can fail on a module that threw instead of only logging it.
    public static volatile int renderErrors;

    public static void init() {
        modules.add(new FpsModule());
        modules.add(new KeystrokesModule());
        modules.add(new CrosshairModule());
        modules.add(new PingModule());
        modules.add(new CpsModule());
        modules.add(new ArmorStatusModule());
        modules.add(new PotionStatusModule());
        modules.add(new ZoomModule());
        modules.add(new FullbrightModule());
        modules.add(new ComboModule());
        modules.add(new CoordinatesModule());
        modules.add(new DirectionModule());
        modules.add(new ReachModule());
        modules.add(new ToggleSprintModule());
        modules.add(new TargetHudModule());
        modules.add(new SpeedModule());
        modules.add(new SessionTimerModule());
        modules.add(new ClockModule());
        modules.add(new DurabilityModule());
        modules.add(new LoadoutModule());

        LeatherConfig.load();

        HudElementRegistry.addLast(com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "hud"), HudManager::onHudRender);
    }

    public static void register(HudModule module) {
        modules.add(module);
    }

    public static void renderAll(GuiGraphicsExtractor drawContext) {
        for (int i = 0; i < modules.size(); i++) {
            HudModule module = modules.get(i);
            if (module != null && module.isEnabled()) {
                try {
                    module.render(drawContext, null);
                } catch (Throwable ignored) {}
            }
        }
    }

    // True while the Position Changer is open: it draws mock-data previews itself, so the live
    // HUD pass is skipped to avoid doubled/overlapping text.
    public static volatile boolean suppressLive = false;

    private static void onHudRender(GuiGraphicsExtractor drawContext, net.minecraft.client.DeltaTracker deltaTracker) {
        try {
            // popups use NanoVG when on (see FramebufferMixin), else the game's drawing, except while the Leather menu is open (it draws them through NanoVG)
            boolean nano = com.leatherclient.mod.config.LeatherConfig.getNanoPopups() && com.leatherclient.mod.util.NanoVgRenderer.available();
            if (!nano && !(net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof com.leatherclient.mod.gui.LeatherMenuScreen)) Toasts.render(drawContext);
        } catch (Throwable ignored) {}
        if (suppressLive) return;
        RoundedUtil.beginBatch();
        try {
            for (int i = 0; i < modules.size(); i++) {
                HudModule module = modules.get(i);
                if (module.isEnabled()) {
                    boolean scaled = module.beginScaled(drawContext);
                    try {
                        module.render(drawContext, net.minecraft.client.Minecraft.getInstance().getDeltaTracker());
                    } catch (Throwable t) {
                        renderErrors++;
                        System.err.println("[LeatherCompanion] Error rendering module " + module.getName() + ": " + t);
                    } finally {
                        if (scaled) module.endScaled(drawContext);
                    }
                }
            }
        } finally {
            RoundedUtil.endBatch();
        }
    }

    public static List<HudModule> getModules() {
        return modules;
    }

    public static <T extends HudModule> T getModule(Class<T> clazz) {
        for (int i = 0; i < modules.size(); i++) {
            if (clazz.isInstance(modules.get(i))) {
                return clazz.cast(modules.get(i));
            }
        }
        return null;
    }
}
