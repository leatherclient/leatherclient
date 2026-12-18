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

    // Real signed player chat comes through the 3-arg overload with a MessageIndicator, not
    // GuiMessageTag (that type doesn't exist on this or any addMessage overload) - the wrong
    // target meant this only ever matched the 1-arg system-message overload, never actual chat.
    @ModifyVariable(method = {
        "addClientSystemMessage(Lnet/minecraft/network/chat/Component;)V",
        "addPlayerMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V"
    }, at = @At("HEAD"), argsOnly = true, require = 0)
    private Component injectLeatherChatBadge(Component message) {
        String rawText = "";
        try {
            rawText = com.leatherclient.bridge.TextCompat.asString(message);
        } catch (Throwable t) {
            rawText = (message != null) ? message.toString() : "";
        }
        if (rawText == null || rawText.isEmpty()) return message;

        // Avoid double-prepending if the message already has the badge glyph
        if (rawText.contains(BADGE_CHAR)) return message;

        // Ignore system messages like join/leave or death messages
        if (rawText.endsWith("joined the game") || rawText.endsWith("left the game") || rawText.contains("was slain by") || rawText.contains("drowned")) {
            return message;
        }

        Minecraft mc = Minecraft.getInstance();
        String localPlayerName = (mc != null && mc.getUser() != null) ? mc.getUser().getName() : null;

        boolean isLeatherSender = false;
        String senderName = null;

        // Check local player (always using Leather Client when typing in chat)
        if (localPlayerName != null && !localPlayerName.isEmpty()) {
            if (rawText.contains("<" + localPlayerName + ">") || rawText.contains(localPlayerName + ":") || rawText.contains(localPlayerName + " >") || rawText.contains(localPlayerName + " >>")) {
                isLeatherSender = true;
                senderName = localPlayerName;
            }
        }

        // Check other registered Leather Network users in chat format
        if (!isLeatherSender) {
            String[] tokens = rawText.split("[<\\s>:]+");
            for (String token : tokens) {
                if (token.length() >= 3 && LeatherApi.isLeatherUser(token)) {
                    if (rawText.contains("<" + token + ">") || rawText.contains(token + ":") || rawText.contains(token + " >") || rawText.contains(token + " >>")) {
                        isLeatherSender = true;
                        senderName = token;
                        break;
                    }
                }
            }
        }

        if (!isLeatherSender) return message;

        com.leatherclient.mod.network.LeatherNetworkClient net = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
        return com.leatherclient.mod.util.BadgeText.prepend(message, senderName, net != null && net.isOfflineAccount(senderName));
    }
}
