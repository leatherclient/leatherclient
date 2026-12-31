package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.util.List;
import java.util.Locale;

public class ReachModule extends HudModule {

    public ReachModule() {
        super("Reach Display", 10, 110);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("label", "Show label", "Draw \"Reach:\" before the value.", true));
        out.add(Option.choice("precision", "Decimals", "How many decimal places to show.", 2, "0", "1", "2", "3"));
    }

    private String format(double reach) {
        int precision = getOption("precision");
        return (getOption("label") != 0 ? "Reach: " : "") + String.format(Locale.ROOT, "%." + precision + "f", reach);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        drawPanel(context, format(PvPTracker.getReach()), 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, format(3.14), 0xFFFFFFFF);
    }
}
