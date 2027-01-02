package com.leatherclient.bridge;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.StatusEffectSpriteManager;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Supplier;

// Capri yelled at me for rude comments, no more
// ~600 lines of reflection so one jar survives Mojang's rewrites. It works, leave it alone.
// DrawContext's rendering pipeline is the most-overhauled surface across MC versions (this mod
// already carried ad-hoc reflection for drawText/drawTexture before the bridge existed - moved
// in here verbatim). fill/drawItem/drawSprite/scissor are comparatively stable and just
// centralized, not reflective, since nothing has actually broken on them yet.
public class RenderCompat {

    private static Object liveMinecraft;
    private static Object liveHud;
    private static java.lang.reflect.Field statusEffectSpriteManagerField;
    private static Method statusEffectSpriteMethod;
    private static boolean statusEffectSpriteInit;

    public static boolean isLegacy() {
        return false;
    }

    // Only the 1.8.9 runtime calls Screen.render(int, int, float).
    public static DrawContext legacyDrawContext() {
        return null;
    }

    public static void setLiveMinecraft(Object minecraft) {
        liveMinecraft = minecraft;
    }

    public static void setLiveHud(Object hud) {
        liveHud = hud;
    }

    public static Object getMinecraft() {
        return liveMinecraft != null ? liveMinecraft : MinecraftClient.getInstance();
    }

    public static Object getPlayer(Object client) {
        return client instanceof MinecraftClient minecraft ? minecraft.player : null;
    }

    public static GameOptions getOptions(Object client) {
        return client instanceof MinecraftClient minecraft ? minecraft.options : null;
    }

    public static int getScaledWidth(Object client) {
        return client instanceof MinecraftClient minecraft ? minecraft.getWindow().getScaledWidth() : 0;
    }

    public static int getScaledHeight(Object client) {
        return client instanceof MinecraftClient minecraft ? minecraft.getWindow().getScaledHeight() : 0;
    }

    public static int getFps(Object client) {
        return client instanceof MinecraftClient minecraft ? minecraft.getCurrentFps() : 0;
    }

    public static void setWorldTime(Object client, long time) {
        if (!(client instanceof MinecraftClient mc) || mc.world == null) return;
        try {
            mc.world.getLevelProperties().setTimeOfDay(time);
        } catch (Throwable t) {
            try {
                mc.world.setTimeOfDay(time);
            } catch (Throwable ignored) {
            }
        }
    }

    public static double getFov(Object client) {
        GameOptions options = getOptions(client);
        return options == null ? 70.0 : options.getFov().getValue();
    }

    public static void setFov(Object client, double fov) {
        GameOptions options = getOptions(client);
        if (options != null) options.getFov().setValue((int) Math.round(fov));
    }

    public static int getPing(Object client, Object player) {
        if (!(client instanceof MinecraftClient minecraft) || minecraft.getNetworkHandler() == null
                || !(player instanceof net.minecraft.entity.player.PlayerEntity entity)) return 0;
        var entry = minecraft.getNetworkHandler().getPlayerListEntry(entity.getUuid());
        return entry == null ? 0 : entry.getLatency();
    }

    public static void openScreen(Object client, Object screen) {
        if (client instanceof MinecraftClient minecraft && screen instanceof Screen minecraftScreen) {
            minecraft.setScreen(minecraftScreen);
        }
    }

    public static int getStringWidth(Object renderer, String text) {
        return renderer instanceof TextRenderer textRenderer ? textRenderer.getWidth(text) : 0;
    }

    // Styled-Text width (carries a per-glyph font, e.g. Leather's Inter UI font) - needed so
    // layouts measure the same font they draw with, not the vanilla bitmap font's metrics.
    public static int getStringWidth(Object renderer, Text text) {
        return renderer instanceof TextRenderer textRenderer ? textRenderer.getWidth(text) : 0;
    }

    public static void enableScissor(DrawContext context, int x1, int y1, int x2, int y2) {
        scissorOn(context, x1, y1, x2, y2);
    }

    public static void disableScissor(DrawContext context) {
        scissorOff(context);
    }

