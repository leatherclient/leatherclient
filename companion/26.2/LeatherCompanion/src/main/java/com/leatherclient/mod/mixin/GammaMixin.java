package com.leatherclient.mod.mixin;

import com.leatherclient.mod.hud.modules.AmbienceModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LightmapRenderStateExtractor.class)
public class GammaMixin {
    @Redirect(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object leatherGamma(OptionInstance<?> option) {
        Object value = option.get();
        if (value instanceof Double gamma && option == Minecraft.getInstance().options.gamma()) {
            return AmbienceModule.applyGamma(gamma);
        }
        return value;
    }
}
