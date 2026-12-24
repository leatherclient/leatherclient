package com.leatherclient.mod.util;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Method;

// 26.x replaced "draw into the framebuffer at the end of the frame" with a GPU command-encoder
// pipeline: the GUI is extracted into a render state and submitted later, and the window is
// presented from the main render target's texture. NanoVG draws immediately with raw GL, so it
// can't join that pipeline directly any more.
//
// Instead NanoVG renders into its own render targets (a GpuTexture + FBO owned here), which are
// then handed to the GUI extractor as normal full-screen blits. Ordering, blending and backends are
// then the game's problem, not ours - we only need the OpenGL backend, which is why the launcher
// passes --graphicsBackend opengl for 26.x instances.
//
// Several blits can be recorded in one frame (HUD popups and a themed screen, for example), and the
// GUI pass only samples those textures after extraction finishes. So each in-flight blit needs its
// own target; reusing one texture made earlier blits sample the last overlay drawn, which flickered
// whenever the screen and HUD overlays were both present.
public final class NanoOverlay {
    private static final int TARGET_COUNT = 4;
    private static final Target[] targets = new Target[TARGET_COUNT];
    private static int nextTarget;
    private static int width, height;
    private static boolean unsupported;
    private static Boolean vulkan;
    public static volatile int drawCount;
    private static final boolean DEBUG = Boolean.getBoolean("leather.debug.overlay");
    private static boolean loggedFirstDraw;
    private static boolean blitWarned;

    // NanoVG outputs premultiplied RGBA (its default ONE / ONE_MINUS_SRC_ALPHA source-over), so the
    // GUI blit must use MC's premultiplied-alpha pipeline. 26.x exposes it on RenderPipelines (26.4
    // moved it to GuiPipeline); the shared blit method is private, so cache it reflectively once.
    private static final Object PREMULTIPLIED_PIPELINE = findPremultipliedPipeline();
    private static final Method INNER_BLIT = findViewInnerBlit(PREMULTIPLIED_PIPELINE);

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

