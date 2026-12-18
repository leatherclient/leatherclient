package com.leatherclient.mod.gui.social.pages;

import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.util.TextUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

// Leather Network > Cosmetics: pick which owned back-paper (cape) you wear, in game.
// Badges aren't here yet - the network doesn't store a badge choice to switch between.
public class CosmeticsPage {

    private static final int ROW_Y = 52;
    private static final int ROW_H = 22;

    private final SocialDashboard dashboard;

    public CosmeticsPage(SocialDashboard dashboard) {
        this.dashboard = dashboard;
    }

    public void render(GuiGraphicsExtractor context, int mouseX, int mouseY, int x, int y, int width, int height) {
        Minecraft client = Minecraft.getInstance();
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();

        TextUtil.drawTextWithShadow(context, client.font, "Cosmetics", x + 10, y + 10, SocialDashboard.COLOR_TEXT_PRIMARY);
        context.fill(x + 10, y + 22, x + width - 10, y + 23, SocialDashboard.COLOR_BORDER);
        TextUtil.drawTextWithShadow(context, client.font, "Back-paper", x + 10, y + 35, SocialDashboard.COLOR_TEXT_SECONDARY);

        if (net == null || !net.isConnected()) {
            TextUtil.drawTextWithShadow(context, client.font, "Connect to Leather Network to change your cape.", x + 10, y + ROW_Y, SocialDashboard.COLOR_TEXT_MUTED);
            return;
        }

        net.requestCapes();
        LeatherNetworkClient.CapesData data = net.getCapes();
        if (data == null) {
            TextUtil.drawTextWithShadow(context, client.font, "Loading...", x + 10, y + ROW_Y, SocialDashboard.COLOR_TEXT_MUTED);
            return;
        }

        List<LeatherNetworkClient.CapeOption> capes = data.capes != null ? data.capes : List.of();
        int rowW = width - 20;

        // Row 0 is "None"; the rest are the owned back-papers.
        int rows = capes.size() + 1;
        for (int i = 0; i < rows; i++) {
            String id = i == 0 ? null : capes.get(i - 1).id;
            String label = i == 0 ? "None" : capes.get(i - 1).name;
            boolean equipped = id == null ? data.equipped == null : id.equals(data.equipped);
            int rowY = y + ROW_Y + i * ROW_H;
            boolean hovered = mouseX >= x + 10 && mouseX <= x + 10 + rowW && mouseY >= rowY && mouseY <= rowY + ROW_H - 2;

            context.fill(x + 10, rowY, x + 10 + rowW, rowY + ROW_H - 2, hovered ? SocialDashboard.COLOR_BUTTON_HOVER : SocialDashboard.COLOR_BUTTON_BG);
            if (equipped) {
                context.fill(x + 10, rowY, x + 12, rowY + ROW_H - 2, SocialDashboard.COLOR_ONLINE);
            }
            TextUtil.drawTextWithShadow(context, client.font, label, x + 18, rowY + 6,
                equipped ? SocialDashboard.COLOR_TEXT_PRIMARY : SocialDashboard.COLOR_TEXT_SECONDARY);
            if (equipped) {
                String tag = "Equipped";
                int tagW = com.leatherclient.bridge.RenderCompat.getStringWidth(client.font, tag);
                TextUtil.drawTextWithShadow(context, client.font, tag, x + 10 + rowW - tagW - 8, rowY + 6, SocialDashboard.COLOR_ONLINE);
            }
        }

        if (capes.isEmpty()) {
            TextUtil.drawTextWithShadow(context, client.font, "You don't own any back-papers yet.",
                x + 10, y + ROW_Y + ROW_H * 2 + 6, SocialDashboard.COLOR_TEXT_MUTED);
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null || !net.isConnected()) return false;
        LeatherNetworkClient.CapesData data = net.getCapes();
        if (data == null) return false;

        List<LeatherNetworkClient.CapeOption> capes = data.capes != null ? data.capes : List.of();
        int rowW = width - 20;
        for (int i = 0; i <= capes.size(); i++) {
            int rowY = y + ROW_Y + i * ROW_H;
            if (mouseX >= x + 10 && mouseX <= x + 10 + rowW && mouseY >= rowY && mouseY <= rowY + ROW_H - 2) {
                String id = i == 0 ? null : capes.get(i - 1).id;
                boolean alreadyOn = id == null ? data.equipped == null : id.equals(data.equipped);
                if (!alreadyOn) net.equipCape(id);
                return true;
            }
        }
        return false;
    }
}
