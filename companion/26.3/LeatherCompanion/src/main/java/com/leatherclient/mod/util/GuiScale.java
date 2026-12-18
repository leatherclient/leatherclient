package com.leatherclient.mod.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

// Draws GUI content at a scale other than the GUI scale. 26.x's GUI transform stack is a
// Matrix3x2fStack reached via GuiGraphicsExtractor#pose() - no reflection needed any more (the
// old MatrixStack/Matrix3x2f split between versions is gone).
public final class GuiScale {
    private GuiScale() {}

    // Real framebuffer pixels per GUI unit (the GUI scale).
    public static float guiScale() {
        try {
            int s = Minecraft.getInstance().getWindow().getGuiScale();
            return s >= 1 ? (float) s : 1f;
        } catch (Throwable t) {
            return 1f;
        }
    }

    // After a true return, one GUI unit equals `realPixelsPerUnit` real pixels. Must be paired with pop().
    public static boolean push(GuiGraphicsExtractor ctx, float realPixelsPerUnit) {
        try {
            Matrix3x2fStack stack = ctx.pose();
            stack.pushMatrix();
            float s = realPixelsPerUnit / guiScale();
            stack.scale(s, s);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void pop(GuiGraphicsExtractor ctx) {
        try {
            ctx.pose().popMatrix();
        } catch (Throwable ignored) {
        }
    }
}
