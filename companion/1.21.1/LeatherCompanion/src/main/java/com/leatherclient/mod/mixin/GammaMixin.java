package com.leatherclient.mod.mixin;

import com.leatherclient.mod.hud.modules.AmbienceModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.render.LightmapTextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LightmapTextureManager.class)
public class GammaMixin {
    @Redirect(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"))
    private Object leatherGamma(SimpleOption<?> option) {
        Object value = option.getValue();
        if (value instanceof Double gamma && option == MinecraftClient.getInstance().options.getGamma()) {
            return AmbienceModule.applyGamma(gamma);
        }
        return value;
    }
}
