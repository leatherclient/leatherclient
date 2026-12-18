package com.leatherclient.mod.mixin;

import com.leatherclient.mod.util.PvPTracker;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public class PvPMixin {

    private static final String LEATHER_NOTICE = "Leather Client - DogeGage Source Available License v1.0. See LICENSE.txt.";

    @Mixin(MultiPlayerGameMode.class)
    public static class InteractionManagerMixin {
        @Inject(method = {"attack"}, at = @At("HEAD"), require = 0)
        private void onAttackEntity(Player player, Entity target, CallbackInfo ci) {
            double distance = com.leatherclient.bridge.EntityCompat.distance(player, target);
            PvPTracker.registerHit(distance, target);
        }
    }

    @Mixin(LocalPlayer.class)
    public static class PlayerEntityMixin {
        @Inject(method = "handleEntityEvent", at = @At("HEAD"), require = 0)
        private void onHandleStatus(byte status, CallbackInfo ci) {
            if (status == 2) {
                PvPTracker.registerDamage();
            }
        }
    }
}
