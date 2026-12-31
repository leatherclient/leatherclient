package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public class FpsModule extends HudModule {

    public FpsModule() {
        super("FPS Counter", 10, 10);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("label", "Show label", "Draw \"FPS:\" before the number.", true));
        out.add(Option.toggle("dynamic", "Dynamic color", "Green at 60+, yellow at 30+, red below.", false));
    }

    private String text(int fps) {
        return getOption("label") != 0 ? "FPS: " + fps : String.valueOf(fps);
    }

    private int color(int fps) {
        if (getOption("dynamic") == 0) return 0xFFFFFFFF;
        return fps >= 60 ? 0xFF22C55E : fps >= 30 ? 0xFFEAB308 : 0xFFEF4444;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        int fps = com.leatherclient.bridge.RenderCompat.getFps(client);
        drawPanel(context, text(fps), color(fps));
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, text(144), color(144));
    }
}
