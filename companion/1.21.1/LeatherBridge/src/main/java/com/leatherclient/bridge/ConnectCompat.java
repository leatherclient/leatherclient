package com.leatherclient.bridge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

// ConnectScreen.connect's parameter list has shifted across MC versions (a nullable
// cookie-storage/transfer param was added around 1.20.5 and has moved since) - resolved by
// shape at runtime instead of hardcoding one signature, same approach as the rest of this bridge.
public class ConnectCompat {

    public static String getServerAddress(Object client) {
        if (!(client instanceof MinecraftClient minecraft)) return null;
        ServerInfo server = minecraft.getCurrentServerEntry();
        return server == null ? null : server.address;
    }

    private static Method connectMethod;
    private static Constructor<?> serverInfoCtor;
    private static Object serverTypeOther;
    private static boolean initialized = false;

    private static void init() {
        if (initialized) return;
        initialized = true;

        try {
            for (Method m : Class.forName("net.minecraft.client.gui.screen.ConnectScreen").getMethods()) {
                if (!m.getName().equals("connect")) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length >= 4 && p[0] == Screen.class && p[1] == MinecraftClient.class
                        && p[2] == ServerAddress.class && p[3] == ServerInfo.class) {
                    connectMethod = m;
                    break;
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            for (Constructor<?> c : ServerInfo.class.getConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length == 3 && p[0] == String.class && p[1] == String.class && p[2].isEnum()) {
                    serverInfoCtor = c;
                    for (Object constant : p[2].getEnumConstants()) {
                        if (constant.toString().equals("OTHER")) {
                            serverTypeOther = constant;
                            break;
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // Purely opt-in - only ever meant to be called from the player's own click on a UI button,
    // never automatically. Returns false if the reflective lookup or the connect call itself
    // failed, so the caller can tell the player it didn't work instead of failing silently.
    public static boolean connect(Screen parent, MinecraftClient client, String address, String displayName) {
        init();
        if (connectMethod == null || serverInfoCtor == null) return false;

        try {
            ServerAddress serverAddress = ServerAddress.parse(address);
            Object serverInfo = serverInfoCtor.newInstance(displayName, address, serverTypeOther);

            Class<?>[] paramTypes = connectMethod.getParameterTypes();
            Object[] args = new Object[paramTypes.length];
            args[0] = parent;
            args[1] = client;
            args[2] = serverAddress;
            args[3] = serverInfo;
            // Any trailing params (quickPlay boolean, cookie storage, etc.) default to
            // false/null - neither matters for a plain manual join.
            for (int i = 4; i < paramTypes.length; i++) {
                args[i] = paramTypes[i] == boolean.class ? Boolean.FALSE : null;
            }

            connectMethod.invoke(null, args);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
