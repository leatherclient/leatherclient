package com.leatherclient.mod.mixin;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public class AbstractClientPlayerEntityMixin {

    private static final class CachedSkin {
        final String key;
        final PlayerSkin resolved;
        final int generation;
        CachedSkin(String key, PlayerSkin resolved) {
            this.key = key;
            this.resolved = resolved;
            this.generation = com.leatherclient.mod.api.LeatherApi.generation();
        }
    }

    private static final java.util.Map<java.util.UUID, CachedSkin> SKIN_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<java.util.UUID> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherCape(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin original = cir.getReturnValue();
        if (original == null) return;

        AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
        String playerName = com.leatherclient.bridge.ProfileCompat.profileName(player.getGameProfile());
        if (playerName == null || playerName.isEmpty()) return;

        com.leatherclient.mod.api.LeatherApi.UserProfile profile = com.leatherclient.mod.api.LeatherApi.getProfile(playerName);
        boolean hasCape = profile != null && profile.equippedBackPaper != null && !profile.equippedBackPaper.isEmpty()
            && !profile.equippedBackPaper.equalsIgnoreCase("none");
        Identifier dynamicCape = hasCape ? com.leatherclient.mod.api.LeatherApi.getCapeTexture(profile.equippedBackPaper) : null;

        String accountType = com.leatherclient.mod.network.SkinManager.accountTypeFor(playerName);
        com.leatherclient.mod.network.SkinManager.ResolvedSkin custom =
            com.leatherclient.mod.network.SkinManager.get(playerName, accountType);

        if (custom == null && dynamicCape == null) {
            if (hasCape && LOGGED.add(player.getUUID())) {
                System.out.println("[LeatherCompanion] " + playerName + " equipped back-paper \"" + profile.equippedBackPaper
                    + "\" but its texture isn't resolved yet (still downloading, or the download failed - see LeatherApi logs above)");
            }
            return;
        }

        String key = (dynamicCape != null ? dynamicCape.toString() : "-") + "|"
            + (custom != null ? custom.texture + ":" + custom.model + ":" + custom.updatedAt : "-");
        java.util.UUID uuid = player.getUUID();
        CachedSkin cached = SKIN_CACHE.get(uuid);
        if (cached != null && cached.generation == com.leatherclient.mod.api.LeatherApi.generation() && key.equals(cached.key)) {
            cir.setReturnValue(cached.resolved);
            return;
        }

        PlayerSkin modified = com.leatherclient.bridge.EntityCompat.withSkin(
            original,
            custom != null ? custom.texture : null,
            custom != null ? custom.model : null,
            dynamicCape,
            dynamicCape);
        SKIN_CACHE.put(uuid, new CachedSkin(key, modified));
        cir.setReturnValue(modified);
    }
}
