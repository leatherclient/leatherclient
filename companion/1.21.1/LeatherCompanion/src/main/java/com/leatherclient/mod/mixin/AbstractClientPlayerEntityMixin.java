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
    // player UUID and only rebuild it when their equipped back-paper or custom Leather skin changes.

    private static final java.util.Map<java.util.UUID, Object[]> SKIN_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<java.util.UUID> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static Identifier defaultElytra;

    private static Identifier defaultElytra() {
        if (defaultElytra == null) {
            Identifier modern = com.leatherclient.bridge.RenderCompat.textureIdentifier(
                "minecraft", "textures/entity/equipment/wings/elytra.png");
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            defaultElytra = mc != null && mc.getResourceManager().getResource(modern).isPresent()
                ? modern
                : com.leatherclient.bridge.RenderCompat.textureIdentifier("minecraft", "textures/entity/elytra.png");
        }
        return defaultElytra;
    }

    @Inject(method = "getSkinTextures", at = @At("RETURN"), cancellable = true, require = 0)
    private void injectLeatherCape(CallbackInfoReturnable<SkinTextures> cir) {
        SkinTextures original = cir.getReturnValue();
        if (original == null) return;

        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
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
            if (hasCape && LOGGED.add(player.getUuid())) {
                System.out.println("[LeatherCompanion] " + playerName + " equipped back-paper \"" + profile.equippedBackPaper
                    + "\" but its texture isn't resolved yet (still downloading, or the download failed - see LeatherApi logs above)");
            }
            return;
        }

        String key = (dynamicCape != null ? dynamicCape.toString() : "-") + "|"
            + (custom != null ? custom.texture + ":" + custom.model + ":" + custom.updatedAt : "-")
            + "|" + System.identityHashCode(original);
        java.util.UUID uuid = player.getUuid();
        Object[] cached = SKIN_CACHE.get(uuid);
        if (cached != null && (int) cached[2] == com.leatherclient.mod.api.LeatherApi.generation() && key.equals(cached[0])) {
            cir.setReturnValue((SkinTextures) cached[1]);
            return;
        }

        SkinTextures modified = com.leatherclient.bridge.EntityCompat.withSkin(
            original,
            custom != null ? custom.texture : null,
            custom != null ? custom.model : null,
            dynamicCape,
            dynamicCape != null ? defaultElytra() : null);
        SKIN_CACHE.put(uuid, new Object[]{key, modified, com.leatherclient.mod.api.LeatherApi.generation()});
        cir.setReturnValue(modified);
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
