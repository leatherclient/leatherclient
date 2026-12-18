package com.leatherclient.mod.util;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.hud.Toasts;

// One place that decides how an incoming message is shown, per the "Message alerts" setting:
// a top-right popup, a game-chat line, or both. Safe to call from any thread.
public final class MessageAlerts {
    private MessageAlerts() {}

    public static final int DCP_COLOR = 0xFF6EA8FF, LEATHER_COLOR = 0xFFFFB347;

    public static void incoming(String source, int tagColor, String name, String text, Runnable chatLine) {
        incoming(source, tagColor, name, text, null, null, null, chatLine);
    }

    // imageKey/imageUrl: a public avatar or icon; skin: a Minecraft username to show as a head (all optional).
    public static void incoming(String source, int tagColor, String name, String text, String imageKey, String imageUrl, String skin, Runnable chatLine) {
        incoming(source, tagColor, name, false, text, imageKey, imageUrl, skin, chatLine);
    }

    // offline: the sender is a cracked/offline account, shown with an [O] marker next to the name.
    public static void incoming(String source, int tagColor, String name, boolean offline, String text, String imageKey, String imageUrl, String skin, Runnable chatLine) {
        int mode = LeatherConfig.getMessageAlerts(); // 0 popup, 1 chat, 2 both
        if (mode != 1) Toasts.push(source, tagColor, name, offline, text, imageKey, imageUrl, skin);
        if (mode != 0 && chatLine != null) chatLine.run();
    }
}
