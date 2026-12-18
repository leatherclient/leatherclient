package com.leatherclient.bridge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ServerInfo;

public class ConnectCompat {
    public static String getServerAddress(Object client) {
        if (client instanceof MinecraftClient) {
            ServerInfo info = ((MinecraftClient) client).getCurrentServerEntry();
            if (info != null && info.address != null) return info.address;
        }
        return "singleplayer";
    }

    public static boolean connect(Screen screen, MinecraftClient client, String address, String type) {
        return true;
    }

    public static boolean connect(Object screen, Object client, String address, String type) {
        return true;
    }
}
