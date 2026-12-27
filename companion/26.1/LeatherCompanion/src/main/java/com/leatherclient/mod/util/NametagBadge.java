package com.leatherclient.mod.util;

import com.leatherclient.bridge.TextCompat;
import com.leatherclient.mod.api.LeatherApi;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Logic for NametagBadgeMixin. Lives outside the mixin package because Mixin refuses to load classes from it when
// injected code references them.
public final class NametagBadge {
    private NametagBadge() {}

    // getDisplayName runs for every player, often several times a frame, so the badged name is reused briefly.
    private static final long CACHE_MS = 250;
    private static final java.util.Map<String, Cached> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private static final class Cached {
        final Component text;
        final long at;

        Cached(Component text, long at) {
            this.text = text;
            this.at = at;
        }
    }

    public static void apply(Object self, CallbackInfoReturnable<Component> cir) {
        if (!(self instanceof AbstractClientPlayer)) return;
        Component text = cir.getReturnValue();
        if (text == null) return;
        try {
            String name = com.leatherclient.bridge.ProfileCompat.profileName(((AbstractClientPlayer) self).getGameProfile());
            if (name == null || !LeatherApi.isLeatherUser(name)) return;
            String original = TextCompat.asString(text);
            if (original.indexOf('\uE000') >= 0) return;
            String cacheKey = name.toLowerCase(java.util.Locale.ROOT) + "|" + original;
            long now = System.currentTimeMillis();
            Cached cached = CACHE.get(cacheKey);
            if (cached != null && now - cached.at < CACHE_MS) {
                cir.setReturnValue(cached.text);
                return;
            }
            Component badged = BadgeText.prependWorld(text, name, false);
            if (CACHE.size() > 256) CACHE.clear();
            CACHE.put(cacheKey, new Cached(badged, now));
            cir.setReturnValue(badged);
        } catch (Throwable ignored) {}
    }

    public static void invalidateAll() {
        CACHE.clear();
    }
}
