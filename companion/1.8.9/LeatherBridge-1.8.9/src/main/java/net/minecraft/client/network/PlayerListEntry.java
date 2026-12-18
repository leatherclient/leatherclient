package net.minecraft.client.network;

import com.mojang.authlib.GameProfile;

public class PlayerListEntry {
    public int getLatency() { return 0; }
    public GameProfile getProfile() { return new GameProfile(null, "Player"); }
}
