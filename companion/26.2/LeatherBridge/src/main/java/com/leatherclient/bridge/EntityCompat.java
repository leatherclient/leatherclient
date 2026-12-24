package com.leatherclient.bridge;

import net.minecraft.core.ClientAsset;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class EntityCompat {

    public static java.lang.reflect.Field findField(Class<?> type, String... names) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (java.lang.reflect.Field field : current.getDeclaredFields()) {
                for (String name : names) {
                    if (field.getName().equalsIgnoreCase(name)) {
                        try { field.setAccessible(true); } catch (Throwable ignored) {}
                        return field;
                    }
                }
            }
        }
        return null;
    }

    public static double getX(Object entity) {
        return entity instanceof Entity value ? value.getX() : 0.0;
    }

    public static double getY(Object entity) {
        return entity instanceof Entity value ? value.getY() : 0.0;
    }

    public static double getZ(Object entity) {
        return entity instanceof Entity value ? value.getZ() : 0.0;
    }

    public static float getYaw(Object entity) {
        return entity instanceof Entity value ? value.getYRot() : 0.0f;
    }

    public static double distance(Object first, Object second) {
        if (!(first instanceof Entity a) || !(second instanceof Entity b)) return 0.0;
        return position(a).distanceTo(position(b));
    }

    public static double getSpeed(Object player) {
        if (!(player instanceof Entity entity)) return 0.0;
        Vec3 velocity = entity.getDeltaMovement();
        return Math.round(Math.hypot(velocity.x, velocity.z) * 2000.0) / 100.0;
    }

    public static List<String> getActivePotionStrings(Object player) {
        List<String> result = new ArrayList<>();
        if (!(player instanceof LivingEntity living)) return result;
        for (MobEffectInstance effect : living.getActiveEffects()) {
            String name = statusEffectName(effect);
            int amplifier = effect.getAmplifier();
            if (amplifier > 0) name += " " + roman(amplifier + 1);
            int seconds = effect.getDuration() / 20;
            result.add(name + ": " + (seconds / 60) + ":" + String.format("%02d", seconds % 60));
        }
        return result;
    }

    private static String roman(int value) {
        return switch (value) {
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> Integer.toString(value);
        };
    }

    public static Object[] getPlayerArmor(Object player) {
        Object[] result = new Object[4];
        if (!(player instanceof Player entity)) return result;
        result[0] = entity.getItemBySlot(EquipmentSlot.FEET);
        result[1] = entity.getItemBySlot(EquipmentSlot.LEGS);
        result[2] = entity.getItemBySlot(EquipmentSlot.CHEST);
        result[3] = entity.getItemBySlot(EquipmentSlot.HEAD);
        return result;
    }

    public static List<MobEffectInstance> getActivePotionEffects(Object player) {
        if (!(player instanceof LivingEntity living)) return java.util.Collections.emptyList();
        return new ArrayList<>(living.getActiveEffects());
    }

    public static String getArmorInfo(Object stack) {
        if (!(stack instanceof ItemStack item) || item.isEmpty()) return null;
        if (item.isDamageableItem()) return (item.getMaxDamage() - item.getDamageValue()) + "/" + item.getMaxDamage();
        return item.getCount() > 1 ? "x" + item.getCount() : "100%";
    }

    public static Vec3 position(Entity entity) {
        return entity.position();
    }

    // 26.x models player textures as ClientAsset.Texture wrappers over an Identifier, and partial
    // updates go through PlayerSkin.Patch instead of a copied constructor. The 2-arg ResourceTexture
    // constructor matters: the 1-arg convenience one rewrites the id into "textures/<path>.png",
    // which is a different key than the one our dynamically registered cape texture lives under. We
    // register it as leathercompanion:dynamic_cape_<n> in TextureManager, so both fields have to be
    // that exact id.
    public static PlayerSkin withCape(PlayerSkin original, Identifier cape, Identifier elytra) {
        return withSkin(original, null, null, cape, elytra);
    }

    /** Replaces any combination of body skin texture, skin model ("classic"/"slim") and cape. */
    public static PlayerSkin withSkin(PlayerSkin original, Identifier skin, String modelName, Identifier cape, Identifier elytra) {
        try {
            Optional<ClientAsset.ResourceTexture> body = skin != null
                ? Optional.of(new ClientAsset.ResourceTexture(skin, skin)) : Optional.empty();
            Optional<ClientAsset.ResourceTexture> capeOpt = cape != null
                ? Optional.of(new ClientAsset.ResourceTexture(cape, cape)) : Optional.empty();
            Optional<ClientAsset.ResourceTexture> elytraOpt = elytra != null
                ? Optional.of(new ClientAsset.ResourceTexture(elytra, elytra)) : Optional.empty();
            Optional<net.minecraft.world.entity.player.PlayerModelType> modelOpt = Optional.empty();
            if (modelName != null && !modelName.isEmpty()) {
                modelOpt = Optional.of("slim".equalsIgnoreCase(modelName)
                    ? net.minecraft.world.entity.player.PlayerModelType.SLIM
                    : net.minecraft.world.entity.player.PlayerModelType.WIDE);
            }
            PlayerSkin.Patch patch = PlayerSkin.Patch.create(body, capeOpt, elytraOpt, modelOpt);
            return original.with(patch);
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] EntityCompat.withSkin failed: " + t);
            return original;
        }
    }

    public static String statusEffectName(MobEffectInstance effect) {
        try {
            Holder<MobEffect> holder = effect.getEffect();
            Component name = holder.value().getDisplayName();
            return name.getString();
        } catch (Throwable t) {
            return "";
        }
    }

    // Kept for TextCompat's reflective style-sprite lookup: locate a single-arg constructor on
    // (or under) `targetType` that accepts `sampleArg` and produces a compatible instance.
    static Constructor<?> findSiblingCtor(Class<?> targetType, Object sampleArg) {
        for (Constructor<?> c : targetType.getDeclaredConstructors()) {
            if (c.getParameterCount() == 1 && c.getParameterTypes()[0].isInstance(sampleArg)) {
                c.setAccessible(true);
                return c;
            }
        }
        Constructor<?> found = searchDeclaredClasses(targetType, targetType, sampleArg);
        if (found != null) return found;
        Class<?> container = targetType.getEnclosingClass();
        if (container != null) {
            found = searchDeclaredClasses(container, targetType, sampleArg);
        }
        return found;
    }

    private static Constructor<?> searchDeclaredClasses(Class<?> searchIn, Class<?> interfaceType, Object sampleArg) {
        for (Class<?> nested : searchIn.getDeclaredClasses()) {
            if (nested == interfaceType || !interfaceType.isAssignableFrom(nested)) continue;
            for (Constructor<?> c : nested.getDeclaredConstructors()) {
                if (c.getParameterCount() == 1 && c.getParameterTypes()[0].isInstance(sampleArg)) {
                    c.setAccessible(true);
                    return c;
                }
            }
        }
        return null;
    }
}
