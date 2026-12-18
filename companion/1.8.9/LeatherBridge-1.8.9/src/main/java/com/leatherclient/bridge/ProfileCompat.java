package com.leatherclient.bridge;

import com.mojang.authlib.GameProfile;
import java.util.UUID;

public class ProfileCompat {

    public static String profileName(GameProfile profile) {
        return profile != null ? profile.getName() : null;
    }

    public static UUID profileId(GameProfile profile) {
        return profile != null ? profile.getId() : null;
    }
}
