package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

public class SpeedModule extends HudModule {
    /** Low-pass factor: raw per-tick speed jitters badly, this is the readability/latency trade. */
    private static final double SMOOTHING = 0.3;

    private double lastX, lastZ;
    private boolean primed = false;
    private double speed = 0.0;

    public SpeedModule() {
        super("Speed", 10, 190);
    }

    @Override
    public void tick(MinecraftClient client) {
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) {
            primed = false;
            speed = 0.0;
            return;
        }

        double x = com.leatherclient.bridge.EntityCompat.getX(player);
        double z = com.leatherclient.bridge.EntityCompat.getZ(player);

        if (primed) {
            double dx = x - lastX;
            double dz = z - lastZ;
            double instant = Math.sqrt(dx * dx + dz * dz) * 20.0;
            speed += (instant - speed) * SMOOTHING;
        }

        lastX = x;
        lastZ = z;
        primed = true;
    }

    @Override
    public void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        double currentSpeed = speed;
        if (player != null) {
            double live = com.leatherclient.bridge.EntityCompat.getSpeed(player);
            if (live > 0.0) currentSpeed = live;
        }
        drawPanel(context, "Speed: " + (Math.round(currentSpeed * 100.0) / 100.0) + " b/s", 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "Speed: 5.61 b/s", 0xFFFFFFFF);
    }
}
