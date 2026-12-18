package com.leatherclient.mod.util;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

// 26.x replaced "draw into the framebuffer at the end of the frame" with a GPU command-encoder
// pipeline: the GUI is extracted into a render state and submitted later, and the window is
// presented from the main render target's texture. NanoVG draws immediately with raw GL, so it
// can't join that pipeline directly any more.
//
// Instead NanoVG renders into its own render target (a GpuTexture + FBO owned here), which is then
// handed to the GUI extractor as a normal full-screen blit. Ordering, blending and backends are
// then the game's problem, not ours - we only need the OpenGL backend, which is why the launcher
// passes --graphicsBackend opengl for 26.x instances.
public final class NanoOverlay {
    private static GpuTexture texture;
    private static GpuTextureView textureView;
    private static int fbo = -1;
    private static int stencilBuffer = -1;
    private static int width, height;
    private static boolean unsupported;
    private static Boolean vulkan;
    public static volatile int drawCount;
    private static final boolean DEBUG = Boolean.getBoolean("leather.debug.overlay");
    private static boolean loggedFirstDraw;

    private NanoOverlay() {}

    public static boolean supported() {
        return !unsupported && !vulkanMode();
    }

    // 26.4 defaults to the Vulkan backend, but NanoVG is an OpenGL library and every raw GL call
    // here aborts the JVM on Vulkan ("No context is current"). Detect it once from the device
    // implementation and never touch GL in that mode - callers show a "switch to OpenGL" notice
    // instead.
    public static boolean vulkanMode() {
        if (vulkan == null) {
            try {
                // getDevice() returns the frontend wrapper on every backend, so ask the device
                // info which backend actually drives it.
                String backend = RenderSystem.getDevice().getDeviceInfo().backendName().toLowerCase(java.util.Locale.ROOT);
                vulkan = backend.contains("vulkan");
            } catch (Throwable t) {
                vulkan = false;
            }
        }
        return vulkan;
    }

    // Runs `draw` inside a NanoVG frame on the overlay target, then blits the result over the
    // whole GUI. `draw` is only called when NanoVG is actually usable.
    public static void drawOverlay(GuiGraphicsExtractor graphics, Runnable draw) {
        if (vulkanMode() || !NanoVgRenderer.available()) return;
        Minecraft minecraft = Minecraft.getInstance();
        int w = minecraft.getWindow().getWidth();
        int h = minecraft.getWindow().getHeight();
        if (w <= 0 || h <= 0) return;
        if (!ensure(w, h)) return;
        if (DEBUG && !loggedFirstDraw) {
            loggedFirstDraw = true;
            System.out.println("[LeatherCompanion] NanoOverlay drawing " + w + "x" + h + " fbo=" + fbo + " glError=" + GL11.glGetError());
        }

        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int[] previousViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL11.glViewport(0, 0, w, h);
        GL11.glClearColor(0f, 0f, 0f, 0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        try {
            NanoVgRenderer.begin();
            try {
                if (NanoVgRenderer.isOpen()) draw.run();
            } finally {
                NanoVgRenderer.end();
            }
        } catch (Throwable t) {
            System.out.println("[LeatherCompanion] NanoOverlay draw failed: " + t);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            GL11.glViewport(previousViewport[0], previousViewport[1], previousViewport[2], previousViewport[3]);
        }

        // v is flipped: NanoVG's FBO has its origin at the bottom-left, the GUI blit expects top-left.
        drawCount++;
        graphics.blit(textureView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
            0, 0, graphics.guiWidth(), graphics.guiHeight(), 0f, 1f, 1f, 0f);
    }

    private static boolean ensure(int w, int h) {
        if (unsupported || vulkanMode()) return false;
        if (texture != null && width == w && height == h) return true;
        try {
            int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            if (textureView != null) textureView.close();
            if (texture != null) texture.close();
            texture = RenderSystem.getDevice().createTexture("leather_nanovg",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, w, h, 1, 1);
            textureView = RenderSystem.getDevice().createTextureView(texture);
            int glId;
            try {
                // The OpenGL backend's texture class is package-private, so the GL id is read
                // reflectively - and a missing glId() is exactly how a non-OpenGL backend shows up.
                java.lang.reflect.Method glIdMethod = texture.getClass().getMethod("glId");
                glIdMethod.setAccessible(true);
                glId = (int) glIdMethod.invoke(texture);
            } catch (Throwable notGl) {
                unsupported = true;
                texture.close();
                texture = null;
                System.out.println("[LeatherCompanion] NanoOverlay disabled: not on the OpenGL backend "
                    + "(pass --graphicsBackend opengl to use the Leather UI)");
                return false;
            }
            if (fbo == -1) fbo = GL30.glGenFramebuffers();
            if (stencilBuffer == -1) stencilBuffer = GL30.glGenRenderbuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, glId, 0);
            // NanoVG's GL3 backend uses the stencil buffer for path anti-aliasing; without it every
            // fill/text draw silently produces nothing.
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencilBuffer);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, w, h);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                GL30.GL_RENDERBUFFER, stencilBuffer);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (DEBUG) System.out.println("[LeatherCompanion] NanoOverlay target " + w + "x" + h
                + " framebuffer status=" + status + (status == GL30.GL_FRAMEBUFFER_COMPLETE ? " (complete)" : " (INCOMPLETE)"));
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            width = w;
            height = h;
            return true;
        } catch (Throwable t) {
            unsupported = true;
            System.out.println("[LeatherCompanion] NanoOverlay unavailable: " + t);
            return false;
        }
    }
}