    public static Sprite getStatusEffectSprite(Object client, StatusEffectInstance effect) {
        if (!(client instanceof MinecraftClient minecraft) || effect == null) return null;
        if (!statusEffectSpriteInit) resolveStatusEffectSprite(minecraft, effect.getEffectType());
        try {
            Object manager = statusEffectSpriteManagerField == null ? null : statusEffectSpriteManagerField.get(minecraft);
            return manager == null || statusEffectSpriteMethod == null
                    ? null : (Sprite) statusEffectSpriteMethod.invoke(manager, effect.getEffectType());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static synchronized void resolveStatusEffectSprite(MinecraftClient client, Object effectType) {
        if (statusEffectSpriteInit) return;
        statusEffectSpriteInit = true;
        for (Class<?> type = client.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                if (!StatusEffectSpriteManager.class.isAssignableFrom(field.getType())) continue;
                try { field.setAccessible(true); } catch (Throwable ignored) {}
                for (Method method : field.getType().getMethods()) {
                    if (method.getParameterCount() == 1 && method.getReturnType() == Sprite.class
                            && method.getParameterTypes()[0].isInstance(effectType)) {
                        statusEffectSpriteManagerField = field;
                        statusEffectSpriteMethod = method;
                        return;
                    }
                }
            }
        }
    }


    private static Method drawTextMethod;
    private static boolean drawTextUsesFloat;
    private static boolean drawTextUsesText;
    private static boolean drawTextInit = false;

    private static void initDrawText() {
        if (drawTextInit) return;
        drawTextInit = true;
        for (Method m : DrawContext.class.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 6) continue;
            if (p[0] != TextRenderer.class) continue;
            if (p[4] != int.class) continue;
            if (p[5] != boolean.class) continue;
            if (p[1] != String.class && !p[1].getName().contains("Text")) continue;
            if (p[2] != int.class && p[2] != float.class) continue;
            if (p[3] != int.class && p[3] != float.class) continue;

            if (drawTextMethod == null || p[1] == String.class) {
                drawTextMethod = m;
                drawTextUsesFloat = (p[2] == float.class);
                drawTextUsesText = (p[1] != String.class);
            }
        }
    }

