package com.leatherclient.mod.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.lang.ref.WeakReference;

public class PvPTracker {
    public static final long COMBO_TIMEOUT_MS = 3000;

    public static long lastHitTime = 0;
    public static double lastReach = 0.0;

    private static int combo = 0;
    private static WeakReference<LivingEntity> lastTarget = new WeakReference<>(null);

    public static void registerHit(double distance, Entity target) {
        long now = System.currentTimeMillis();
        combo = (now - lastHitTime > COMBO_TIMEOUT_MS) ? 1 : combo + 1;
        lastHitTime = now;
        lastReach = distance;

        if (target instanceof LivingEntity) {
            LivingEntity living = (LivingEntity) target;
            lastTarget = new WeakReference<>(living);
        }
    }

    public static void registerDamage() {
        combo = 0;
    }

    public static int getCombo() {
        return isExpired() ? 0 : combo;
    }

    public static double getReach() {
        return lastReach;
    }

    public static LivingEntity getLastTarget() {
        LivingEntity target = lastTarget.get();
        if (target == null || !target.isAlive() || isExpired()) {
            return null;
        }
        return target;
    }

    private static boolean isExpired() {
        return System.currentTimeMillis() - lastHitTime > COMBO_TIMEOUT_MS;
    }
}
