package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public class ArmorStatusModule extends HudModule {
    public ArmorStatusModule() {
        super("Armor Status", 10, 90);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("mode", "Durability", "How armor durability is shown.", 0, "Both", "Value", "Percent"));
        out.add(Option.toggle("horizontal", "Horizontal layout", "Lay armor pieces out in a row.", false));
        out.add(Option.toggle("colors", "Color by durability", "Green, yellow or red text.", true));
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;

        Object[] armor = com.leatherclient.bridge.EntityCompat.getPlayerArmor(player);
        List<Object[]> rows = new ArrayList<>();
        for (int i = 3; i >= 0; i--) {
            if (!(armor[i] instanceof ItemStack stack) || stack.isEmpty()) continue;
            int maxDamage = stack.getMaxDamage();
            String text = "";
            int color = 0xFFFFFFFF;
            if (maxDamage > 0) {
                int remaining = maxDamage - stack.getDamage();
                text = formatDurability(remaining, maxDamage);
                if (getOption("colors") != 0) {
                    float ratio = (float) remaining / maxDamage;
                    color = ratio > 0.5f ? 0xFF00FF00 : ratio > 0.2f ? 0xFFFFFF00 : 0xFFFF0000;
                }
            } else if (stack.getCount() > 1) {
                text = "x" + stack.getCount();
            }
            rows.add(new Object[]{stack, text, color});
        }
        if (rows.isEmpty()) return;

        boolean horizontal = getOption("horizontal") != 0;
        int maxTextW = 0;
        for (Object[] row : rows) {
            maxTextW = Math.max(maxTextW, com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, (String) row[1]));
        }
        int cellW = 20 + maxTextW + 6;
        int width = horizontal ? cellW * rows.size() : cellW;
        int height = horizontal ? 20 : rows.size() * 20;
        drawBackground(context, width, height);

        int x = getX();
        int y = getY();
        for (int i = 0; i < rows.size(); i++) {
            Object[] row = rows.get(i);
            ItemStack stack = (ItemStack) row[0];
            String text = (String) row[1];
            int color = (Integer) row[2];
            int px = horizontal ? x + i * cellW : x;
            int py = horizontal ? y : y + i * 20;
            com.leatherclient.bridge.RenderCompat.drawItem(context, stack, px + 1, py + 1);
            com.leatherclient.bridge.RenderCompat.drawItemInSlot(context, client.textRenderer, stack, px + 1, py + 1);
            if (!text.isEmpty()) {
                drawStyledText(context, client.textRenderer, text, px + 20, py + 5, color);
            }
        }
    }

    private String formatDurability(int remaining, int max) {
        int percent = max > 0 ? Math.round((float) remaining / max * 100f) : 0;
        switch (getOption("mode")) {
            case 1: return String.valueOf(remaining);
            case 2: return percent + "%";
            default: return remaining + "/" + max;
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        String[] names = {"Helmet", "Chest", "Legs", "Boots"};
        int[] remaining = {360, 520, 480, 410};
        int[] max = {360, 528, 495, 429};
        int[] colors = {0xFF00FF00, 0xFF00FF00, 0xFFFFFF00, 0xFF00FF00};
        boolean horizontal = getOption("horizontal") != 0;
        int mode = getOption("mode");

        String[] texts = new String[4];
        int maxTextW = 0;
        for (int i = 0; i < 4; i++) {
            String value;
            if (mode == 1) value = String.valueOf(remaining[i]);
            else if (mode == 2) value = Math.round((float) remaining[i] / max[i] * 100f) + "%";
            else value = remaining[i] + "/" + max[i];
            texts[i] = names[i] + ": " + value;
            maxTextW = Math.max(maxTextW, com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, texts[i]));
        }
        int cellW = 20 + maxTextW + 6;
        int width = horizontal ? cellW * 4 : cellW;
        int height = horizontal ? 20 : 4 * 20;
        drawBackground(context, width, height);

        for (int i = 0; i < 4; i++) {
            int px = getX() + (horizontal ? i * cellW : 0);
            int py = getY() + (horizontal ? 0 : i * 20);
            com.leatherclient.bridge.RenderCompat.fill(context, px + 4, py + 4, px + 16, py + 16, 0xFF3B82F6);
            int color = getOption("colors") != 0 ? colors[i] : 0xFFFFFFFF;
            drawStyledText(context, client.textRenderer, texts[i], px + 20, py + 5, color);
        }
    }
}