    public static void drawText(DrawContext context, TextRenderer renderer, String text, int x, int y, int color, boolean shadow) {
        try {
            context.drawText(renderer, text, x, y, color, shadow); // native fast path for 1.21.1
        } catch (NoSuchMethodError e) {
            initDrawText();
            try {
                if (drawTextMethod != null) {
                    Object textArg = drawTextUsesText ? Text.literal(text) : (Object) text;
                    if (drawTextUsesFloat) {
                        drawTextMethod.invoke(context, renderer, textArg, (float) x, (float) y, color, shadow);
                    } else {
                        drawTextMethod.invoke(context, renderer, textArg, x, y, color, shadow);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // Separate from the String path above because the UI routes glyphs through a custom font by
    // setting each Text's Style; a String can't carry that. Native 1.21.1 overload first, then a
    // shape-matched reflective fallback (6 params, TextRenderer + a Text-typed arg) for runtimes
    // where that overload's descriptor shifted. Worst case is a no-draw, never a crash.
    private static Method drawTextObjMethod;
    private static boolean drawTextObjUsesFloat;
    private static boolean drawTextObjInit = false;

    private static void initDrawTextObj() {
        if (drawTextObjInit) return;
        drawTextObjInit = true;
        for (Method m : DrawContext.class.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 6) continue;
            if (p[0] != TextRenderer.class) continue;
            if (p[4] != int.class || p[5] != boolean.class) continue;
            if (p[1] == String.class || !Text.class.isAssignableFrom(p[1])) continue;
            if (p[2] != int.class && p[2] != float.class) continue;
            if (p[3] != int.class && p[3] != float.class) continue;
            drawTextObjMethod = m;
            drawTextObjUsesFloat = (p[2] == float.class);
            break;
        }
    }

    public static void drawText(DrawContext context, TextRenderer renderer, Text text, int x, int y, int color, boolean shadow) {
        try {
            context.drawText(renderer, text, x, y, color, shadow); // native fast path for 1.21.1
        } catch (NoSuchMethodError e) {
            initDrawTextObj();
            try {
                if (drawTextObjMethod != null) {
                    if (drawTextObjUsesFloat) {
                        drawTextObjMethod.invoke(context, renderer, text, (float) x, (float) y, color, shadow);
                    } else {
                        drawTextObjMethod.invoke(context, renderer, text, x, y, color, shadow);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }


    private static Method drawTextureMethod;
    private static boolean drawTextureInit = false;

    public static void drawTexture(DrawContext context, Identifier id, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight) {
        if (!drawTextureInit) {
            drawTextureInit = true;
            for (Method m : DrawContext.class.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().contains("drawTexture") || m.getName().startsWith("method_") || m.getName().equals("drawGuiTexture")) {
                    if (p.length == 9 && p[0] == Identifier.class) {
                        drawTextureMethod = m;
                        break;
                    }
                }
            }
        }

        try {
            if (drawTextureMethod != null) {
                Class<?>[] p = drawTextureMethod.getParameterTypes();
                Object xArg = p[1] == float.class ? (float) x : x;
                Object yArg = p[2] == float.class ? (float) y : y;
                Object uArg = p[3] == float.class ? (float) u : u;
                Object vArg = p[4] == float.class ? (float) v : v;
                Object wArg = p[5] == float.class ? (float) width : width;
                Object hArg = p[6] == float.class ? (float) height : height;
                Object twArg = p[7] == float.class ? (float) texWidth : texWidth;
                Object thArg = p[8] == float.class ? (float) texHeight : texHeight;
                drawTextureMethod.invoke(context, id, xArg, yArg, uArg, vArg, wArg, hArg, twArg, thArg);
            }
        } catch (Exception ignored) {
        }
    }


    // ---- Full-screen texture fill (per-screen background image) ----
    // 1.21.1 draws textures through DrawContext#drawTexture(Identifier,...); 1.21.11 requires a
    // RenderPipeline first arg and returns a Matrix3x2fStack instead of a MatrixStack. Resolve both
    // shapes at runtime and use the GUI_TEXTURED pipeline so callers don't depend on either version.
    private static Method fillTex9, fillTex10;
    private static Object fillPipeline;
    private static boolean fillTexInit = false;

    private static void initFillTexture() {
        if (fillTexInit) return;
        fillTexInit = true;
        for (Method m : DrawContext.class.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getReturnType() != void.class) continue;
            if (p.length == 9 && p[0] == Identifier.class) {
                if (p[1] == int.class && p[2] == int.class
                        && (p[3] == float.class || p[3] == int.class)
                        && (p[4] == float.class || p[4] == int.class)
                        && p[5] == int.class && p[6] == int.class && p[7] == int.class && p[8] == int.class) {
                    if (fillTex9 == null) fillTex9 = m;
                }
            } else if (p.length == 10 && p[1] == Identifier.class) {
                if (p[2] == int.class && p[3] == int.class
                        && (p[4] == float.class || p[4] == int.class)
                        && (p[5] == float.class || p[5] == int.class)
                        && p[6] == int.class && p[7] == int.class && p[8] == int.class && p[9] == int.class) {
                    fillTex10 = m;
                }
            }
        }
        if (fillTex10 != null) {
            try {
                Class<?> pipelines = Class.forName("net.minecraft.class_10799");
                java.lang.reflect.Field f = null;
                try {
                    f = pipelines.getDeclaredField("field_56883"); // RenderPipelines.GUI_TEXTURED
                } catch (NoSuchFieldException ignored) {
                }
                if (f == null) {
                    for (java.lang.reflect.Field cand : pipelines.getDeclaredFields()) {
                        if (java.lang.reflect.Modifier.isStatic(cand.getModifiers())
                                && cand.getType() == fillTex10.getParameterTypes()[0]) {
                            f = cand;
                            break;
                        }
                    }
                }
                if (f != null) {
                    f.setAccessible(true);
                    Object v = f.get(null);
                    if (v != null && fillTex10.getParameterTypes()[0].isInstance(v)) fillPipeline = v;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void invokeFillDraw(DrawContext context, Identifier id, int texW, int texH) throws Exception {
        if (fillTex10 != null && fillPipeline != null) {
            Class<?>[] p = fillTex10.getParameterTypes();
            fillTex10.invoke(context, fillPipeline, id, 0, 0,
                    p[4] == float.class ? (Object) Float.valueOf(0f) : (Object) Integer.valueOf(0),
                    p[5] == float.class ? (Object) Float.valueOf(0f) : (Object) Integer.valueOf(0),
                    texW, texH, texW, texH);
        } else if (fillTex9 != null) {
            Class<?>[] p = fillTex9.getParameterTypes();
            fillTex9.invoke(context, id, 0, 0,
                    p[3] == float.class ? (Object) Float.valueOf(0f) : (Object) Integer.valueOf(0),
                    p[4] == float.class ? (Object) Float.valueOf(0f) : (Object) Integer.valueOf(0),
                    texW, texH, texW, texH);
        }
    }

    public static void drawTextureFill(DrawContext context, Identifier id, int screenW, int screenH, int texW, int texH) {
        if (context == null || id == null || screenW <= 0 || screenH <= 0 || texW <= 0 || texH <= 0) return;
        initFillTexture();
        if (fillTex9 == null && (fillTex10 == null || fillPipeline == null)) return;
        Object matrices;
        try {
            Method gm = DrawContext.class.getMethod("method_51448"); // getMatrices()
            gm.setAccessible(true);
            matrices = gm.invoke(context);
        } catch (Throwable t) {
            return;
        }
        if (matrices == null) return;
        float sx = screenW / (float) texW, sy = screenH / (float) texH;
        boolean joml = matrices.getClass().getName().contains("Matrix3x2fStack");
        boolean pushed = false;
        try {
            if (joml) {
                matrices.getClass().getMethod("pushMatrix").invoke(matrices);
                pushed = true;
                matrices.getClass().getMethod("scale", float.class, float.class).invoke(matrices, sx, sy);
            } else {
                matrices.getClass().getMethod("method_22903").invoke(matrices); // push
                pushed = true;
                matrices.getClass().getMethod("method_22905", float.class, float.class, float.class).invoke(matrices, sx, sy, 1f);
            }
            invokeFillDraw(context, id, texW, texH);
        } catch (Throwable ignored) {
        } finally {
            if (pushed) {
                try {
                    if (joml) matrices.getClass().getMethod("popMatrix").invoke(matrices);
                    else matrices.getClass().getMethod("method_22909").invoke(matrices);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static NativeImageBackedTexture createTexture(NativeImage image) {
        try {
            for (Constructor<?> c : NativeImageBackedTexture.class.getConstructors()) {
                if (c.getParameterCount() == 1 && c.getParameterTypes()[0] == NativeImage.class) {
                    return uploadAndReturn((NativeImageBackedTexture) c.newInstance(image));
                }
            }
            for (Constructor<?> c : NativeImageBackedTexture.class.getConstructors()) {
                if (c.getParameterCount() == 2 && c.getParameterTypes()[0] == NativeImage.class && c.getParameterTypes()[1] == boolean.class) {
                    return uploadAndReturn((NativeImageBackedTexture) c.newInstance(image, false));
                }
            }
            // 1.21.11: the 1-arg NativeImage constructor is gone - textures now need a debug name
            // supplier too, as (Supplier<String>, NativeImage). Confirmed by decompiling the real
            // NativeImageBackedTexture.class rather than guessing (same class this project already
            // depends on for the create-from-NativeImage path, just with a name attached).
            for (Constructor<?> c : NativeImageBackedTexture.class.getConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length == 2 && p[0] == Supplier.class && p[1] == NativeImage.class) {
                    Supplier<String> nameSupplier = () -> "leathercompanion_dynamic_texture";
                    return uploadAndReturn((NativeImageBackedTexture) c.newInstance(nameSupplier, image));
                }
            }
            for (Constructor<?> c : NativeImageBackedTexture.class.getConstructors()) {
                if (c.getParameterCount() == 3 && c.getParameterTypes()[0] == int.class && c.getParameterTypes()[1] == int.class && c.getParameterTypes()[2] == boolean.class) {
                    NativeImageBackedTexture tex = (NativeImageBackedTexture) c.newInstance(image.getWidth(), image.getHeight(), false);
                    for (Method m : NativeImageBackedTexture.class.getMethods()) {
                        if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == NativeImage.class) {
                            m.invoke(tex, image);
                            break;
                        }
                    }
                    return uploadAndReturn(tex);
                }
            }
            System.out.println("[LeatherBridge] RenderCompat.createTexture found NO matching NativeImageBackedTexture constructor");
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] RenderCompat.createTexture threw: " + t);
        }
        return null;
    }

    // The old 1-arg NativeImage constructor uploaded to the GPU as part of construction. The new
    // (Supplier<String>, NativeImage) constructor might not (NativeImageBackedTexture has a
    // separate upload() method, suggesting upload became an explicit step) - a texture that's
    // correctly registered in Java bookkeeping but never actually uploaded would render as blank
    // regardless of its real pixel data, which matches what's been observed on 1.21.11. Calling
    // upload() explicitly here is a direct compiled call (not reflection-by-name), so it only
    // works if the method genuinely exists under this exact name on the Yarn mappings this
    // project compiles against - if it didn't, this wouldn't compile at all, catching a bad
    // assumption immediately rather than silently misbehaving at runtime.
    private static NativeImageBackedTexture uploadAndReturn(NativeImageBackedTexture tex) {
        try {
            tex.upload();
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] RenderCompat.createTexture: upload() threw (texture may still be blank): " + t);
        }
        return tex;
    }

    // getColor(int,int)/setColor(int,int,int) went from public to private on 1.21.11, in favor of
    // a new public getColorArgb/setColorArgb pair doing the same thing. First attempt at a fix
    // here looked these up reflectively BY NAME ("getColor"/"getColorArgb") - which broke 1.21.1
    // outright: remapJar rewrites actual bytecode method *references* (direct compiled calls,
    // like the rest of this codebase's non-reflective NativeImage/SkinTextures/etc. calls) from
    // Yarn names to stable intermediary IDs, but it can't touch a string literal sitting inside a
    // reflection call - at runtime the method is really named method_4315, not "getColor", so the
    // lookup found nothing, silently zeroed out every pixel, and every texture came out blank.
    // This is the exact string-vs-bytecode-reference trap TextCompat's withFont/withShadowColor
    // comments already document for with*-builder methods; turns out it applies to reflection on
    // ANY method looked up by name, not just those.
    //
    // Shape-matched by (int,int)->int for the getter, (int,int,int)->void for the setter, via
    // getDeclaredMethods() (not getMethods(), which skips private members and would miss getColor
    // entirely on 1.21.11) + setAccessible(true) to force it open regardless of visibility.
    //
    // getColor/getColorArgb (and their setter equivalents) share their exact shape, but picking
    // one of each independently isn't safe: on one real run this resolved getColorArgb for reads
    // and the legacy setColor for writes - if those two disagree on channel order (plausible given
    // one was explicitly renamed to spell out "Argb"), every pixel copied during cape formatting
    // comes out with scrambled color data. Rather than assume they're equivalent, actually verify:
    // round-trip a known test value through every get/set combination on a real pixel and keep the
    // first pair that reads back exactly what was written, restoring the original value after.
    private static Method getColorMethod;
    private static Method setColorMethod;
    private static boolean pixelInit = false;

    private static synchronized void resolvePixelMethods(NativeImage sample) {
        if (pixelInit) return;
        pixelInit = true;

        java.util.List<Method> getters = new java.util.ArrayList<>();
        java.util.List<Method> setters = new java.util.ArrayList<>();
        for (Method m : NativeImage.class.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getReturnType() == int.class && p.length == 2 && p[0] == int.class && p[1] == int.class) {
                m.setAccessible(true);
                getters.add(m);
            }
            if (m.getReturnType() == void.class && p.length == 3 && p[0] == int.class && p[1] == int.class && p[2] == int.class) {
                m.setAccessible(true);
                setters.add(m);
            }
        }
        if (getters.isEmpty() || setters.isEmpty()) {
            System.out.println("[LeatherBridge] RenderCompat.resolvePixelMethods found NO matching NativeImage accessor(s)");
            return;
        }

        Integer original = null;
        Method originalGetter = null;
        for (Method g : getters) {
            try {
                original = (Integer) g.invoke(sample, 0, 0);
                originalGetter = g;
                break;
            } catch (Throwable ignored) {
            }
        }

        final int TEST_COLOR = 0x12345678;
        outer:
        for (Method g : getters) {
            for (Method s : setters) {
                try {
                    s.invoke(sample, 0, 0, TEST_COLOR);
                    if ((int) g.invoke(sample, 0, 0) == TEST_COLOR) {
                        getColorMethod = g;
                        setColorMethod = s;
                        break outer;
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        if (getColorMethod == null || setColorMethod == null) {
            System.out.println("[LeatherBridge] RenderCompat.resolvePixelMethods: no get/set pair round-tripped cleanly - falling back to first match, colors may be wrong");
            getColorMethod = getters.get(0);
            setColorMethod = setters.get(0);
        }

        if (original != null) {
            try {
                setColorMethod.invoke(sample, 0, 0, original);
            } catch (Throwable ignored) {
                if (originalGetter != null) {
                    try {
                        setters.get(0).invoke(sample, 0, 0, original);
                    } catch (Throwable ignored2) {
                    }
                }
            }
        }
    }

    public static int getPixelColor(NativeImage image, int x, int y) {
        if (!pixelInit) resolvePixelMethods(image);
        try {
            return (int) getColorMethod.invoke(image, x, y);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setPixelColor(NativeImage image, int x, int y, int color) {
        if (!pixelInit) resolvePixelMethods(image);
        try {
            setColorMethod.invoke(image, x, y, color);
        } catch (Throwable ignored) {
        }
    }

    // VertexFormat.DrawMode itself moved/was removed as a nested class on 1.21.11 (crashed with
    // NoClassDefFoundError: VertexFormat$DrawMode, since RoundedUtil referenced it directly).
    // Instead of hardcoding where the draw-mode enum now lives, find whatever enum type
    // Tessellator.begin actually expects at runtime and pull "TRIANGLES" out of it directly.

    private static Method tessellatorBeginMethod;
    private static Object trianglesDrawMode;
    private static boolean tessellatorInit = false;

    private static void initTessellator() {
        if (tessellatorInit) return;
        tessellatorInit = true;
        for (Method m : Tessellator.class.getMethods()) {
            if (!m.getName().equals("begin")) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 2 && p[0].isEnum() && p[1] == VertexFormat.class) {
                for (Object c : p[0].getEnumConstants()) {
                    if (c.toString().equals("TRIANGLES")) {
                        tessellatorBeginMethod = m;
                        trianglesDrawMode = c;
                        break;
                    }
                }
                if (tessellatorBeginMethod != null) break;
            }
        }
    }

    // VertexFormats.POSITION_COLOR (the holder-class static field, not just the DrawMode enum)
    // also moved on 1.21.11 - a direct `getstatic` reference to it in mod code baked in whatever
    // owner class 1.21.1's mappings predicted, and that owner class no longer has the field on
    // 1.21.11 (NoSuchFieldError). Resolved fresh at runtime instead, so it tracks wherever the
    // field actually lives on whatever version is running.
    private static Object positionColorFormat;
    private static boolean formatInit = false;

    // yep yep yep thats coderot right there
    private static void initFormat() {
        if (formatInit) return;
        formatInit = true;
        try {
            Class<?> formats = Class.forName("net.minecraft.client.render.VertexFormats");
            try {
                positionColorFormat = formats.getField("POSITION_COLOR").get(null);
                return;
            } catch (NoSuchFieldException ignored) {
                // Field itself got renamed, not just moved - fall back to matching by shape:
                // any static VertexFormat field whose name mentions both position and color.
            }
            for (java.lang.reflect.Field f : formats.getFields()) {
                if (f.getType() == VertexFormat.class) {
                    String name = f.getName().toUpperCase();
                    if (name.contains("POSITION") && name.contains("COLOR") && !name.contains("TEXTURE")) {
                        positionColorFormat = f.get(null);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // Fully self-contained: resolves both the draw mode and the vertex format internally, so
    // callers never need to reference net.minecraft.client.render.VertexFormat(s) directly.
    public static BufferBuilder beginPositionColorTriangles(Tessellator tessellator) {
        initTessellator();
        initFormat();
        try {
            if (tessellatorBeginMethod != null && positionColorFormat != null) {
                return (BufferBuilder) tessellatorBeginMethod.invoke(tessellator, trianglesDrawMode, positionColorFormat);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }


    public static void fill(DrawContext context, int x1, int y1, int x2, int y2, int color) {
        context.fill(x1, y1, x2, y2, color);
    }

    public static void drawItem(DrawContext context, ItemStack stack, int x, int y) {
        context.drawItem(stack, x, y);
    }

    public static void drawItemInSlot(DrawContext context, TextRenderer renderer, ItemStack stack, int x, int y) {
        context.drawItemInSlot(renderer, stack, x, y);
    }

    public static void drawSprite(DrawContext context, int x, int y, int z, int width, int height, Sprite sprite) {
        context.drawSprite(x, y, z, width, height, sprite);
    }

    public static void scissorOn(DrawContext context, int x1, int y1, int x2, int y2) {
        context.enableScissor(x1, y1, x2, y2);
    }

    public static void scissorOff(DrawContext context) {
        context.disableScissor();
    }

    // RenderSystem.recordRenderCall(RenderCall) was the old way to get a background-thread task
    // (like finishing a downloaded texture) safely onto the render thread. Chasing an equivalent
    // through RenderSystem reflectively went through several dead ends: a lambda targeting
    // RenderCall directly threw NoClassDefFoundError (its intermediary ID shifted between
    // versions); the best shape-matched replacement, queueFencedTask(Runnable), turned out to be
    // real but threw "Close the existing render pass before performing additional commands" -
    // it's a different, fence-gated mechanism, not a drop-in replacement, and apparently doesn't
    // defer to a pass-safe point the way the old queue did.
    //
    // Sidestepping RenderSystem's internals entirely: Fabric API's ClientTickEvents.END_CLIENT_TICK
    // fires once per client tick, which by definition can't be in the middle of a render pass.
    // Unlike everything else this file reflects around, Fabric API's own classes are never
    // obfuscated or remapped - they're plain Java shipped as-is, so this is called directly, no
    // reflection needed, and won't be subject to the same churn between Minecraft versions.
    private static final java.util.Queue<Runnable> PENDING_TASKS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean tickHookRegistered = false;

    private static synchronized void ensureTickHook() {
        if (tickHookRegistered) return;
        tickHookRegistered = true;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Runnable task;
            while ((task = PENDING_TASKS.poll()) != null) {
                try {
                    task.run();
                } catch (Throwable t) {
                    System.out.println("[LeatherBridge] RenderCompat queued task threw: " + t);
                }
            }
        });
    }

    public static void registerTexture(net.minecraft.util.Identifier id, NativeImageBackedTexture texture) {
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
    }
    public static net.minecraft.util.Identifier textureIdentifier(String namespace, String path) {
        return net.minecraft.util.Identifier.of(namespace, path);
    }

    public static void recordRenderCall(Runnable task) {
        ensureTickHook();
        PENDING_TASKS.add(task);
    }
    public static long getWindowHandle(MinecraftClient client) {
        return client.getWindow() == null ? 0L : client.getWindow().getHandle();
    }
    public static String getClipboard(MinecraftClient client) {
        return client.keyboard.getClipboard();
    }
}
