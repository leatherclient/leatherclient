package com.leatherclient.mod.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;

// Modern Minecraft owns fullscreen transitions in Window; 1.8.9 owns them in MinecraftClient.
// This version-specific placeholder keeps the shared mixin list valid without targeting a class
// that does not exist in 1.8.9.
@Mixin(Minecraft.class)
public class WindowMixin {
}
