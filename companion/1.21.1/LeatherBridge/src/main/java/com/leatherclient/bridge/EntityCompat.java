package com.leatherclient.bridge;

import net.minecraft.client.util.SkinTextures;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;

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
        return entity instanceof Entity value ? value.getYaw() : 0.0f;
    }

    public static double distance(Object first, Object second) {
        if (!(first instanceof Entity a) || !(second instanceof Entity b)) return 0.0;
        return position(a).distanceTo(position(b));
    }

    public static double getSpeed(Object player) {
        if (!(player instanceof Entity entity)) return 0.0;
        Vec3d velocity = entity.getVelocity();
        return Math.round(Math.hypot(velocity.x, velocity.z) * 2000.0) / 100.0;
    }

    public static List<String> getActivePotionStrings(Object player) {
        List<String> result = new ArrayList<>();
        if (!(player instanceof LivingEntity living)) return result;
        for (StatusEffectInstance effect : living.getStatusEffects()) {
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
        if (!(player instanceof PlayerEntity entity)) return result;
        result[0] = entity.getEquippedStack(EquipmentSlot.FEET);
        result[1] = entity.getEquippedStack(EquipmentSlot.LEGS);
        result[2] = entity.getEquippedStack(EquipmentSlot.CHEST);
        result[3] = entity.getEquippedStack(EquipmentSlot.HEAD);
        return result;
    }

    public static java.util.List<StatusEffectInstance> getActivePotionEffects(Object player) {
        if (!(player instanceof LivingEntity living)) return java.util.Collections.emptyList();
        return new ArrayList<>(living.getStatusEffects());
    }

    public static String getArmorInfo(Object stack) {
        if (!(stack instanceof ItemStack item) || item.isEmpty()) return null;
        if (item.isDamageable()) return (item.getMaxDamage() - item.getDamage()) + "/" + item.getMaxDamage();
        return item.getCount() > 1 ? "x" + item.getCount() : "100%";
    }

    // Entity.getPos() crashed with NoSuchMethodError on 1.21.11 (PvPMixin's onAttackEntity calls
    // it every hit). Rather than guess among the several other no-arg Vec3d-returning Entity
    // methods (getEyePos, getVelocity, etc. - grabbing the wrong one silently would be worse than
    // crashing), try the known name first and fall back to raw coordinates, which are guaranteed
    // stable since they're the entity's actual backing fields, not a derived accessor.
    private static Method positionMethod;
    private static boolean positionInit = false;

    public static Vec3d position(Entity entity) {
        if (!positionInit) {
            positionInit = true;
            try {
                positionMethod = Entity.class.getMethod("getPos");
            } catch (NoSuchMethodException ignored) {
            }
        }
        try {
            if (positionMethod != null) {
                return (Vec3d) positionMethod.invoke(entity);
            }
        } catch (Throwable ignored) {
        }
        return new Vec3d(entity.getX(), entity.getY(), entity.getZ());
    }

    // SkinTextures' shape has changed release to release, not just its constructor arg count.
    // 1.21.1 is a flat 6-component record (texture, textureUrl, cape, elytra, model, secure)
    // with cape/elytra as bare Identifiers. 1.21.11 replaced that with a 5-component record
    // (body, cape, elytra, model, secure) where every texture slot is wrapped in an
    // AssetInfo.TextureAsset instead of a raw Identifier, and added a
    // withOverride(SkinOverride) method for partial updates instead of a flat constructor call.
    // Try the old shape first (still works unmodified on 1.21.1), then the new one.
    public static SkinTextures withCape(SkinTextures original, Identifier cape, Identifier elytra) {
        return withSkin(original, null, null, cape, elytra);
    }

    /** Replaces any combination of body skin texture, skin model ("classic"/"slim") and cape. */
    public static SkinTextures withSkin(SkinTextures original, Identifier skin, String modelName, Identifier cape, Identifier elytra) {
        Object model = resolveSkinModel(original, modelName);
        boolean legacyOk = false;
        try {
            for (Constructor<?> c : SkinTextures.class.getConstructors()) {
                if (c.getParameterCount() == 6) {
                    Object[] args = {
                        skin != null ? skin : original.texture(),
                        original.textureUrl(),
                        cape != null ? cape : original.capeTexture(),
                        elytra != null ? elytra : original.elytraTexture(),
                        model != null ? model : original.model(),
                        original.secure()
                    };
                    SkinTextures result = (SkinTextures) c.newInstance(args);
                    legacyOk = true;
                    return result;
                }
            }
        } catch (Throwable t) {
            if (!legacyOk) {
                System.out.println("[LeatherBridge] EntityCompat.withSkin legacy path threw: " + t);
            }
        }

        try {
            SkinTextures viaOverride = withSkinOverride(original, skin, modelName != null ? model : null, cape, elytra);
            if (viaOverride != null) {
                return viaOverride;
            }
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] EntityCompat.withSkin withOverride path threw: " + t);
        }
        System.out.println("[LeatherBridge] EntityCompat.withSkin found no working path - custom skin not applied");
        return original;
    }

    private static Object resolveSkinModel(SkinTextures original, String modelName) {
        Object current;
        try {
            current = original.model();
        } catch (Throwable t) {
            return null;
        }
        if (current == null || modelName == null || modelName.isEmpty()) return current;
        try {
            Class<?> cls = current.getClass();
            if (cls.isEnum()) {
                String want = modelName.toLowerCase();
                for (Object constant : cls.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equalsIgnoreCase(modelName)) return constant;
                }
                for (Object constant : cls.getEnumConstants()) {
                    String n = ((Enum<?>) constant).name().toLowerCase();
                    if ((want.equals("slim") && n.contains("slim")) || (want.equals("classic") && n.contains("classic"))) return constant;
                }
            }
        } catch (Throwable ignored) {
        }
        return current;
    }

    // 1.21.11 path: find "withOverride(SkinOverride) -> SkinTextures" and its nested override
    // record (4 Optional components: body, cape, elytra, model) by shape rather than by name -
    // both are obfuscated to intermediary IDs at runtime same as everywhere else in this class.
    private static SkinTextures withSkinOverride(SkinTextures original, Identifier skin, Object model, Identifier cape, Identifier elytra) throws Exception {
        Method withOverride = null;
        Class<?> overrideType = null;
        for (Method m : SkinTextures.class.getMethods()) {
            if (m.getReturnType() == SkinTextures.class && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].getEnclosingClass() == SkinTextures.class) {
                withOverride = m;
                overrideType = m.getParameterTypes()[0];
                break;
            }
        }
        if (withOverride == null) {
            System.out.println("[LeatherBridge] EntityCompat.withSkin found NO withOverride(SkinOverride) method on SkinTextures");
            return null;
        }

        Constructor<?> overrideCtor = null;
        Type textureAssetType = null;
        for (Constructor<?> c : overrideType.getDeclaredConstructors()) {
            Class<?>[] params = c.getParameterTypes();
            if (params.length == 4 && params[0] == Optional.class && params[1] == Optional.class
                    && params[2] == Optional.class && params[3] == Optional.class) {
                overrideCtor = c;
                Type generic = c.getGenericParameterTypes()[0]; // body slot: body, cape, elytra, model
                if (generic instanceof ParameterizedType pt) {
                    textureAssetType = pt.getActualTypeArguments()[0];
                }
                break;
            }
        }
        if (overrideCtor == null) {
            System.out.println("[LeatherBridge] EntityCompat.withSkin found NO 4-arg Optional constructor on " + overrideType);
            return null;
        }
        if (!(textureAssetType instanceof Class<?> assetInterface)) {
            System.out.println("[LeatherBridge] EntityCompat.withSkin could not resolve the body slot's generic type (got " + textureAssetType + ")");
            return null;
        }

        // Prefer a 2-arg (Identifier id, Identifier texturePath) constructor over the 1-arg
        // convenience one findSiblingCtor would otherwise find. Confirmed via logging that the
        // 1-arg ctor auto-derives texturePath as "textures/" + id + ".png" (e.g.
        // "leathercompanion:textures/dynamic_cape_1.png") - a DIFFERENT identifier than the one
        // this texture is actually registered under in TextureManager (the raw
        // "leathercompanion:dynamic_cape_1"). Whichever field the renderer actually binds from,
        // setting both explicitly to our real registered identifier guarantees they match it.
        Constructor<?> dualCtor = null;
        for (Constructor<?> c : assetInterface.getDeclaredConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 2 && p[0] == Identifier.class && p[1] == Identifier.class) {
                c.setAccessible(true);
                dualCtor = c;
                break;
            }
        }

        final Constructor<?> dualCtorFinal = dualCtor;
        java.util.function.Function<Identifier, Object> makeAsset = id -> {
            try {
                if (dualCtorFinal != null) return dualCtorFinal.newInstance(id, id);
                Constructor<?> single = findSiblingCtor(assetInterface, id);
                if (single == null) return null;
                return single.newInstance(id);
            } catch (Throwable t) {
                return null;
            }
        };

        Optional<Object> bodyAsset = Optional.empty();
        if (skin != null) {
            Object a = makeAsset.apply(skin);
            if (a == null) {
                System.out.println("[LeatherBridge] EntityCompat.withSkin found NO Identifier-wrapping implementation of " + assetInterface);
                return null;
            }
            bodyAsset = Optional.of(a);
        }
        Optional<Object> capeAsset = Optional.empty();
        if (cape != null) {
            Object a = makeAsset.apply(cape);
            if (a == null) {
                System.out.println("[LeatherBridge] EntityCompat.withSkin found NO Identifier-wrapping implementation of " + assetInterface);
                return null;
            }
            capeAsset = Optional.of(a);
        }
        Optional<Object> elytraAsset = Optional.empty();
        if (elytra != null) {
            Object a = makeAsset.apply(elytra);
            if (a == null) {
                System.out.println("[LeatherBridge] EntityCompat.withSkin found NO Identifier-wrapping implementation of " + assetInterface);
                return null;
            }
            elytraAsset = Optional.of(a);
        }
        Optional<Object> modelOpt = model != null ? Optional.of(model) : Optional.empty();

        overrideCtor.setAccessible(true);
        Object override = overrideCtor.newInstance(bodyAsset, capeAsset, elytraAsset, modelOpt);
        return (SkinTextures) withOverride.invoke(original, override);
    }

    // Package-visible: locates a constructor taking exactly one argument compatible with `arg`
    // that produces a `targetType`-compatible instance, used wherever a Style/record setter that
    // used to take a raw value (an Identifier, say) now wants a small wrapper type instead,
    // without needing to know the wrapper's obfuscated name.
    //
    // `targetType` isn't always an interface needing a separate implementation found nearby - a
    // generic type argument can resolve directly to the concrete wrapper class itself (seen on
    // SkinOverride's cape slot: Optional<AssetInfo.TextureAssetInfo>, not Optional<TextureAsset>).
    // Try using it directly first. Only if that fails - genuinely an interface, like
    // StyleSpriteSource - fall back to searching for an implementation: AssetInfo.TextureAsset's
    // impls (TextureAssetInfo etc.) are declared as SIBLINGS under AssetInfo, the interface's own
    // enclosing class; StyleSpriteSource's impls (Font, Player, Sprite) are declared INSIDE
    // StyleSpriteSource itself, which has no enclosing class at all - a top-level interface. Check
    // both spots rather than assuming one shape.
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

    // getEffectType() has returned either a RegistryEntry<StatusEffect> (needing .value()) or a
    // plain StatusEffect directly across versions. Try the RegistryEntry unwrap first, fall back
    // to treating the result as the StatusEffect itself.
    public static String statusEffectName(StatusEffectInstance effect) {
        Object effectType = effect.getEffectType();
        try {
            Method valueMethod = effectType.getClass().getMethod("value");
            Object statusEffect = valueMethod.invoke(effectType);
            return nameOf(statusEffect);
        } catch (NoSuchMethodException e) {
            return nameOf(effectType);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String nameOf(Object statusEffect) {
        try {
            Method getNameMethod = statusEffect.getClass().getMethod("getName");
            Text name = (Text) getNameMethod.invoke(statusEffect);
            return name.getString();
        } catch (Throwable t) {
            return "";
        }
    }
}
