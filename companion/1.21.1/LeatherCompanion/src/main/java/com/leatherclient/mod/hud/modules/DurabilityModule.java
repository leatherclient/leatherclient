package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

import java.util.List;

public class DurabilityModule extends HudModule {
    public DurabilityModule() {
        super("Durability", 10, 250);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("mode", "Durability", "How remaining durability is shown.", 0, "Value", "Percent", "Both"));
        out.add(Option.toggle("colors", "Color by durability", "Green, yellow or red text.", true));
    }

    @Override
    public void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        String info = com.leatherclient.bridge.EntityCompat.getArmorInfo(client.player.getMainHandStack());

        if (info != null) {
            drawPanel(context, display(info), color(info));
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        String info = "1247/1561";
        drawPanel(context, display(info), color(info));
    }

    private String display(String info) {
        int slash = info.indexOf('/');
        if (slash < 0) return info;
        try {
            int remaining = Integer.parseInt(info.substring(0, slash));
            int max = Integer.parseInt(info.substring(slash + 1));
            float ratio = max > 0 ? (float) remaining / max : 1f;
            int percent = Math.round(ratio * 100f);
            switch (getOption("mode")) {
                case 1: return percent + "%";
                case 2: return info + " (" + percent + "%)";
                default: return info;
            }
        } catch (NumberFormatException e) {
            return info;
        }
    }

    private int color(String info) {
        if (getOption("colors") == 0) return 0xFFFFFFFF;
        if (info.indexOf('/') < 0) return 0xFF55FF55;
        try {
            String[] parts = info.split("/", 2);
            float ratio = (float) Integer.parseInt(parts[0]) / Integer.parseInt(parts[1]);
            if (ratio > 0.5f) return 0xFF55FF55;
            if (ratio > 0.2f) return 0xFFFFFF00;
            return 0xFFFF5555;
        } catch (Throwable ignored) {
            return 0xFF55FF55;
        }
    }
}
