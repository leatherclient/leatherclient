package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;

import java.time.LocalTime;

public class ClockModule extends HudModule {
    private int cachedMinuteOfDay = -1;
    private String cached = "";

    public ClockModule() {
        super("Clock", 10, 230);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        LocalTime now = LocalTime.now();
        int minuteOfDay = now.getHour() * 60 + now.getMinute();

        if (minuteOfDay != cachedMinuteOfDay) {
            cachedMinuteOfDay = minuteOfDay;
            int hour12 = now.getHour() % 12;
            if (hour12 == 0) hour12 = 12;

            cached = hour12 + ":"
                + (now.getMinute() < 10 ? "0" : "") + now.getMinute()
                + (now.getHour() < 12 ? " AM" : " PM");
        }

        drawPanel(context, cached, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "10:45 PM", 0xFFFFFFFF);
    }
}
