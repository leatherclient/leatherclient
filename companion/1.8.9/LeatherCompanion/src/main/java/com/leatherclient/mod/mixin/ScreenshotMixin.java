package com.leatherclient.mod.mixin;

import net.minecraft.client.util.ScreenshotRecorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.io.File;

@Mixin(ScreenshotRecorder.class)
public class ScreenshotMixin {

    @ModifyVariable(method = "saveScreenshot(Ljava/io/File;Ljava/lang/String;Lnet/minecraft/client/gl/Framebuffer;Ljava/util/function/Consumer;)V", at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private static File modifyScreenshotDir(File gameDirectory) {
        // The launcher passes its root dir via -Dleather.root=... so screenshots land there
        // (the method appends "screenshots" itself) instead of the per-instance game directory.
        // Falls back to the game directory if launched standalone without that property.
        String rootDir = System.getProperty("leather.root");
        return rootDir != null ? new File(rootDir) : gameDirectory;
    }
}
