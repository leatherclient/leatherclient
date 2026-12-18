package com.leatherclient.bridge;

import net.minecraft.client.util.SkinTextures;
import net.minecraft.util.math.Vec3d;

public class EntityCompat {

    public static SkinTextures withCape(Object original, Object dynamicCape, Object unused) {
        return new SkinTextures();
    }

    public static java.lang.reflect.Field findField(Class<?> clazz, String... names) {
        while (clazz != null && clazz != Object.class) {
            for (java.lang.reflect.Field f : clazz.getDeclaredFields()) {
                String fName = f.getName().toLowerCase();
                for (String n : names) {
                    if (fName.equals(n.toLowerCase())) {
                        try { f.setAccessible(true); } catch (Throwable ignored) {}
                        return f;
                    }
                }
            }
            for (java.lang.reflect.Field f : clazz.getFields()) {
                String fName = f.getName().toLowerCase();
                for (String n : names) {
                    if (fName.equals(n.toLowerCase())) {
                        try { f.setAccessible(true); } catch (Throwable ignored) {}
                        return f;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    public static double getDoubleField(Object obj, String... names) {
        if (obj == null) return 0.0;
        Class<?> clazz = obj.getClass();
        while (clazz != null && clazz != Object.class) {
            for (java.lang.reflect.Field f : clazz.getDeclaredFields()) {
                if (f.getType() == double.class) {
                    String fName = f.getName().toLowerCase();
                    for (String n : names) {
                        if (fName.equalsIgnoreCase(n)) {
                            try {
                                f.setAccessible(true);
                                return f.getDouble(obj);
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return 0.0;
    }

    public static float getFloatField(Object obj, String... names) {
        if (obj == null) return 0.0f;
        Class<?> clazz = obj.getClass();
        while (clazz != null && clazz != Object.class) {
            for (java.lang.reflect.Field f : clazz.getDeclaredFields()) {
                if (f.getType() == float.class) {
                    String fName = f.getName().toLowerCase();
                    for (String n : names) {
                        if (fName.equalsIgnoreCase(n)) {
                            try {
                                f.setAccessible(true);
                                return f.getFloat(obj);
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return 0.0f;
    }

    public static double getX(Object entity) {
        return getDoubleField(entity, "field_3252", "x", "posx", "field_1824", "field_70165_t");
    }

    public static double getY(Object entity) {
        return getDoubleField(entity, "field_3253", "y", "posy", "field_1825", "field_70163_u");
    }

    public static double getZ(Object entity) {
        return getDoubleField(entity, "field_3254", "z", "posz", "field_1826", "field_70161_v");
    }

    public static float getYaw(Object entity) {
        return getFloatField(entity, "field_3258", "yaw", "rotationyaw", "field_1831", "field_70177_z");
    }

    public static float getPitch(Object entity) {
        return getFloatField(entity, "field_3193", "pitch", "rotationpitch", "field_1832", "field_70125_A");
    }

    public static Vec3d position(Object entity) {
        if (entity == null) return new Vec3d(0, 0, 0);
        return new Vec3d(getX(entity), getY(entity), getZ(entity));
    }

    public static double distance(Object entity1, Object entity2) {
        if (entity1 == null || entity2 == null) return 0.0;
        Vec3d v1 = position(entity1);
        Vec3d v2 = position(entity2);
        return v1.distanceTo(v2);
    }

    public static double getSpeed(Object player) {
        if (player == null) return 0.0;
        try {
            double mx = getDoubleField(player, "field_3255", "motionx", "field_1827", "field_70159_w", "velocityx");
            double mz = getDoubleField(player, "field_3257", "motionz", "field_1829", "field_70179_y", "velocityz");
            double s = Math.sqrt(mx * mx + mz * mz) * 20.0;
            return Math.round(s * 100.0) / 100.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    private static String formatPotionName(String raw, int amp) {
        if (raw == null) raw = "Potion";
        String lower = raw.toLowerCase().replace("potion.", "").replace("effect.", "");
        String name;
        switch (lower) {
            case "movespeed":
            case "speed":
                name = "Speed"; break;
            case "moveslowdown":
            case "slowness":
                name = "Slowness"; break;
            case "digspeed":
            case "haste":
                name = "Haste"; break;
            case "digslowdown":
            case "mining_fatigue":
                name = "Mining Fatigue"; break;
            case "damageboost":
            case "strength":
                name = "Strength"; break;
            case "heal":
            case "instant_health":
                name = "Instant Health"; break;
            case "harm":
            case "instant_damage":
                name = "Instant Damage"; break;
            case "jump":
            case "jump_boost":
                name = "Jump Boost"; break;
            case "confusion":
            case "nausea":
                name = "Nausea"; break;
            case "regeneration":
                name = "Regeneration"; break;
            case "resistance":
                name = "Resistance"; break;
            case "fireresistance":
            case "fire_resistance":
                name = "Fire Resistance"; break;
            case "waterbreathing":
            case "water_breathing":
                name = "Water Breathing"; break;
            case "invisibility":
                name = "Invisibility"; break;
            case "blindness":
                name = "Blindness"; break;
            case "nightvision":
            case "night_vision":
                name = "Night Vision"; break;
            case "hunger":
                name = "Hunger"; break;
            case "weakness":
                name = "Weakness"; break;
            case "poison":
                name = "Poison"; break;
            case "wither":
                name = "Wither"; break;
            case "healthboost":
            case "health_boost":
                name = "Health Boost"; break;
            case "absorption":
                name = "Absorption"; break;
            case "saturation":
                name = "Saturation"; break;
            case "glowing":
                name = "Glowing"; break;
            case "levitation":
                name = "Levitation"; break;
            default:
                if (lower.length() > 0) {
                    name = Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
                } else {
                    name = "Potion";
                }
                break;
        }

        if (amp == 1) name += " II";
        else if (amp == 2) name += " III";
        else if (amp == 3) name += " IV";
        else if (amp == 4) name += " V";
        else if (amp > 4) name += " " + (amp + 1);

        return name;
    }

    public static java.util.List<String> getActivePotionStrings(Object player) {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (player == null) return list;
        try {
            java.util.Collection<?> effects = null;
            Class<?> clazz = player.getClass();
            while (clazz != null && clazz != Object.class) {
                for (java.lang.reflect.Method m : clazz.getDeclaredMethods()) {
                    String mName = m.getName().toLowerCase();
                    if ((mName.equals("method_6120") || mName.contains("effect") || mName.contains("potion") || mName.equals("method_6026")) && m.getParameterTypes().length == 0 && java.util.Collection.class.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        effects = (java.util.Collection<?>) m.invoke(player);
                        break;
                    }
                }
                if (effects != null) break;
                clazz = clazz.getSuperclass();
            }
            if (effects == null) {
                java.lang.reflect.Field fMap = findField(player.getClass(), "field_11913", "statuseffects", "activepotioneffects", "field_6025", "field_70713_u");
                if (fMap != null) {
                    Object map = fMap.get(player);
                    if (map instanceof java.util.Map) {
                        effects = ((java.util.Map<?, ?>) map).values();
                    }
                }
            }
            if (effects != null) {
                for (Object eff : effects) {
                    if (eff == null) continue;
                    String name = "Potion";
                    int duration = 0;
                    int amp = 0;
                    for (java.lang.reflect.Method m : eff.getClass().getMethods()) {
                        if (m.getParameterTypes().length != 0) continue;
                        String mName = m.getName().toLowerCase();
                        try {
                            if ((mName.equals("method_2453") || mName.contains("duration")) && (m.getReturnType() == int.class || Number.class.isAssignableFrom(m.getReturnType()))) {
                                duration = ((Number) m.invoke(eff)).intValue() / 20;
                            } else if ((mName.equals("method_2455") || mName.contains("amplifier")) && (m.getReturnType() == int.class || Number.class.isAssignableFrom(m.getReturnType()))) {
                                amp = ((Number) m.invoke(eff)).intValue();
                            } else if ((mName.equals("method_2456") || mName.contains("name") || mName.contains("translationkey") || mName.equals("method_6038")) && m.getReturnType() == String.class) {
                                Object n = m.invoke(eff);
                                if (n != null) name = n.toString();
                            }
                        } catch (Throwable ignored) {}
                    }
                    if (duration == 0) {
                        java.lang.reflect.Field fDur = findField(eff.getClass(), "field_3191", "duration");
                        java.lang.reflect.Field fAmp = findField(eff.getClass(), "field_3192", "amplifier");
                        if (fDur != null) duration = fDur.getInt(eff) / 20;
                        if (fAmp != null) amp = fAmp.getInt(eff);
                    }
                    String formattedName = formatPotionName(name, amp);
                    int mins = duration / 60;
                    int secs = duration % 60;
                    String time = mins + ":" + (secs < 10 ? "0" + secs : String.valueOf(secs));
                    list.add(formattedName + ": " + time);
                }
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static Object[] getPlayerArmor(Object player) {
        if (player == null) return new Object[4];
        Object[] armor = new Object[4];
        try {
            java.lang.reflect.Field fInv = findField(player.getClass(), "field_3999", "inventory", "field_3971", "field_71071_by");
            if (fInv != null) {
                Object inv = fInv.get(player);
                if (inv != null) {
                    java.lang.reflect.Field fArmor = findField(inv.getClass(), "field_3965", "armor", "field_1699", "field_70460_b");
                    if (fArmor != null) {
                        Object val = fArmor.get(inv);
                        if (val instanceof Object[]) {
                            Object[] arr = (Object[]) val;
                            System.arraycopy(arr, 0, armor, 0, Math.min(arr.length, 4));
                            return armor;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return armor;
    }

    public static String getArmorInfo(Object itemStack) {
        if (itemStack == null) return null;
        try {
            int max = 0;
            int dmg = 0;
            int count = 1;
            for (java.lang.reflect.Method m : itemStack.getClass().getMethods()) {
                if (m.getParameterTypes().length != 0) continue;
                if (m.getReturnType() != int.class && !Number.class.isAssignableFrom(m.getReturnType())) continue;
                String mName = m.getName().toLowerCase();
                try {
                    if (mName.equals("method_3441") || mName.equals("getmaxdamage") || mName.equals("func_77958_k")) {
                        max = ((Number) m.invoke(itemStack)).intValue();
                    } else if (mName.equals("method_3439") || mName.equals("getdamage") || mName.equals("func_77952_i") || mName.equals("getitemdamage")) {
                        dmg = ((Number) m.invoke(itemStack)).intValue();
                    } else if (mName.equals("method_3432") || mName.equals("getcount") || mName.equals("getstacksize") || mName.equals("method_3154")) {
                        count = ((Number) m.invoke(itemStack)).intValue();
                    }
                } catch (Throwable ignored) {}
            }
            if (max == 0) {
                java.lang.reflect.Field fMax = findField(itemStack.getClass(), "maxDamage", "field_3164");
                java.lang.reflect.Field fDmg = findField(itemStack.getClass(), "field_4380", "damage", "field_3158", "itemDamage");
                java.lang.reflect.Field fCount = findField(itemStack.getClass(), "field_4376", "count", "size", "stackSize", "field_3154");
                try {
                    if (fMax != null) max = fMax.getInt(itemStack);
                    if (fDmg != null) dmg = fDmg.getInt(itemStack);
                    if (fCount != null) count = fCount.getInt(itemStack);
                } catch (Throwable ignored) {}
            }
            if (max > 0) {
                int rem = max - dmg;
                return rem + "/" + max;
            } else if (count > 1) {
                return "x" + count;
            }
            return "100%";
        } catch (Throwable ignored) {
            return null;
        }
    }
}
