package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudManager;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

import java.util.List;

public class AmbienceModule extends HudModule {
    public AmbienceModule() {
        super("Ambience", 0, 0);
    }

    @Override
    public boolean isMovable() {
        return false;
    }

    private static final int[] TIMES = {1000, 6000, 12000, 13000, 18000, 23000};

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("timePreset", "Time", "Client world time preset.", 1,
            "Day", "Noon", "Sunset", "Night", "Midnight", "Sunrise"));
        out.add(Option.toggle("customTime", "Custom time", "Force the client world time.", false));
        out.add(Option.stepper("brightness", "Brightness", "Gamma brightness.", 100, 0, 100, 5, "%"));
        out.add(Option.toggle("fullbright", "Fullbright", "Brighten everything.", false));
    }

    @Override
    public void render(DrawContext context, RenderTickCounter tickCounter) {
    }

    @Override
    public void renderDummy(DrawContext context) {
    }

    public static double applyGamma(double original) {
        AmbienceModule module = HudManager.getModule(AmbienceModule.class);
        if (module == null || !module.isEnabled()) return original;
        return module.getOption("fullbright") != 0 ? 15.0 : module.getOption("brightness") / 100.0;
    }

    public void apply(MinecraftClient client) {
        if (!isEnabled() || client.world == null || getOption("customTime") == 0) return;
        int i = Math.max(0, Math.min(TIMES.length - 1, getOption("timePreset")));
        com.leatherclient.bridge.RenderCompat.setWorldTime(client, TIMES[i]);
    }
}
