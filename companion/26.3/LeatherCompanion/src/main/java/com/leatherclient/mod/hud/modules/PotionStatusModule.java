package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.effect.MobEffectInstance;

import java.util.Collection;

public class PotionStatusModule extends HudModule {

    public PotionStatusModule() {
        super("Potion Status", 10, 150);
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        java.util.List<String> effects = com.leatherclient.bridge.EntityCompat.getActivePotionStrings(player);
        if (effects.isEmpty()) return;
        java.util.List<MobEffectInstance> effectInstances = com.leatherclient.bridge.EntityCompat.getActivePotionEffects(player);
        
        int itemH = 16;
        int maxWidth = 135;
        int height = effects.size() * itemH + 4;
        drawBackground(context, maxWidth, height);
        
        int currentY = getY() + 3;
        for (int i = 0; i < effects.size(); i++) {
            String textLabel = effects.get(i);
            if (i < effectInstances.size()) {
                MobEffectInstance effect = effectInstances.get(i);
                net.minecraft.resources.Identifier sprite = com.leatherclient.bridge.RenderCompat.getStatusEffectSpriteId(client, effect);
                if (sprite != null) {
                    com.leatherclient.bridge.RenderCompat.drawSpriteId(context, sprite, getX() + 4, currentY + 1, 12, 12);
                }
            }
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(
                context, client.font, textLabel, getX() + 20, currentY + 3, 0xFFFFFFFF
            );
            currentY += itemH;
        }
    }
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        Minecraft client = Minecraft.getInstance();
        int maxWidth = 135;
        int height = 36;
        int iconSize = 12;
        drawBackground(context, maxWidth, height);
        
        int y1 = getY() + 4;
        com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y1 + 1, getX() + 5 + iconSize, y1 + 1 + iconSize, 0xFF3B82F6);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, "Speed II: 1:30", getX() + 5 + iconSize + 4, y1 + 3, 0xFFFFFFFF);
        
        int y2 = y1 + 16;
        com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y2 + 1, getX() + 5 + iconSize, y2 + 1 + iconSize, 0xFFEF4444);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, "Strength: 0:45", getX() + 5 + iconSize + 4, y2 + 3, 0xFFFFFFFF);
    }
}
