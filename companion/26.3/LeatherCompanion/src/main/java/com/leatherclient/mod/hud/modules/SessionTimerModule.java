package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.util.List;

public class SessionTimerModule extends HudModule {
    private final long start = System.currentTimeMillis();

    private long cachedSecond = -1;
    private int cachedOptions = -1;
    private String cached = "Session: 0:00";

    public SessionTimerModule() {
        super("Session Timer", 10, 210);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("format", "Format", "Timer style.", 0, "Auto", "H:MM:SS", "MM:SS"));
        out.add(Option.toggle("label", "Show label", "Draw \"Session:\" before the time.", true));
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        long elapsed = (System.currentTimeMillis() - start) / 1000;
        int options = getOption("format") | (getOption("label") << 4);

        if (elapsed != cachedSecond || options != cachedOptions) {
            cachedSecond = elapsed;
            cachedOptions = options;
            cached = text(elapsed);
        }

        drawPanel(context, cached, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, text(5025), 0xFFFFFFFF);
    }

    private String text(long elapsed) {
        String value = format(elapsed, getOption("format"));
        return getOption("label") != 0 ? "Session: " + value : value;
    }

    private static String format(long totalSeconds, int style) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        StringBuilder sb = new StringBuilder(10);
        if (style == 2) {
            sb.append(hours * 60 + minutes);
        } else if (style == 1) {
            sb.append(hours).append(':');
            if (minutes < 10) sb.append('0');
            sb.append(minutes);
        } else {
            if (hours > 0) {
                sb.append(hours).append(':');
                if (minutes < 10) sb.append('0');
            }
            sb.append(minutes);
        }
        sb.append(':');
        if (seconds < 10) sb.append('0');
        sb.append(seconds);
        return sb.toString();
    }
}
