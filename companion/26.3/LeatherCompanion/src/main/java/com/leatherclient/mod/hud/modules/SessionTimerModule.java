package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

public class SessionTimerModule extends HudModule {
    private final long start = System.currentTimeMillis();

    private long cachedSecond = -1;
    private String cached = "Session: 0:00";

    public SessionTimerModule() {
        super("Session Timer", 10, 210);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        long elapsed = (System.currentTimeMillis() - start) / 1000;

        if (elapsed != cachedSecond) {
            cachedSecond = elapsed;
            cached = "Session: " + format(elapsed);
        }

        drawPanel(context, cached, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "Session: 1:23:45", 0xFFFFFFFF);
    }

    private static String format(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        StringBuilder sb = new StringBuilder(8);
        if (hours > 0) {
            sb.append(hours).append(':');
            if (minutes < 10) sb.append('0');
        }
        sb.append(minutes).append(':');
        if (seconds < 10) sb.append('0');
        sb.append(seconds);
        return sb.toString();
    }
}
