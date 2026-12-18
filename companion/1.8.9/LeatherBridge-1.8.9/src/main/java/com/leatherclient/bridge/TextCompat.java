package com.leatherclient.bridge;

import net.minecraft.text.LiteralText;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

public class TextCompat {
    public static Text prependBadge(Text message) {
        // 1.8.9 has no per-component bitmap fonts; use a readable legacy badge.
        Text prefix = new LiteralText("\u00a76[Leather] \u00a7r");
        return prefix.append(message);
    }

    public static Text prependOfflineBadge(Text message) {
        return new LiteralText("\u00a7lO\u00a7r\u00a76[Leather]\u00a7r ").append(message);
    }

    public static void chatLine(String message) {
        RenderCompat.recordRenderCall(() -> {
            net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
            if (client.player != null) client.inGameHud.getChatHud().addMessage(new LiteralText(message));
        });
    }

    public static void notification(String title, String body) {
        chatLine("\u00a76\u00a7l[Leather] \u00a7f\u00a7l" + title + "\u00a7r\u00a77" + body);
    }

    public static MutableText literal(String text) {
        return new LiteralText(text != null ? text : "");
    }

    public static MutableText styled(String text, Object color, boolean bold) {
        return new LiteralText(text != null ? text : "");
    }

    public static MutableText withFont(Object text, Object font) {
        return text instanceof MutableText ? (MutableText) text : new LiteralText("");
    }

    public static MutableText withShadowColor(Object text, int argb) {
        return text instanceof MutableText ? (MutableText) text : new LiteralText("");
    }

    public static MutableText withClickEvent(Object text, Object clickEvent) {
        return text instanceof MutableText ? (MutableText) text : new LiteralText("");
    }

    public static MutableText withHoverEvent(Object text, Object hoverEvent) {
        return text instanceof MutableText ? (MutableText) text : new LiteralText("");
    }

    public static boolean supportsShadowColor() {
        return false;
    }

    public static Object runCommand(String command) {
        return null;
    }

    public static Object showText(Object text) {
        return null;
    }

    public static void addChatMessage(Object client, Object message) {
    }

    public static String asString(Object text) {
        if (text == null) return "";
        try {
            for (java.lang.reflect.Method m : text.getClass().getMethods()) {
                if (m.getParameterTypes().length == 0 && m.getReturnType() == String.class) {
                    String mName = m.getName().toLowerCase();
                    if (mName.equals("method_7471") || mName.equals("method_7472") || mName.equals("method_7473") ||
                        mName.equals("asunformattedstring") || mName.equals("asformattedstring") || mName.equals("computevalue") ||
                        mName.equals("getunformattedtext") || mName.equals("getformattedtext") || mName.equals("getstring") || mName.equals("asstring")) {
                        Object res = m.invoke(text);
                        if (res != null) {
                            String s = res.toString();
                            if (!s.isEmpty() && !s.startsWith("TextComponent{") && !s.startsWith("LiteralText{")) {
                                return s;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        String raw = text.toString();
        if (raw.contains("text='")) {
            int start = raw.indexOf("text='") + 6;
            int end = raw.indexOf("'", start);
            if (start >= 6 && end > start) {
                return raw.substring(start, end);
            }
        }
        return raw;
    }
}
