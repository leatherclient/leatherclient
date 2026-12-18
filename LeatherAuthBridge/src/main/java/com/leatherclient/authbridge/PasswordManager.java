package com.leatherclient.authbridge;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Owns passwords.yml (salted PBKDF2 hashes, not raw SHA-256) and the
 * in-memory failed-login lockout. Kept separate from LeatherAuthBridge so
 * the main plugin class only has to deal with events/commands.
 */
public class PasswordManager {

    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_LENGTH_BYTES = 16;
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCKOUT_MILLIS = 30_000;

    private final SecureRandom random = new SecureRandom();
    private final JavaPlugin plugin;
    private final File file;
    private FileConfiguration config;

    private final Map<UUID, Integer> failedAttempts = new HashMap<>();
    private final Map<UUID, Long> lockedUntil = new HashMap<>();

    public PasswordManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "passwords.yml");
        load();
    }

    private void load() {
        if (!file.exists()) {
            // No passwords.yml resource is bundled in the jar, so saveResource() would throw
            // here - just create an empty config directly instead.
            plugin.getDataFolder().mkdirs();
            config = new YamlConfiguration();
            save();
        } else {
            config = YamlConfiguration.loadConfiguration(file);
        }
    }

    private void save() {
        try {
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save passwords.yml: " + e.getMessage());
        }
    }

    public boolean isRegistered(String lowerName) {
        return config.contains("users." + lowerName + ".hash");
    }

    public void register(String lowerName, String password) {
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        random.nextBytes(salt);

        config.set("users." + lowerName + ".salt", Base64.getEncoder().encodeToString(salt));
        config.set("users." + lowerName + ".hash", hash(password, salt));
        save();
    }

    public boolean checkPassword(String lowerName, String password) {
        String saltB64 = config.getString("users." + lowerName + ".salt");
        String storedHash = config.getString("users." + lowerName + ".hash");
        if (saltB64 == null || storedHash == null) return false;

        byte[] salt = Base64.getDecoder().decode(saltB64);
        return constantTimeEquals(hash(password, salt), storedHash);
    }

    private String hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hashed = factory.generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(hashed);
        } catch (Exception e) {
            throw new RuntimeException("Failed to hash password", e);
        }
    }

    // Avoids leaking timing info about how many leading bytes matched
    private boolean constantTimeEquals(String a, String b) {
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        if (aBytes.length != bBytes.length) return false;

        int result = 0;
        for (int i = 0; i < aBytes.length; i++) {
            result |= aBytes[i] ^ bBytes[i];
        }
        return result == 0;
    }


    public long getLockoutRemainingMillis(UUID uuid) {
        Long until = lockedUntil.get(uuid);
        if (until == null) return 0;
        return Math.max(0, until - System.currentTimeMillis());
    }

    public void recordFailedAttempt(UUID uuid) {
        int attempts = failedAttempts.merge(uuid, 1, Integer::sum);
        if (attempts >= MAX_ATTEMPTS) {
            lockedUntil.put(uuid, System.currentTimeMillis() + LOCKOUT_MILLIS);
            failedAttempts.remove(uuid);
        }
    }

    public void recordSuccess(UUID uuid) {
        failedAttempts.remove(uuid);
        lockedUntil.remove(uuid);
    }

    public void forget(UUID uuid) {
        failedAttempts.remove(uuid);
        lockedUntil.remove(uuid);
    }
}
