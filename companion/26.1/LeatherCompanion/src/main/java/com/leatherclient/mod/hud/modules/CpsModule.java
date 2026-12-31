package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

public class CpsModule extends HudModule {
    private final Queue<Long> leftClicks = new LinkedList<>();
    private final Queue<Long> rightClicks = new LinkedList<>();
    
    private boolean wasLeftPressed = false;
    private boolean wasRightPressed = false;

    public CpsModule() {
        super("CPS", 10, 50);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("layout", "Layout", "Which click counts to show.", 0, "Both", "Left only", "Right only"));
        out.add(Option.toggle("label", "Show label", "Draw \"CPS:\" before the counts.", true));
    }

    private String text(int left, int right) {
        String body;
        switch (getOption("layout")) {
            case 1: body = String.valueOf(left); break;
            case 2: body = String.valueOf(right); break;
            default: body = left + " | " + right;
        }
        return (getOption("label") != 0 ? "CPS: " : "") + body;
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        boolean isLeftPressed = com.leatherclient.bridge.InputCompat.isMouseDown(0);
        boolean isRightPressed = com.leatherclient.bridge.InputCompat.isMouseDown(1);
        
        long now = System.currentTimeMillis();
        
        if (isLeftPressed && !wasLeftPressed) {
            leftClicks.add(now);
        }
        if (isRightPressed && !wasRightPressed) {
            rightClicks.add(now);
        }
        
        wasLeftPressed = isLeftPressed;
        wasRightPressed = isRightPressed;
        
        while (!leftClicks.isEmpty() && now - leftClicks.peek() > 1000) {
            leftClicks.poll();
        }
        while (!rightClicks.isEmpty() && now - rightClicks.peek() > 1000) {
            rightClicks.poll();
        }
        
        drawPanel(context, text(leftClicks.size(), rightClicks.size()), 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, text(12, 8), 0xFFFFFFFF);
    }
}
