package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public class PingModule extends HudModule {

    public PingModule() {
        super("Ping", 10, 30);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("label", "Show label", "Draw \"Ping:\" before the value.", true));
        out.add(Option.toggle("dynamic", "Dynamic color", "Green under 50ms, yellow under 150ms, red above.", false));
    }

    private String text(int ping) {
        return (getOption("label") != 0 ? "Ping: " : "") + ping + "ms";
    }

    private int color(int ping) {
        if (getOption("dynamic") == 0) return 0xFFFFFFFF;
        return ping < 50 ? 0xFF22C55E : ping < 150 ? 0xFFEAB308 : 0xFFEF4444;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        int ping = com.leatherclient.bridge.RenderCompat.getPing(client, player);
        drawPanel(context, text(ping), color(ping));
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, text(25), color(25));
    }
}
