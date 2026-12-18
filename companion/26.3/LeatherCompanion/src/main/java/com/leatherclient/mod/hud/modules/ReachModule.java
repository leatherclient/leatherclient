package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

public class ReachModule extends HudModule {

    public ReachModule() {
        super("Reach Display", 10, 110);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        double reach = Math.round(PvPTracker.getReach() * 100.0) / 100.0;
        drawPanel(context, "Reach: " + reach, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "Reach: 3.14", 0xFFFFFFFF);
    }
}
