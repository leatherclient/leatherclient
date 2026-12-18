package net.minecraft.client.gui;

import net.minecraft.client.render.Tessellator;

/**
 * 1.8.9 shim for DrawableHelper.
 *
 * In yarn-mapped 1.8.9, net.minecraft.client.gui.DrawableHelper is a real MC
 * class whose fill() uses the LWJGL2 Tessellator.  We replicate that here so
 * RenderCompat.fill() has something to compile against when the bridge source
 * is merged with the LeatherCompanion source (see build-1.8.9.gradle).
 *
 * At runtime the classloader loads MC's real DrawableHelper first (it lives in
 * the minecraft.jar on the boot classpath), so the actual drawing is done by
 * the genuine implementation - this file is purely a compile-time stand-in.
 */
// i dont know why i added this i am NEVER compiling for 1.8.9 until i have literal hours of free time, if it aint broke dont upgrade it
public class DrawableHelper {

    /**
     * Draws a solid-colour rectangle.
     * Signature matches yarn-mapped 1.8.9: fill(int x1, int y1, int x2, int y2, int color)
     */
    public static void fill(int x1, int y1, int x2, int y2, int color) {
        // At runtime this is shadowed by the real MC DrawableHelper.
        // The stub below is executed only in unit-test / stub environments.
        try {
            float a = (float)(color >> 24 & 255) / 255.0F;
            float r = (float)(color >> 16 & 255) / 255.0F;
            float g = (float)(color >> 8  & 255) / 255.0F;
            float b = (float)(color        & 255) / 255.0F;

            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_BLEND);
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
            org.lwjgl.opengl.GL11.glBlendFunc(org.lwjgl.opengl.GL11.GL_SRC_ALPHA,
                                               org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA);
            org.lwjgl.opengl.GL11.glColor4f(r, g, b, a);

            org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_QUADS);
            org.lwjgl.opengl.GL11.glVertex2f(x1, y2);
            org.lwjgl.opengl.GL11.glVertex2f(x2, y2);
            org.lwjgl.opengl.GL11.glVertex2f(x2, y1);
            org.lwjgl.opengl.GL11.glVertex2f(x1, y1);
            org.lwjgl.opengl.GL11.glEnd();

            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_BLEND);
        } catch (Throwable ignored) {}
    }

    /**
     * Draws a textured rectangle from a currently-bound texture.
     */
    public static void drawTexture(int x, int y, float u, float v,
                                   int width, int height,
                                   int texWidth, int texHeight) {
        // Stub - shadowed at runtime by the real MC DrawableHelper.
    }
}