    // Shown when the game is on Vulkan: Leather UI is OpenGL-only. Auto-disables the custom
    // title screen (see TitleScreenMixin) and complains loudly enough that nobody misses why
    // their Leather buttons/theme disappeared.
    public static void drawVulkanComplaint(GuiGraphicsExtractor graphics, int baseY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) return;
        long now = System.currentTimeMillis();
        boolean flash = ((now / 280L) & 1L) == 0L;
        int color = flash ? 0xFFFF2A2A : 0xFFFFFF55;
        String[] lines = {
            "!!!! VULKAN DETECTED - LEATHER UI TURNED OFF !!!!",
            "NO LEATHER BUTTONS OR CUSTOM SCREENS UNTIL YOU SWITCH TO OPENGL",
            "Restart with OpenGL (--graphicsBackend opengl) to get the Leather UI back."
        };
        int y = Math.max(8, baseY);
        for (String line : lines) {
            int w = mc.font.width(line);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(graphics, mc.font, line,
                    (graphics.guiWidth() - w) / 2, y, color);
            y += 14;
        }
        String spam = "  !! VULKAN DETECTED - LEATHER UI NEEDS OPENGL - RESTART WITH --graphicsBackend opengl !!  ";
        int sw = mc.font.width(spam);
        int span = graphics.guiWidth() + sw;
        int sx = graphics.guiWidth() - (int) ((now / 7L) % span);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(graphics, mc.font, spam, sx,
                graphics.guiHeight() - 18, color);
    }

    // Runs `draw` inside a NanoVG frame on the next overlay target, then queues the result as one
    // full-screen premultiplied blit. `draw` is only called when NanoVG is actually usable.
    public static void drawOverlay(GuiGraphicsExtractor graphics, Runnable draw) {
        if (vulkanMode() || !NanoVgRenderer.available()) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.getWindow() == null) return;
        int w = minecraft.getWindow().getWidth();
        int h = minecraft.getWindow().getHeight();
        if (w <= 0 || h <= 0) return;
        if (!ensure(w, h)) return;
        Target target = targetFor(w, h);
        if (target == null) return;
        if (DEBUG && !loggedFirstDraw) {
            loggedFirstDraw = true;
            System.out.println("[LeatherCompanion] NanoOverlay drawing " + w + "x" + h + " fbo=" + target.fbo
                    + " glError=" + GL11.glGetError());
        }

        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] previousViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);
        boolean drew = false;
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.fbo);
        GL11.glViewport(0, 0, w, h);
        try {
            NanoVgRenderer.begin();
            try {
                if (NanoVgRenderer.isOpen()) {
                    // Clear only after begin() has saved/disabled scissor and forced the colour mask
                    // on; clearing before it was clipped whenever MC left scissor state enabled,
                    // leaving stale pixels from the previous frame (ghosting/flicker).
                    GL30.glClearBufferfv(GL11.GL_COLOR, 0, new float[]{0f, 0f, 0f, 0f});
                    draw.run();
                    drew = true;
                }
            } finally {
                NanoVgRenderer.end();
            }
        } catch (Throwable t) {
            System.out.println("[LeatherCompanion] NanoOverlay draw failed: " + t);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GL11.glViewport(previousViewport[0], previousViewport[1], previousViewport[2], previousViewport[3]);
        }
        if (!drew) return;

        // v is flipped: NanoVG's FBO has its origin at the bottom-left, the GUI blit expects top-left.
        drawCount++;
        nextTarget = (nextTarget + 1) % TARGET_COUNT;
        blitPremultiplied(graphics, target.view);
    }

    private static final class Target {
        final GpuTexture texture;
        final GpuTextureView view;
        final int fbo, stencil;

        Target(GpuTexture texture, GpuTextureView view, int fbo, int stencil) {
            this.texture = texture;
            this.view = view;
            this.fbo = fbo;
            this.stencil = stencil;
        }

        void close() {
            if (view != null) try { view.close(); } catch (Throwable ignored) {}
            if (texture != null) try { texture.close(); } catch (Throwable ignored) {}
            if (fbo != -1) try { GL30.glDeleteFramebuffers(fbo); } catch (Throwable ignored) {}
            if (stencil != -1) try { GL30.glDeleteRenderbuffers(stencil); } catch (Throwable ignored) {}
        }
    }

    private static boolean ensure(int w, int h) {
        if (unsupported || vulkanMode()) return false;
        if (width == w && height == h && width > 0) return true;
        for (int i = 0; i < TARGET_COUNT; i++) {
            if (targets[i] != null) {
                targets[i].close();
                targets[i] = null;
            }
        }
        nextTarget = 0;
        width = w;
        height = h;
        return true;
    }

    private static Target targetFor(int w, int h) {
        int slot = nextTarget;
        if (targets[slot] != null) return targets[slot];
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousRb = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        GpuTexture texture = null;
        GpuTextureView view = null;
        int fbo = -1, stencil = -1;
        try {
            texture = RenderSystem.getDevice().createTexture("leather_nanovg",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, w, h, 1, 1);
            view = RenderSystem.getDevice().createTextureView(texture);
            int glId;
            try {
                // The OpenGL backend's texture class is package-private, so the GL id is read
                // reflectively - and a missing glId() is exactly how a non-OpenGL backend shows up.
                Method glIdMethod = texture.getClass().getMethod("glId");
                glIdMethod.setAccessible(true);
                glId = (int) glIdMethod.invoke(texture);
            } catch (Throwable notGl) {
                unsupported = true;
                try { view.close(); } catch (Throwable ignored) {}
                try { texture.close(); } catch (Throwable ignored) {}
                System.out.println("[LeatherCompanion] NanoOverlay disabled: not on the OpenGL backend "
                        + "(pass --graphicsBackend opengl to use the Leather UI)");
                return null;
            }
            fbo = GL30.glGenFramebuffers();
            stencil = GL30.glGenRenderbuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, glId, 0);
            // NanoVG's GL3 backend uses the stencil buffer for path anti-aliasing; without it every
            // fill/text draw silently produces nothing.
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencil);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, w, h);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    GL30.GL_RENDERBUFFER, stencil);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (DEBUG) System.out.println("[LeatherCompanion] NanoOverlay target " + w + "x" + h
                    + " framebuffer status=" + status + (status == GL30.GL_FRAMEBUFFER_COMPLETE ? " (complete)" : " (INCOMPLETE)"));
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("incomplete framebuffer status=" + status);
            }
            Target target = new Target(texture, view, fbo, stencil);
            targets[slot] = target;
            return target;
        } catch (Throwable t) {
            unsupported = true;
            System.out.println("[LeatherCompanion] NanoOverlay unavailable: " + t);
            if (fbo != -1) try { GL30.glDeleteFramebuffers(fbo); } catch (Throwable ignored) {}
            if (stencil != -1) try { GL30.glDeleteRenderbuffers(stencil); } catch (Throwable ignored) {}
            if (view != null) try { view.close(); } catch (Throwable ignored) {}
            if (texture != null) try { texture.close(); } catch (Throwable ignored) {}
            return null;
        } finally {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previousRb);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
        }
    }

    private static Object findPremultipliedPipeline() {
        ClassLoader cl = NanoOverlay.class.getClassLoader();
        try {
            Class<?> rp = Class.forName("net.minecraft.client.renderer.RenderPipelines", false, cl);
            return rp.getField("GUI_TEXTURED_PREMULTIPLIED_ALPHA").get(null);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> gp = Class.forName("net.minecraft.client.gui.GuiPipeline", false, cl);
            return gp.getField("TEXTURED_PREMULTIPLIED_ALPHA").get(null);
        } catch (Throwable t) {
            System.out.println("[LeatherCompanion] NanoOverlay premultiplied pipeline unavailable: " + t);
            return null;
        }
    }

    private static Method findViewInnerBlit(Object pipeline) {
        if (pipeline == null) return null;
        try {
            for (Method m : GuiGraphicsExtractor.class.getDeclaredMethods()) {
                if (!m.getName().equals("innerBlit") || m.getParameterCount() != 12) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p[0].isInstance(pipeline) && p[1] == GpuTextureView.class && p[2] == GpuSampler.class) {
                    m.setAccessible(true);
                    return m;
                }
            }
        } catch (Throwable t) {
            System.out.println("[LeatherCompanion] NanoOverlay could not find GUI blit method: " + t);
        }
        return null;
    }

    private static void blitPremultiplied(GuiGraphicsExtractor graphics, GpuTextureView view) {
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        if (INNER_BLIT != null) {
            try {
                INNER_BLIT.invoke(graphics, PREMULTIPLIED_PIPELINE, view, sampler,
                        0, 0, graphics.guiWidth(), graphics.guiHeight(),
                        0f, 1f, 1f, 0f, -1);
                return;
            } catch (Throwable t) {
                if (!blitWarned) {
                    blitWarned = true;
                    System.out.println("[LeatherCompanion] NanoOverlay premultiplied blit failed: " + t);
                }
            }
        }
        // Fallback: still visible, though straight-alpha blit darkens semi-transparent areas.
        graphics.blit(view, sampler, 0, 0, graphics.guiWidth(), graphics.guiHeight(), 0f, 1f, 1f, 0f);
    }
}
