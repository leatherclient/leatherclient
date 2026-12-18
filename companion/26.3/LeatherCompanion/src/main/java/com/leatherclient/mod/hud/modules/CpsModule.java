package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.LinkedList;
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
        
        drawPanel(context, "CPS: " + leftClicks.size() + " | " + rightClicks.size(), 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "CPS: 12 | 8", 0xFFFFFFFF);
    }
}
