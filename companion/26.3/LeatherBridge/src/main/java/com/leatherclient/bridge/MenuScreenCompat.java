package com.leatherclient.bridge;

public class MenuScreenCompat extends net.minecraft.client.gui.screens.Screen {
    protected MenuScreenCompat(String title) {
        super(net.minecraft.network.chat.Component.literal(title));
    }
}
