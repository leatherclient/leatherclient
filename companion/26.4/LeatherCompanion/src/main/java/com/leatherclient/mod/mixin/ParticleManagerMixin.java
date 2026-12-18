package com.leatherclient.mod.mixin;

import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.Lightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
public class ParticleManagerMixin {

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void optimizeParticlesForFastMode(net.minecraft.client.particle.Particle particle, CallbackInfo ci) {
        if (com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode()) {
            ci.cancel();
        }
    }
}
