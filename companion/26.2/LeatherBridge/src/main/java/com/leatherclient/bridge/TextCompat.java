package com.leatherclient.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

// ClickEvent/HoverEvent moved from plain (Action, value) constructors to sealed interfaces with
// per-action record subtypes (ClickEvent.RunCommand, HoverEvent.ShowText, etc.) around 1.21.5 -
// flagged as the highest-risk text API in the mod, and LeatherNetworkClient was still using the
// old constructor shape directly when this was found. Construction goes through reflection so
// one compiled jar handles either shape; the ClickEvent/HoverEvent return types themselves are
// still safe to keep typed since we never `new` them directly, only reflect and cast.
public class TextCompat {
    public static Component prependBadge(Component message) {
        return prependBadge(message, (String) null);
    }

    public static Component prependBadge(Component message, String badgeType) {
        int color = "dev".equals(badgeType) ? 0x22C55E : "plus".equals(badgeType) ? 0xDAA520 : 0x141418;
        return prependBadge(message, color);
    }

    public static Component prependBadge(Component message, int color) {
        Identifier font = RenderCompat.textureIdentifier("leathercompanion", "badge_dynamic");
        MutableComponent fill = withShadowColor(withFont(Component.literal("\uE002"), font), 0);
        fill.setStyle(fill.getStyle().withColor(color & 0xFFFFFF));
        return Component.empty().append(fill).append(Component.literal(" ")).append(message);
    }

    public static Component prependOfflineBadge(Component message) {
        return prependOfflineBadge(message, (String) null);
    }

    public static Component prependOfflineBadge(Component message, String badgeType) {
        int color = "dev".equals(badgeType) ? 0x22C55E : "plus".equals(badgeType) ? 0xDAA520 : 0x141418;
        return Component.empty().append(styled("O", ChatFormatting.WHITE, true)).append(prependBadge(message, color));
    }

    public static Component prependOfflineBadge(Component message, int color) {
        return Component.empty().append(styled("O", ChatFormatting.WHITE, true)).append(prependBadge(message, color));
    }

    public static void chatLine(String message) {
        RenderCompat.recordRenderCall(() -> addChatMessage(Minecraft.getInstance(), Component.literal(message)));
    }

    public static void notification(String title, String body) {
        RenderCompat.recordRenderCall(() -> {
            MutableComponent message = styled("[Leather] ", ChatFormatting.GOLD, true);
            message.append(styled(title, ChatFormatting.WHITE, true));
            message.append(styled(body, ChatFormatting.GRAY, false));
            addChatMessage(Minecraft.getInstance(), message);
        });
    }

    public static String asString(Object text) {
        return text instanceof Component minecraftText ? minecraftText.getString() : String.valueOf(text);
    }

    public static MutableComponent literal(String text) {
        return Component.literal(text);
    }

    public static MutableComponent styled(String text, ChatFormatting color, boolean bold) {
        return Component.literal(text).setStyle(Style.EMPTY.withColor(color).withBold(bold));
    }

    public static ClickEvent runCommand(String command) {
        return (ClickEvent) buildEvent(ClickEvent.class, "RunCommand", "RUN_COMMAND", command);
    }

    public static HoverEvent showText(Component text) {
        return (HoverEvent) buildEvent(HoverEvent.class, "ShowText", "SHOW_TEXT", text);
    }

