package com.leatherclient.bridge;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;


// 26.x replaced DrawContext with GuiGraphicsExtractor (the GUI render-state extractor), so this
// layer now targets one concrete API instead of shape-matching several. Everything is a direct
// call - no reflection - except where a value genuinely has to be probed (none currently).
public class RenderCompat {

    private static Object liveMinecraft;
    private static Object liveHud;

    public static boolean isLegacy() {
        return false;
    }

    // Only the 1.8.9 runtime calls Screen.render(int, int, float).
    public static GuiGraphicsExtractor legacyDrawContext() {
        return null;
    }

    public static void setLiveMinecraft(Object minecraft) {
        liveMinecraft = minecraft;
    }

    public static void setLiveHud(Object hud) {
        liveHud = hud;
    }

    public static Object getMinecraft() {
        return liveMinecraft != null ? liveMinecraft : Minecraft.getInstance();
    }

    public static Object getPlayer(Object client) {
        return client instanceof Minecraft minecraft ? minecraft.player : null;
    }

    public static Options getOptions(Object client) {
        return client instanceof Minecraft minecraft ? minecraft.options : null;
    }

    public static int getScaledWidth(Object client) {
        return client instanceof Minecraft minecraft ? minecraft.getWindow().getGuiScaledWidth() : 0;
    }

    public static int getScaledHeight(Object client) {
        return client instanceof Minecraft minecraft ? minecraft.getWindow().getGuiScaledHeight() : 0;
    }

    public static int getFps(Object client) {
        return client instanceof Minecraft minecraft ? minecraft.getFps() : 0;
    }

    private static java.lang.reflect.Field clockTicksField;

    public static void setWorldTime(Object client, long time) {
        if (!(client instanceof Minecraft mc) || mc.level == null) return;
        try {
            java.util.Optional<? extends net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock>> holder =
                mc.level.registryAccess().get(net.minecraft.world.clock.WorldClocks.OVERWORLD);
            if (holder.isEmpty()) return;
            Object instance = mc.level.clockManager().getInstance(holder.get());
            if (clockTicksField == null) {
                clockTicksField = instance.getClass().getDeclaredField("totalTicks");
                clockTicksField.setAccessible(true);
            }
            clockTicksField.setLong(instance, time);
            mc.level.environmentAttributes().invalidateTickCache();
        } catch (Throwable ignored) {
        }
    }

    public static double getFov(Object client) {
        Options options = getOptions(client);
        return options == null ? 70.0 : options.fov().get();
    }

    public static void setFov(Object client, double fov) {
        Options options = getOptions(client);
        if (options != null) options.fov().set((int) Math.round(fov));
    }

    public static int getPing(Object client, Object player) {
        if (!(client instanceof Minecraft minecraft) || minecraft.getConnection() == null
                || !(player instanceof net.minecraft.world.entity.player.Player entity)) return 0;
        PlayerInfo entry = minecraft.getConnection().getPlayerInfo(entity.getUUID());
        return entry == null ? 0 : entry.getLatency();
    }

    public static void openScreen(Object client, Object screen) {
        if (client instanceof Minecraft minecraft && screen instanceof Screen minecraftScreen) {
            minecraft.gui.setScreen(minecraftScreen);
        }
    }

    public static int getStringWidth(Object renderer, String text) {
        return renderer instanceof Font font ? font.width(text) : 0;
    }

    // Styled-Component width (carries a per-glyph font, e.g. Leather's Inter UI font) - needed so
    // layouts measure the same font they draw with, not the vanilla bitmap font's metrics.
    public static int getStringWidth(Object renderer, Component text) {
        return renderer instanceof Font font ? font.width(text) : 0;
    }

    public static void enableScissor(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2) {
        scissorOn(context, x1, y1, x2, y2);
    }

    public static void disableScissor(GuiGraphicsExtractor context) {
        scissorOff(context);
    }

    public static Identifier getStatusEffectSpriteId(Object client, MobEffectInstance effect) {
        if (effect == null) return null;
        try {
            return Hud.getMobEffectSprite(effect.getEffect());
        } catch (Throwable ignored) {
            return null;
        }
    }

    // text

    public static void drawText(GuiGraphicsExtractor context, Font renderer, String text, int x, int y, int color, boolean shadow) {
        context.text(renderer, text, x, y, color, shadow);
    }

    public static void drawText(GuiGraphicsExtractor context, Font renderer, Component text, int x, int y, int color, boolean shadow) {
        context.text(renderer, text, x, y, color, shadow);
    }

    // textures

