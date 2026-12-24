package com.leatherclient.mod.mixin;

import net.minecraft.client.ClientBrandRetriever;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Minecraft puts getClientModName() into the BrandCustomPayload it sends to the server on join.
// Fabric Loader normally rewrites that to "fabric"; return our own brand instead so server-side
// plugins / logs see LeatherClient as the client brand.
@Mixin(ClientBrandRetriever.class)
public abstract class ClientBrandRetrieverMixin {
    @Inject(method = "getClientModName", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void leather$clientBrand(CallbackInfoReturnable<String> cir) {
        cir.setReturnValue("leatherclient");
    }
}
