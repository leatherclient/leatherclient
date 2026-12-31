package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public class ClockModule extends HudModule {
    private long cachedKey = -1;
    private int cachedOptions = -1;
    private String cached = "";

    public ClockModule() {
        super("Clock", 10, 230);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("format", "Format", "Clock style and whether seconds show.", 0,
                "24h", "12h", "24h + seconds", "12h + seconds"));
        out.add(Option.toggle("date", "Show date", "Add the month and day before the time.", false));
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        LocalTime now = LocalTime.now();
        int options = getOption("format") | (getOption("date") << 4);
        int format = getOption("format");
        long timeKey = (format == 2 || format == 3)
                ? now.getHour() * 3600L + now.getMinute() * 60L + now.getSecond()
                : now.getHour() * 60L + now.getMinute();

        if (timeKey != cachedKey || options != cachedOptions) {
            cachedKey = timeKey;
            cachedOptions = options;
            cached = format(now, format, getOption("date") != 0);
        }

        drawPanel(context, cached, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, format(LocalTime.of(22, 45, 30), getOption("format"), getOption("date") != 0), 0xFFFFFFFF);
    }

    private static String format(LocalTime time, int format, boolean date) {
        int hour = time.getHour();
        int minute = time.getMinute();
        boolean twelve = format == 1 || format == 3;
        boolean seconds = format == 2 || format == 3;
        int shownHour = twelve ? (hour % 12 == 0 ? 12 : hour % 12) : hour;
        StringBuilder sb = new StringBuilder();
        if (date) {
            LocalDate today = LocalDate.now();
            sb.append(today.getMonthValue()).append('/').append(today.getDayOfMonth()).append(' ');
        }
        if (!twelve && shownHour < 10) sb.append('0');
        sb.append(shownHour).append(':');
        if (minute < 10) sb.append('0');
        sb.append(minute);
        if (seconds) {
            sb.append(':');
            if (time.getSecond() < 10) sb.append('0');
            sb.append(time.getSecond());
        }
        if (twelve) sb.append(hour < 12 ? " AM" : " PM");
        return sb.toString();
    }
}
