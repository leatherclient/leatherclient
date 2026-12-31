package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.Sprite;
import net.minecraft.entity.effect.StatusEffectInstance;

import java.util.List;

public class PotionStatusModule extends HudModule {

    public PotionStatusModule() {
        super("Potion Status", 10, 150);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("icons", "Show icons", "Draw effect icons next to names.", true));
        out.add(Option.toggle("duration", "Show duration", "Show remaining time after each effect.", true));
    }

    private String label(String effect) {
        if (getOption("duration") != 0) return effect;
        int cut = effect.lastIndexOf(": ");
        return cut > 0 ? effect.substring(0, cut) : effect;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;

        java.util.List<String> effects = com.leatherclient.bridge.EntityCompat.getActivePotionStrings(player);
        if (effects.isEmpty()) return;
        java.util.List<StatusEffectInstance> effectInstances = com.leatherclient.bridge.EntityCompat.getActivePotionEffects(player);
        boolean icons = getOption("icons") != 0;

        int textOffset = icons ? 20 : 5;
        int maxTextW = 0;
        for (String effect : effects) {
            maxTextW = Math.max(maxTextW, com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, label(effect)));
        }
        int width = textOffset + maxTextW + 5;
        int itemH = 16;
        int height = effects.size() * itemH + 4;
        drawBackground(context, width, height);

        int currentY = getY() + 3;
        for (int i = 0; i < effects.size(); i++) {
            String textLabel = label(effects.get(i));
            if (icons && i < effectInstances.size()) {
                StatusEffectInstance effect = effectInstances.get(i);
                Sprite sprite = com.leatherclient.bridge.RenderCompat.getStatusEffectSprite(client, effect);
                if (sprite != null) {
                    com.leatherclient.bridge.RenderCompat.drawSprite(context, getX() + 4, currentY + 1, 0, 12, 12, sprite);
                }
            }
            drawStyledText(context, client.textRenderer, textLabel, getX() + textOffset, currentY + 3, 0xFFFFFFFF);
            currentY += itemH;
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        String[] names = {"Speed II: 1:30", "Strength: 0:45"};
        boolean icons = getOption("icons") != 0;
        int textOffset = icons ? 20 : 5;
        int maxTextW = 0;
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = label(names[i]);
            maxTextW = Math.max(maxTextW, com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, labels[i]));
        }
        int width = textOffset + maxTextW + 5;
        int height = labels.length * 16 + 4;
        drawBackground(context, width, height);

        int y1 = getY() + 4;
        if (icons) com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y1 + 1, getX() + 5 + 12, y1 + 1 + 12, 0xFF3B82F6);
        drawStyledText(context, client.textRenderer, labels[0], getX() + textOffset, y1 + 3, 0xFFFFFFFF);

        int y2 = y1 + 16;
        if (icons) com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y2 + 1, getX() + 5 + 12, y2 + 1 + 12, 0xFFEF4444);
        drawStyledText(context, client.textRenderer, labels[1], getX() + textOffset, y2 + 3, 0xFFFFFFFF);
    }
}
