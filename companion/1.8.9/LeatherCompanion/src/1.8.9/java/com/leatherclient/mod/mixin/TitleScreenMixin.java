package com.leatherclient.mod.mixin;

import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {
    private static final String WATERMARK = "LeatherCompanion Mod v2.7";

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void addLeatherWatermark(int mouseX, int mouseY, float delta, CallbackInfo ci) {
        int y = ((TitleScreen) (Object) this).height - 20;
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(
                new net.minecraft.client.gui.DrawContext(),
                net.minecraft.client.MinecraftClient.getInstance().textRenderer,
                WATERMARK, 2, y, 0xFF00FF00
        );
    }
}
