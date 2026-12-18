package com.leatherclient.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

// Joins a server from the Leather UI without an intermediate vanilla screen. 26.x exposes
// ConnectScreen.startConnecting(parent, client, address, serverData, quickPlay, transferState) -
// no reflection needed any more: the shape is fixed in the version this builds against.
public class ConnectCompat {

    public static String getServerAddress(Object client) {
        if (!(client instanceof Minecraft minecraft)) return null;
        ServerData server = minecraft.getCurrentServer();
        return server == null ? null : server.ip;
    }

    // Purely opt-in - only ever meant to be called from the player's own click on a UI button,
    // never automatically. Returns false if the connect call itself failed, so the caller can
    // tell the player it didn't work instead of failing silently.
    public static boolean connect(Screen parent, Minecraft client, String address, String displayName) {
        try {
            ServerAddress serverAddress = ServerAddress.parseString(address);
            ServerData serverData = new ServerData(displayName, address, ServerData.Type.OTHER);
            ConnectScreen.startConnecting(parent, client, serverAddress, serverData, false, null);
            return true;
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] ConnectCompat.connect failed: " + t);
            return false;
        }
    }
}
