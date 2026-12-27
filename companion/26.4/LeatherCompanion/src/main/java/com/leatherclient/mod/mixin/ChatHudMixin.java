package com.leatherclient.mod.mixin;

import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

// Mod-exclusive chat badge: Prepends the Leather Client badge icon to chat messages
// sent by the local player or any Leather Network user, matching Lunar / Feather chat badges.
@Mixin(ChatComponent.class)
public class ChatHudMixin {

    private static final Identifier BADGE_FONT = com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "badge");
    private static final String BADGE_CHAR = "\uE000";

    @ModifyVariable(method = {
        "addClientSystemMessage(Lnet/minecraft/network/chat/Component;)V",
        "addPlayerMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V"
    }, at = @At("HEAD"), argsOnly = true, require = 0)
    private Component injectLeatherChatBadge(Component message) {
        if (message == null) return null;
        String rawText;
        try {
            rawText = TextCompat.asString(message);
        } catch (Throwable t) {
            rawText = message.toString();
        }
        if (rawText == null || rawText.isEmpty()) return message;
        if (rawText.contains(BADGE_CHAR)) return message;
        if (rawText.endsWith("joined the game") || rawText.endsWith("left the game") || rawText.contains("was slain by") || rawText.contains("drowned")) {
            return message;
        }

        String senderName = senderFromChat(rawText);
        if (senderName == null) return message;

        String localPlayerName = null;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) localPlayerName = mc.getUser() != null ? mc.getUser().getName() : null;
        } catch (Throwable ignored) {}

        boolean isLocal = localPlayerName != null && senderName.equalsIgnoreCase(localPlayerName);
        if (!isLocal && !LeatherApi.isLeatherUser(senderName)) return message;

        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        return com.leatherclient.mod.util.BadgeText.prepend(message, senderName, net != null && net.isOfflineAccount(senderName));
    }

    private static String senderFromChat(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        int i = 0;
        int n = raw.length();
        while (i < n) {
            while (i < n && Character.isWhitespace(raw.charAt(i))) i++;
            if (i < n && raw.charAt(i) == '[') {
                int end = raw.indexOf(']', i + 1);
                if (end > i) {
                    i = end + 1;
                    continue;
                }
            }
            break;
        }
        if (i >= n) return null;
        String rest = raw.substring(i);
        if (rest.charAt(0) == '<') {
            int close = rest.indexOf('>');
            if (close > 1) {
                String name = rest.substring(1, close).trim();
                while (name.startsWith("[")) {
                    int end = name.indexOf(']');
                    if (end <= 0) break;
                    name = name.substring(end + 1).trim();
                }
                return cleanSenderName(name);
            }
        }
        int colon = rest.indexOf(':');
        int gt = rest.indexOf('>');
        int end = -1;
        if (colon > 0 && colon < rest.length() - 1) end = colon;
        if (gt > 0 && (end < 0 || gt < end)) end = gt;
        if (end > 0) {
            String name = rest.substring(0, end).trim();
            while (name.endsWith(">")) name = name.substring(0, name.length() - 1).trim();
            while (name.startsWith("[")) {
                int close = name.indexOf(']');
                if (close <= 0) break;
                name = name.substring(close + 1).trim();
            }
            return cleanSenderName(name);
        }
        return null;
    }

    private static String cleanSenderName(String name) {
        if (name == null) return null;
        name = name.trim();
        if (name.isEmpty() || name.length() > 16 || name.indexOf(' ') >= 0) return null;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_')) return null;
        }
        return name;
    }
}
