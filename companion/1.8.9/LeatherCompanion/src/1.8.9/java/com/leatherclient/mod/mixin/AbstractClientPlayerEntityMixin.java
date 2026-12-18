package com.leatherclient.mod.mixin;

import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayerEntity.class)
public class AbstractClientPlayerEntityMixin {
    // Legacy Yarn build 418 calls the cape accessor getSkinId; getCapeId returns the skin.
    // CapeFeatureRenderer invokes getSkinId() (method_5726) for its texture.
    @Inject(method = "getSkinId()Lnet/minecraft/util/Identifier;", at = @At("RETURN"), cancellable = true, require = 1)
    private void leatherCape(CallbackInfoReturnable<Identifier> cir) {
        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
        LeatherApi.UserProfile profile = LeatherApi.getProfile(player.getGameProfile().getName());
        if (profile.equippedBackPaper == null || profile.equippedBackPaper.isEmpty()
                || "none".equalsIgnoreCase(profile.equippedBackPaper)) return;
        Identifier cape = LeatherApi.getCapeTexture(profile.equippedBackPaper);
        if (cape != null) cir.setReturnValue(cape);
    }
}
