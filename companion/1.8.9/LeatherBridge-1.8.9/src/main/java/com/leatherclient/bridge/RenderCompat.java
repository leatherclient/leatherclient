package com.leatherclient.bridge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.texture.NativeImageBackedTexture;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class RenderCompat {

    public static net.minecraft.client.gui.DrawContext legacyDrawContext() {
        return new net.minecraft.client.gui.DrawContext();
    }

    private static final Queue<Runnable> PENDING_TASKS = new ConcurrentLinkedQueue<>();

    public static void openScreen(Object clientObj, Object screenObj) {
        if (clientObj instanceof MinecraftClient && screenObj instanceof Screen) {
            ((MinecraftClient) clientObj).openScreen((Screen) screenObj);
        }
    }

    private static Object cachedMinecraft = null;
    private static Object liveMinecraftInstance = null;
    private static Object liveHudInstance = null;
    private static Object livePlayerInstance = null;

    public static void setLiveMinecraft(Object mc) {
        if (mc != null && !mc.getClass().getName().startsWith("com.leatherclient.bridge") && !mc.getClass().getName().equals("net.minecraft.client.MinecraftClient")) {
            liveMinecraftInstance = mc;
            cachedMinecraft = mc;
        }
    }

    public static void setLiveHud(Object hud) {
        if (hud != null) {
            liveHudInstance = hud;
            try {
                for (Field f : hud.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object val = f.get(hud);
                    if (val != null && !val.getClass().getName().contains("com.leatherclient")) {
                        String vcn = val.getClass().getName();
                        if (vcn.contains("class_1600") || vcn.contains("Minecraft") || vcn.equals("ave")) {
                            setLiveMinecraft(val);
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void setLivePlayer(Object player) {
        if (player != null) {
            livePlayerInstance = player;
        }
    }

    public static Object getMinecraft() {
        return MinecraftClient.getInstance();
    }

    private static long lastDebugLog = 0;

    public static Object getPlayer(Object clientObj) {
        Object mc = liveMinecraftInstance != null ? liveMinecraftInstance : getMinecraft();
        if (mc == null) mc = clientObj;
        
        Object resolvedPlayer = null;

        if (mc != null && !mc.getClass().getName().startsWith("com.leatherclient.bridge")) {
            // 1. Try field_10310 (1.8.9 LegacyFabric Yarn Player on class_1600)
            try {
                Field f = EntityCompat.findField(mc.getClass(), "field_10310", "player", "thePlayer", "theplayer", "field_1724", "h");
                if (f != null) {
                    resolvedPlayer = f.get(mc);
                }
            } catch (Throwable ignored) {}

            // 2. Scan all fields on mc for 1.8.9 player types (class_518, class_988, bew)
            if (resolvedPlayer == null) {
                Class<?> cl = mc.getClass();
                while (cl != null && cl != Object.class) {
                    for (Field f : cl.getDeclaredFields()) {
                        try {
                            f.setAccessible(true);
                            Object val = f.get(mc);
                            if (val != null) {
                                String fType = f.getType().getName();
                                String vType = val.getClass().getName();
                                // Exclude class_524 (GameRenderer)
                                if (!fType.contains("524") && !vType.contains("524") &&
                                    (fType.contains("518") || fType.contains("988") || fType.contains("1637") ||
                                     fType.contains("ClientPlayer") || fType.contains("EntityPlayer") || fType.contains("PlayerEntity") || fType.equals("bew") ||
                                     vType.contains("518") || vType.contains("988") || vType.contains("1637") ||
                                     vType.contains("ClientPlayer") || vType.contains("EntityPlayer") || vType.contains("PlayerEntity") || vType.equals("bew"))) {
                                    resolvedPlayer = val;
                                    break;
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                    if (resolvedPlayer != null) break;
                    cl = cl.getSuperclass();
                }
            }
        }

        if (resolvedPlayer == null && liveHudInstance != null) {
            try {
                for (Field f : liveHudInstance.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object val = f.get(liveHudInstance);
                    if (val != null && !val.getClass().getName().startsWith("com.leatherclient")) {
                        String cn = val.getClass().getName();
                        if (!cn.contains("524") && (cn.contains("518") || cn.contains("988") || cn.contains("ClientPlayer") || cn.contains("class_1637") || cn.contains("EntityPlayer") || cn.equals("bew"))) {
                            resolvedPlayer = val;
                            break;
                        }
                        if (cn.contains("class_1600") || cn.contains("Minecraft") || cn.equals("ave")) {
                            Field fp = EntityCompat.findField(val.getClass(), "field_10310", "player", "theplayer", "thePlayer", "field_1724", "field_71439_g", "h");
                            if (fp != null) {
                                resolvedPlayer = fp.get(val);
                                if (resolvedPlayer != null) break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (resolvedPlayer == null && livePlayerInstance != null) {
            resolvedPlayer = livePlayerInstance;
        }

        long now = System.currentTimeMillis();
        if (now - lastDebugLog > 3000) {
            lastDebugLog = now;
            System.out.println("[LEATHER_DEBUG] mc=" + (mc != null ? mc.getClass().getName() : "null") +
                               " | liveHud=" + (liveHudInstance != null ? liveHudInstance.getClass().getName() : "null") +
                               " | player=" + (resolvedPlayer != null ? resolvedPlayer.getClass().getName() : "null"));
            if (resolvedPlayer != null) {
                System.out.println("[LEATHER_DEBUG] x=" + EntityCompat.getX(resolvedPlayer) +
                                   " y=" + EntityCompat.getY(resolvedPlayer) +
                                   " z=" + EntityCompat.getZ(resolvedPlayer) +
                                   " yaw=" + EntityCompat.getYaw(resolvedPlayer) +
                                   " armor=" + (EntityCompat.getPlayerArmor(resolvedPlayer) != null) +
                                   " potions=" + EntityCompat.getActivePotionStrings(resolvedPlayer).size());
            }
        }

        return resolvedPlayer;
    }

    public static int getPing(Object clientObj, Object playerObj) {
        Object mc = liveMinecraftInstance != null ? liveMinecraftInstance : getMinecraft();
        if (mc == null) mc = clientObj;
        if (playerObj == null) playerObj = getPlayer(mc);
        if (mc == null || playerObj == null) return 0;
        try {
            Object netHandler = null;
            Field fNet = EntityCompat.findField(mc.getClass(), "nethandler", "networkhandler", "field_1728", "field_71453_aa", "i");
            if (fNet != null) {
                netHandler = fNet.get(mc);
            }
            if (netHandler != null) {
                java.util.UUID uuid = null;
                for (java.lang.reflect.Method m : playerObj.getClass().getMethods()) {
                    if (m.getName().toLowerCase().contains("uuid") && m.getParameterTypes().length == 0) {
                        uuid = (java.util.UUID) m.invoke(playerObj);
                        break;
                    }
                }
                if (uuid != null) {
                    for (java.lang.reflect.Method m : netHandler.getClass().getMethods()) {
                        if (m.getParameterTypes().length == 1 && m.getParameterTypes()[0] == java.util.UUID.class) {
                            Object entry = m.invoke(netHandler, uuid);
                            if (entry != null) {
                                for (java.lang.reflect.Method em : entry.getClass().getMethods()) {
                                    if (em.getName().toLowerCase().contains("latency") || em.getName().toLowerCase().contains("responsetime") || em.getName().equals("method_2969")) {
                                        return ((Number) em.invoke(entry)).intValue();
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public static GameOptions getOptions(Object clientObj) {
        Object mc = getMinecraft();
        if (mc == null) mc = clientObj;
        if (mc == null) return null;
        try {
            if (mc instanceof MinecraftClient) {
                MinecraftClient realMc = (MinecraftClient) mc;
                if (realMc.options != null) return realMc.options;
            }
            Field f = EntityCompat.findField(mc.getClass(), "options", "gamesettings", "field_1690", "field_71474_y", "u");
            if (f != null) {
                Object opt = f.get(mc);
                if (opt instanceof GameOptions) return (GameOptions) opt;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static double getGamma(Object clientObj) {
        try {
            GameOptions opt = getOptions(clientObj);
            if (opt != null) {
                for (Field f : opt.getClass().getDeclaredFields()) {
                    if (f.getName().toLowerCase().contains("gamma")) {
                        f.setAccessible(true);
                        Object val = f.get(opt);
                        if (val instanceof Number) return ((Number) val).doubleValue();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 1.0;
    }

    public static void setGamma(Object clientObj, double value) {
        try {
            GameOptions opt = getOptions(clientObj);
            if (opt != null) {
                for (Field f : opt.getClass().getDeclaredFields()) {
                    if (f.getName().toLowerCase().contains("gamma")) {
                        f.setAccessible(true);
                        if (f.getType() == float.class) f.setFloat(opt, (float) value);
                        else if (f.getType() == double.class) f.setDouble(opt, value);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    public static double getFov(Object clientObj) {
        try {
            GameOptions opt = getOptions(clientObj);
            if (opt != null) {
                for (Field f : opt.getClass().getDeclaredFields()) {
                    if (f.getName().toLowerCase().contains("fov")) {
                        f.setAccessible(true);
                        Object val = f.get(opt);
                        if (val instanceof Number) return ((Number) val).doubleValue();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 70.0;
    }

    public static void setFov(Object clientObj, double value) {
        try {
            GameOptions opt = getOptions(clientObj);
            if (opt != null) {
                for (Field f : opt.getClass().getDeclaredFields()) {
                    if (f.getName().toLowerCase().contains("fov")) {
                        f.setAccessible(true);
                        if (f.getType() == float.class) f.setFloat(opt, (float) value);
                        else if (f.getType() == double.class) f.setDouble(opt, value);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    public static KeyBinding getKeyBinding(Object optionsObj, String translationKey) {
        if (optionsObj == null) return null;
        try {
            for (Field f : optionsObj.getClass().getDeclaredFields()) {
                if (KeyBinding.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    KeyBinding kb = (KeyBinding) f.get(optionsObj);
                    if (kb != null && translationKey.equalsIgnoreCase(kb.getTranslationKey())) {
                        return kb;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static int getScaleFactor() {
        try {
            int dw = org.lwjgl.opengl.Display.getWidth();
            int dh = org.lwjgl.opengl.Display.getHeight();
            int scale = 1;
            MinecraftClient client = MinecraftClient.getInstance();
            int maxScale = 1000;
            try {
                if (client != null) {
                    GameOptions opt = getOptions(client);
                    if (opt != null) {
                        for (Field f : opt.getClass().getDeclaredFields()) {
                            if (f.getName().toLowerCase().contains("guiscale")) {
                                f.setAccessible(true);
                                int gs = f.getInt(opt);
                                if (gs > 0) maxScale = gs;
                                break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}

            while (scale < maxScale && dw / (scale + 1) >= 320 && dh / (scale + 1) >= 240) {
                scale++;
            }
            return scale;
        } catch (Throwable t) {
            return 2;
        }
    }

    public static int getScaledWidth(Object clientObj) {
        try {
            int dw = org.lwjgl.opengl.Display.getWidth();
            int sf = getScaleFactor();
            return (int) Math.ceil((double) dw / sf);
        } catch (Throwable t) {
            return 854;
        }
    }

    public static int getScaledHeight(Object clientObj) {
        try {
            int dh = org.lwjgl.opengl.Display.getHeight();
            int sf = getScaleFactor();
            return (int) Math.ceil((double) dh / sf);
        } catch (Throwable t) {
            return 480;
        }
    }

    public static int getFps(Object clientObj) {
        try {
            return MinecraftClient.getCurrentFps();
        } catch (Throwable t) {
            return 60;
        }
    }

    public static int getStringWidth(Object rendererObj, String text) {
        if (rendererObj instanceof TextRenderer) {
            return ((TextRenderer) rendererObj).getStringWidth(text != null ? text : "");
        }
        return text != null ? text.length() * 6 : 0;
    }

    public static void drawText(Object context, Object renderer, String text, int x, int y, int color, boolean shadow) {
        if (text == null) return;
        TextRenderer fr = (renderer instanceof TextRenderer) ? (TextRenderer) renderer : null;
        if (fr == null) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.textRenderer != null) fr = mc.textRenderer;
        }
        if (fr == null) return;

        try {
            if (shadow) {
                fr.drawWithShadow(text, (float) x, (float) y, color);
            } else {
                fr.draw(text, x, y, color);
            }
        } catch (Throwable t) {
            try {
                for (java.lang.reflect.Method m : fr.getClass().getMethods()) {
                    String mName = m.getName().toLowerCase();
                    if (shadow && (mName.contains("shadow") || mName.equals("method_956"))) {
                        if (m.getParameterTypes().length == 4) {
                            m.invoke(fr, text, (float) x, (float) y, color);
                            return;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void drawTexture(Object context, Object id, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight) {
        DrawableHelper.drawTexture(x, y, (float) u, (float) v, width, height, texWidth, texHeight);
    }

    public static void drawItem(Object context, Object stack, int x, int y) {}
    public static void drawItemInSlot(Object context, Object renderer, Object stack, int x, int y) {}

    public static void fill(Object context, int x1, int y1, int x2, int y2, int color) {
        DrawableHelper.fill(x1, y1, x2, y2, color);
    }

    public static void enableScissor(Object context, int x1, int y1, int x2, int y2) {
        scissorOn(context, x1, y1, x2, y2);
    }

    public static void disableScissor(Object context) {
        scissorOff(context);
    }

    public static void scissorOn(Object context, int x1, int y1, int x2, int y2) {
        try {
            int displayWidth = org.lwjgl.opengl.Display.getWidth();
            int displayHeight = org.lwjgl.opengl.Display.getHeight();

            MinecraftClient client = MinecraftClient.getInstance();
            int screenWidth = 0;
            int screenHeight = 0;
            if (client != null && client.currentScreen != null) {
                screenWidth = client.currentScreen.width;
                screenHeight = client.currentScreen.height;
            }
            if (screenWidth <= 0 || screenHeight <= 0) {
                screenWidth = Math.max(1, displayWidth / 2);
                screenHeight = Math.max(1, displayHeight / 2);
            }

            double scaleX = (double) displayWidth / screenWidth;
            double scaleY = (double) displayHeight / screenHeight;

            int sx = (int) Math.round(x1 * scaleX);
            int sy = (int) Math.round(displayHeight - (y2 * scaleY));
            int sw = (int) Math.max(0, Math.round((x2 - x1) * scaleX));
            int sh = (int) Math.max(0, Math.round((y2 - y1) * scaleY));

            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            org.lwjgl.opengl.GL11.glScissor(sx, sy, sw, sh);
        } catch (Throwable ignored) {
        }
    }

    public static void scissorOff(Object context) {
        try {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
        } catch (Throwable ignored) {
        }
    }

    public static BufferBuilder beginPositionColorTriangles(Object tessellator) {
        if (tessellator instanceof Tessellator) {
            return ((Tessellator) tessellator).getBuffer();
        }
        return Tessellator.getInstance().getBuffer();
    }

    public static NativeImageBackedTexture createTexture(Object image) {
        return new NativeImageBackedTexture(((net.minecraft.client.texture.NativeImage) image).getBufferedImage());
    }
    public static int getPixelColor(Object image, int x, int y) {
        return ((net.minecraft.client.texture.NativeImage) image).getBufferedImage().getRGB(x, y);
    }
    public static void setPixelColor(Object image, int x, int y, int color) {
        ((net.minecraft.client.texture.NativeImage) image).getBufferedImage().setRGB(x, y, color);
    }
    public static void registerTexture(net.minecraft.util.Identifier id, NativeImageBackedTexture texture) {
        MinecraftClient.getInstance().getTextureManager().loadTexture(id, texture);
    }
    public static net.minecraft.util.Identifier textureIdentifier(String namespace, String path) {
        return new net.minecraft.util.Identifier(namespace, path);
    }

    public static void recordRenderCall(Runnable task) {
        PENDING_TASKS.add(task);
    }
    public static long getWindowHandle(MinecraftClient client) { return 0L; }
    public static String getClipboard(MinecraftClient client) {
        return Screen.getClipboard();
    }

    public static void runPendingRenderCalls() {
        Runnable task;
        while ((task = PENDING_TASKS.poll()) != null) {
            try {
                task.run();
            } catch (Throwable error) {
                System.err.println("[LeatherBridge] Texture upload failed: " + error);
            }
        }
    }
}