    public static void drawTexture(GuiGraphicsExtractor context, Identifier id, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight) {
        context.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, id, x, y, (float) u, (float) v, width, height, texWidth, texHeight);
    }

    // 26.4 has no DynamicTexture: textures are registered as providers that the TextureManager
    // uploads (and re-uploads on a resource reload). The NativeImage is the payload, so
    // createTexture just hands it back and registerTexture installs the provider.
    public static NativeImage createTexture(NativeImage image) {
        return image;
    }

    private static final class ImageTextureProvider implements TextureProvider<TextureContents, TextureResources> {
        private final int width;
        private final int height;
        private final int[] pixelsAbgr;

        ImageTextureProvider(NativeImage image) {
            this.width = image.getWidth();
            this.height = image.getHeight();
            this.pixelsAbgr = image.getPixelsABGR();
        }

        // A fresh image each time: TextureContents.close() (and so a reload) closes the one it
        // was given, so the provider can't hand out a shared instance.
        private NativeImage toImage() {
            NativeImage image = new NativeImage(width, height, true);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    image.setPixelABGR(x, y, pixelsAbgr[y * width + x]);
                }
            }
            return image;
        }

        @Override
        public TextureContents prepareState(ResourceManager resourceManager, Identifier id) {
            return new TextureContents(toImage(), new TextureMetadataSection(true, true, MipmapStrategy.AUTO, 0f));
        }

        @Override
        public TextureContents missingState() {
            return TextureContents.createMissing();
        }

        @Override
        public TextureResources createTexture(TextureContents contents, Identifier id) {
            com.mojang.renderpearl.api.textures.GpuSampler sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache()
                .getSampler(com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
                    com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
                    com.mojang.renderpearl.api.textures.FilterMode.LINEAR,
                    com.mojang.renderpearl.api.textures.FilterMode.LINEAR, false);
            return TextureResources.from2dImage(() -> "leather:" + id, contents.image(), sampler);
        }

        @Override
        public void dumpContents(Identifier id, java.nio.file.Path path, TextureResources texture) {
        }

        @Override
        public void releaseTexture(TextureResources texture) {
            texture.close();
        }
    }

    // NativeImage per-pixel access
    // 26.x exposes getPixel/setPixel (ARGB). Kept behind helpers so callers don't care.

    public static int getPixelColor(NativeImage image, int x, int y) {
        try {
            return image.getPixel(x, y);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setPixelColor(NativeImage image, int x, int y, int color) {
        try {
            image.setPixel(x, y, color);
        } catch (Throwable ignored) {
        }
    }

    // stable GUI helpers

    public static void drawTextureFill(GuiGraphicsExtractor context, Identifier id, int screenW, int screenH, int texW, int texH) {
        if (context == null || id == null || screenW <= 0 || screenH <= 0 || texW <= 0 || texH <= 0) return;
        context.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, id, 0, 0, 0f, 0f, screenW, screenH, texW, texH, texW, texH);
    }

    public static void fill(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, int color) {
        context.fill(x1, y1, x2, y2, color);
    }

    public static void drawItem(GuiGraphicsExtractor context, ItemStack stack, int x, int y) {
        context.item(stack, x, y);
    }

    public static void drawItemInSlot(GuiGraphicsExtractor context, Font renderer, ItemStack stack, int x, int y) {
        context.itemDecorations(renderer, stack, x, y);
    }

    public static void drawSprite(GuiGraphicsExtractor context, int x, int y, int z, int width, int height, TextureAtlasSprite sprite) {
        if (sprite == null) return;
        context.blitSprite(net.minecraft.client.gui.GuiPipeline.TEXTURED, sprite, x, y, width, height);
    }

    public static void drawSpriteId(GuiGraphicsExtractor context, Identifier sprite, int x, int y, int width, int height) {
        if (sprite == null) return;
        context.blitSprite(net.minecraft.client.gui.GuiPipeline.TEXTURED, sprite, x, y, width, height);
    }

    public static void scissorOn(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2) {
        context.enableScissor(x1, y1, x2, y2);
    }

    public static void scissorOff(GuiGraphicsExtractor context) {
        context.disableScissor();
    }

    // deferred-to-safe-point task queue
    // ClientTickEvents.END_CLIENT_TICK fires between frames, so it can't be inside a render pass -
    // that is where background-thread work (finishing a downloaded texture) gets applied.
    private static final java.util.Queue<Runnable> PENDING_TASKS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean tickHookRegistered = false;

    private static synchronized void ensureTickHook() {
        if (tickHookRegistered) return;
        tickHookRegistered = true;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> drainPending());
    }

    private static void drainPending() {
        Runnable task;
        while ((task = PENDING_TASKS.poll()) != null) {
            try {
                task.run();
            } catch (Throwable t) {
                System.out.println("[LeatherBridge] RenderCompat queued task threw: " + t);
            }
        }
    }

    public static void runPendingRenderCalls() {
        drainPending();
    }

    public static void registerTexture(Identifier id, NativeImage image) {
        if (image == null) return;
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ImageTextureProvider(image));
    }

    public static Identifier textureIdentifier(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    public static void recordRenderCall(Runnable task) {
        ensureTickHook();
        PENDING_TASKS.add(task);
    }

    public static long getWindowHandle(Minecraft client) {
        return client.getWindow() == null ? 0L : client.getWindow().handle();
    }

    public static String getClipboard(Minecraft client) {
        return client.keyboardHandler.getClipboard();
    }
}
