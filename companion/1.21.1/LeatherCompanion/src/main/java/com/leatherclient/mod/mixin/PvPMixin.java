package com.leatherclient.mod.mixin;

import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public class PvPMixin {

    private static final String LEATHER_NOTICE = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

    @Mixin(ClientPlayerInteractionManager.class)
    public static class InteractionManagerMixin {
        @Inject(method = {"attackEntity", "method_1227", "attack", "method_1697", "method_4826"}, at = @At("HEAD"), require = 0)
        private void onAttackEntity(PlayerEntity player, Entity target, CallbackInfo ci) {
            double distance = com.leatherclient.bridge.EntityCompat.distance(player, target);
            PvPTracker.registerHit(distance, target);
        }
    }

    @Mixin(ClientPlayerEntity.class)
    public static class PlayerEntityMixin {
        @Inject(method = "handleStatus", at = @At("HEAD"), require = 0)
        private void onHandleStatus(byte status, CallbackInfo ci) {
            if (status == 2) {
                PvPTracker.registerDamage();
            }
        }
    }
}
