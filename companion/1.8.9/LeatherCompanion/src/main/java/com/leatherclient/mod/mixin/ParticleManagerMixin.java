package com.leatherclient.mod.mixin;

import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleManager.class)
public class ParticleManagerMixin {

    @Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
    private void optimizeParticlesForFastMode(net.minecraft.client.particle.Particle particle, CallbackInfo ci) {
        if (com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode()) {
            ci.cancel();
        }
    }
}
