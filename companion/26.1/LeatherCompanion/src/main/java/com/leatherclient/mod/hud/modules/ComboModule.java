package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

public class ComboModule extends HudModule {

    public ComboModule() {
        super("Combo Display", 10, 130);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        int combo = PvPTracker.getCombo();

        int color = 0xFFFFFFFF;
        if (combo >= 5) color = 0xFFFF5555;
        else if (combo >= 3) color = 0xFFFFAA00;

        drawPanel(context, "Combo: " + combo, color);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "Combo: 4", 0xFFFFAA00);
    }
}