    // Style.withFont(Identifier) crashed with NoSuchMethodError on 1.21.11 - and searching by the
    // Yarn name "withFont" turned out to never work on ANY version, including 1.21.1: builder
    // methods like withFont/withClickEvent/withHoverEvent get renamed to method_NNNNN by Loom's
    // remap step (only genuine record-component accessors like font()/color()/bold() keep their
    // real names in the shipped runtime classes, confirmed by inspecting the actual compiled
    // class file). Matching by parameter shape (single Identifier-compatible arg returning Style)
    // instead of by name is what RenderCompat already does for exactly this reason - see
    // applyEvent() below, which had the identical bug and is fixed the same way.
    //
    // On 1.21.11 that shape match still comes back empty though: Style.font's type changed from
    // a bare Identifier to a StyleSpriteSource wrapper (part of a new inline-sprite-in-text
    // feature), so withFont(Identifier) doesn't exist there at all anymore - only
    // withFont(StyleSpriteSource). With no font style ever applied, the badge's private-use
    // codepoint falls back to the default font's unicode provider, which has no page for it and
    // renders the engine's literal missing-texture sprite - the "black-and-purple cube" bug.
    // The fallback below finds that new method and builds the wrapper via
    // EntityCompat.findSiblingCtor (same trick used there for SkinTextures' equivalent
    // texture-wrapper change). Resolved once and cached - this runs every render frame for every
    // visible Leather user's nametag, and Style's method shape never changes mid-JVM.
    private static Method fontMethod;
    private static Constructor<?> fontWrapperCtor;
    private static boolean fontInit = false;

