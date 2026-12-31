package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.util.List;

public class ComboModule extends HudModule {

    public ComboModule() {
        super("Combo Display", 10, 130);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("label", "Show label", "Draw \"Combo:\" before the count.", true));
        out.add(Option.toggle("colors", "Dynamic color", "Change color as the combo grows.", true));
    }

    private String text(int combo) {
        return getOption("label") != 0 ? "Combo: " + combo : String.valueOf(combo);
    }

    private int color(int combo) {
        if (getOption("colors") == 0) return 0xFFFFFFFF;
        if (combo >= 5) return 0xFFFF5555;
        return combo >= 3 ? 0xFFFFAA00 : 0xFFFFFFFF;
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        int combo = PvPTracker.getCombo();
        drawPanel(context, text(combo), color(combo));
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, text(4), color(4));
    }
}
