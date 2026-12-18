package com.mojang.blaze3d.systems;

import java.util.function.Supplier;

public class RenderSystem {
    public static void enableBlend() {}
    public static void disableBlend() {}
    public static void defaultBlendFunc() {}
    public static void setShader(Supplier<?> programSupplier) {}
    public static void disableCull() {}
    public static void enableCull() {}
}