    public static MutableComponent withFont(MutableComponent text, Identifier font) {
        if (!fontInit) resolveFontMethod(font);
        if (fontMethod == null) return text;
        try {
            Object arg = fontWrapperCtor != null ? fontWrapperCtor.newInstance(font) : font;
            return text.setStyle((Style) fontMethod.invoke(text.getStyle(), arg));
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] TextCompat.withFont threw: " + t);
        }
        return text;
    }

    private static synchronized void resolveFontMethod(Identifier font) {
        if (fontInit) return;
        fontInit = true;
        try {
            for (Method m : Style.class.getMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                if (m.getReturnType() == Style.class && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(font)) {
                    fontMethod = m;
                    return;
                }
            }
            for (Method m : Style.class.getMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                if (m.getReturnType() != Style.class || m.getParameterCount() != 1) continue;
                Class<?> sourceType = m.getParameterTypes()[0];
                if (sourceType.isInstance(font)) continue;
                Constructor<?> ctor = EntityCompat.findSiblingCtor(sourceType, font);
                if (ctor == null) continue;
                fontMethod = m;
                fontWrapperCtor = ctor;
                return;
            }
            System.out.println("[LeatherBridge] TextCompat.withFont found NO matching method on Style");
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] TextCompat.withFont threw during resolve: " + t);
        }
    }

    // Disables the drop-shadow pass for just this component (0 = fully transparent shadow
    // color) - vanilla nametag/tab-list text always draws with a shadow, which is invisible for
    // normal thin letter strokes but shows as an ugly offset double-image for a solid-color icon
    // glyph like the badge.
    //
    // Style actually has TWO (int) -> Style methods: withColor(int) and withShadowColor(int) -
    // not ambiguous by name at the source level, but at runtime both are just obfuscated
    // method_NNNNN with identical shape, and Class.getMethods() order isn't guaranteed to put
    // the right one first. Picking the wrong one silently calls withColor(0) instead - tinting
    // the glyph itself near-black while leaving the real shadow color untouched, which is exactly
    // the "ghosted black blob" bug. Fixed by invoking each candidate and verifying the result
    // round-trips through getShadowColor() before trusting it, instead of taking the first shape
    // match on faith. Also resolved once and cached - same per-frame hot path as withFont above.
    private static Method shadowColorMethod;
    private static boolean shadowColorInit = false;

    public static MutableComponent withShadowColor(MutableComponent text, int argb) {
        if (!shadowColorInit) resolveShadowColorMethod(argb);
        if (shadowColorMethod == null) return text;
        try {
            return text.setStyle((Style) shadowColorMethod.invoke(text.getStyle(), argb));
        } catch (Throwable ignored) {
        }
        return text;
    }

    // Whether withShadowColor() can actually do anything on this version. Callers that need a
    // truly shadow-free result where withShadowColor is a silent no-op (pre-1.21.4ish, where the
    // feature doesn't exist in Style at all) can use this to fall back to a different technique
    // instead of just accepting the shadow.
    public static boolean supportsShadowColor() {
        if (!shadowColorInit) resolveShadowColorMethod(0);
        return shadowColorMethod != null;
    }

    private static synchronized void resolveShadowColorMethod(int argb) {
        if (shadowColorInit) return;
        shadowColorInit = true;
        try {
            Method getShadowColor = null;
            for (Method m : Style.class.getMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0 && m.getReturnType() == Integer.class) {
                    getShadowColor = m;
                    break;
                }
            }
            if (getShadowColor == null) {
                // Per-component shadow color plain doesn't exist pre-1.21.4ish (confirmed absent
                // on 1.21.1 by decompiling the real Style.class - no getShadowColor() at all, only
                // the unrelated withColor(int)). Without the getter to verify against, blindly
                // taking the first (int)->Style match would silently call withColor(int) instead -
                // tinting the glyph black while leaving its real shadow fully on, which is worse
                // than just leaving the shadow alone. No-op is the honest outcome on those versions.
                System.out.println("[LeatherBridge] TextCompat.withShadowColor: Style has no getShadowColor() on this version - shadow suppression unsupported here, leaving shadow as-is");
                return;
            }

            Style base = Style.EMPTY;
            for (Method m : Style.class.getMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                if (m.getReturnType() != Style.class || m.getParameterTypes().length != 1 || m.getParameterTypes()[0] != int.class) continue;

                Style candidate = (Style) m.invoke(base, argb);
                Object result = getShadowColor.invoke(candidate);
                if (!(result instanceof Integer i) || i != argb) continue;
                shadowColorMethod = m;
                return;
            }
            System.out.println("[LeatherBridge] TextCompat.withShadowColor found NO matching method on Style");
        } catch (Throwable ignored) {
        }
    }

    public static MutableComponent withClickEvent(MutableComponent text, ClickEvent clickEvent) {
        return text.setStyle(applyEvent(text.getStyle(), clickEvent));
    }

    public static MutableComponent withHoverEvent(MutableComponent text, HoverEvent hoverEvent) {
        return text.setStyle(applyEvent(text.getStyle(), hoverEvent));
    }

    public static void addChatMessage(Minecraft client, Component message) {
        if (client.player == null) return;
        client.gui.hud.getChat().addClientSystemMessage(message);
    }

    // Old shape: a concrete class with a (Action enum, value) constructor.
    // New shape: a sealed interface with per-action record subtypes taking just the value.
    private static Object buildEvent(Class<?> eventClass, String recordName, String actionName, Object value) {
        try {
            if (eventClass.isInterface()) {
                for (Class<?> nested : eventClass.getDeclaredClasses()) {
                    if (nested.getSimpleName().equals(recordName)) {
                        for (Constructor<?> c : nested.getConstructors()) {
                            if (c.getParameterCount() == 1 && c.getParameterTypes()[0].isInstance(value)) {
                                return c.newInstance(value);
                            }
                        }
                    }
                }
            } else {
                for (Constructor<?> c : eventClass.getConstructors()) {
                    Class<?>[] p = c.getParameterTypes();
                    if (p.length == 2 && p[1].isInstance(value)) {
                        Object action = enumConstant(p[0], actionName);
                        if (action != null) return c.newInstance(action, value);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // Matches by shape (single arg whose type is an instance-match for the event, returning
    // Style) rather than by name - ClickEvent and HoverEvent are distinct types so there's no
    // ambiguity between the two methods this is used for.
    private static Style applyEvent(Style style, Object event) {
        if (event == null) return style;
        try {
            for (Method m : Style.class.getMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                if (m.getReturnType() == Style.class && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(event)) {
                    return (Style) m.invoke(style, event);
                }
            }
        } catch (Throwable ignored) {
        }
        return style;
    }

    private static Object enumConstant(Class<?> enumClass, String name) {
        if (!enumClass.isEnum()) return null;
        for (Object c : enumClass.getEnumConstants()) {
            if (name.equals(c.toString())) return c;
        }
        return null;
    }
}
