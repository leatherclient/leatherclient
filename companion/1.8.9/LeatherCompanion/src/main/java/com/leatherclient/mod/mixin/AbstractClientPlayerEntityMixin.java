package com.leatherclient.mod.mixin;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayerEntity.class)
public class AbstractClientPlayerEntityMixin {

    // Called every render frame for every visible player - cache the resolved SkinTextures per
    // player UUID and only rebuild it when their equipped back-paper actually changes, instead of
    // reallocating UserProfile/Identifier/SkinTextures objects on every single frame.
    private static final class CachedSkin {
        final String equippedBackPaper;
        final SkinTextures resolved;
        final int generation;
        CachedSkin(String equippedBackPaper, SkinTextures resolved) {
            this.equippedBackPaper = equippedBackPaper;
            this.resolved = resolved;
            this.generation = com.leatherclient.mod.api.LeatherApi.generation();
        }
    }

    private static final java.util.Map<java.util.UUID, CachedSkin> SKIN_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    // Logged once per player rather than every frame, so we can tell "never even tried" (no
    // profile/backpaper) apart from "tried and the texture is still pending or failed" (see
    // LeatherApi's download-failure logging) without spamming the log.
    private static final java.util.Set<java.util.UUID> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Inject(method = "getSkinTextures", at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherCape(CallbackInfoReturnable<SkinTextures> cir) {
        SkinTextures original = cir.getReturnValue();
        if (original == null) return;

        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(player.getGameProfile());
        if (playerName == null || playerName.isEmpty()) return;

        com.leatherclient.mod.api.LeatherApi.UserProfile profile = com.leatherclient.mod.api.LeatherApi.getProfile(playerName);
        java.util.UUID uuid = player.getUuid();

        if (profile != null && profile.equippedBackPaper != null && !profile.equippedBackPaper.isEmpty() && !profile.equippedBackPaper.equalsIgnoreCase("none")) {
            CachedSkin cached = SKIN_CACHE.get(uuid);
            if (cached != null && cached.generation == com.leatherclient.mod.api.LeatherApi.generation() && cached.equippedBackPaper.equals(profile.equippedBackPaper)) {
                cir.setReturnValue(cached.resolved);
                return;
            }

            net.minecraft.util.Identifier dynamicCape = com.leatherclient.mod.api.LeatherApi.getCapeTexture(profile.equippedBackPaper);

            if (dynamicCape != null) {
                SkinTextures modified = com.leatherclient.bridge.EntityCompat.withCape(original, dynamicCape, dynamicCape);
                SKIN_CACHE.put(uuid, new CachedSkin(profile.equippedBackPaper, modified));
                cir.setReturnValue(modified);
            } else if (LOGGED.add(uuid)) {
                System.out.println("[LeatherCompanion] " + playerName + " equipped back-paper \"" + profile.equippedBackPaper
                    + "\" but its texture isn't resolved yet (still downloading, or the download failed - see LeatherApi logs above)");
            }
        } else if (LOGGED.add(uuid)) {
            System.out.println("[LeatherCompanion] " + playerName + " has no equipped back-paper (profile="
                + (profile == null ? "null" : "isLeatherUser=" + profile.isLeatherUser + " backPaper=" + profile.equippedBackPaper) + ")");
        }
    }

    @Inject(method = {"getCapeTexture", "getCapeLocation", "getLocationCape", "method_6481", "hasCape", "getCape"}, at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherCape189(CallbackInfoReturnable cir) {
        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(player.getGameProfile());
        if (playerName == null || playerName.isEmpty()) return;

        com.leatherclient.mod.api.LeatherApi.UserProfile profile = com.leatherclient.mod.api.LeatherApi.getProfile(playerName);
        if (profile != null && profile.equippedBackPaper != null && !profile.equippedBackPaper.isEmpty() && !profile.equippedBackPaper.equalsIgnoreCase("none")) {
            Identifier dynamicCape = com.leatherclient.mod.api.LeatherApi.getCapeTexture(profile.equippedBackPaper);
            if (dynamicCape != null) {
                if (cir.getReturnValue() instanceof Boolean) {
                    cir.setReturnValue(true);
                } else {
                    cir.setReturnValue(dynamicCape);
                }
            }
        }
    }
}
