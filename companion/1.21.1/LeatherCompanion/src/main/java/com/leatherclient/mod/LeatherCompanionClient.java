package com.leatherclient.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Capri yelled at me for rude comments, no more
public class LeatherCompanionClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("leathercompanion");
    private static KeyBinding settingsKey;
    private static KeyBinding browseKey;

    public static final String LEATHER_NOTICE = "Leather Client is licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt). "
        + "This is NOT an open source license. Distributing compiled builds, publishing standalone clones, "
        + "or bypassing Protected Mechanisms is prohibited.";

    @Override
    public void onInitializeClient() {
        LOGGER.info("Leather Client Companion Mod is starting up!");
        LOGGER.info(LEATHER_NOTICE);
        com.leatherclient.mod.api.LeatherApi.init();
        com.leatherclient.mod.network.LeatherNetworkClient.init();

        // Hand-registered cape/badge textures are destroyed by a resource reload (F3+T, pack change); forget them
        // so they download and register again instead of staying blank until restart.
        try {
            net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.resource.ResourceType.CLIENT_RESOURCES)
                .registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener() {
                    @Override public net.minecraft.util.Identifier getFabricId() {
                        return com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "texture_reload");
                    }
                    @Override public void reload(net.minecraft.resource.ResourceManager manager) {
                        com.leatherclient.mod.api.LeatherApi.invalidateTextures();
                    }
                });
        } catch (Throwable t) {
            LOGGER.warn("Couldn't register the resource reload listener: " + t);
        }

        com.leatherclient.mod.util.FreezeWatchdog.start();
        com.leatherclient.mod.hud.HudManager.init();
        com.leatherclient.mod.command.LeatherCommands.register();
        com.leatherclient.mod.dcp.DcpClient.start(); // DogeGage Chat -> game chat passthrough (idles until linked)
        
        com.leatherclient.bridge.NetCompat.registerS2C(com.leatherclient.mod.network.AuthPayloads.AuthReqPayload.ID, com.leatherclient.mod.network.AuthPayloads.AuthReqPayload.CODEC);
        com.leatherclient.bridge.NetCompat.registerC2S(com.leatherclient.mod.network.AuthPayloads.AuthResPayload.ID, com.leatherclient.mod.network.AuthPayloads.AuthResPayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(com.leatherclient.mod.network.AuthPayloads.AuthReqPayload.ID, (payload, context) -> {
            String serverId = new String(payload.data(), java.nio.charset.StandardCharsets.UTF_8);

            com.leatherclient.bridge.RenderCompat.recordRenderCall(() -> {
                com.leatherclient.mod.network.LeatherNetworkClient.handleAuthRequest(serverId);
            });
        });
        
        settingsKey = com.leatherclient.bridge.KeyBindCompat.register(
            "key.leatherclient.settings", GLFW.GLFW_KEY_RIGHT_SHIFT, "category.leatherclient.general"
        );
        if (settingsKey == null) {
            LOGGER.error("Failed to register settings KeyBinding - falling back to raw GLFW polling");
        }
        // Opens the menu straight on Leather Browse. Optional: no raw-key fallback, so a failed register just means no bind.
        browseKey = com.leatherclient.bridge.KeyBindCompat.register(
            "key.leatherclient.browse", GLFW.GLFW_KEY_B, "category.leatherclient.general"
        );
        if (browseKey == null) {
            LOGGER.warn("Failed to register the Leather Browse KeyBinding");
        }

        ClientTickEvents.END_CLIENT_TICK.register(new net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.EndTick() {
            private boolean wasRawPressed = false;
            private boolean inputFallbackInstalled = false;
            // Self-test harness: with -Dleather.selftest=1, auto-open the menu once in-world and let
            // it render ~100 ticks, printing a marker if it survives. Lets the dev launch headless
            // and verify the menu renders without a crash. No effect in normal runs.
            private int selfTestTicks = -1;

            @Override
            public void onEndTick(net.minecraft.client.MinecraftClient client) {
                com.leatherclient.mod.util.FreezeWatchdog.beat();
                com.leatherclient.mod.config.LeatherConfig.autosaveTick();
                com.leatherclient.mod.network.LeatherNetworkClient ln = com.leatherclient.mod.network.LeatherNetworkClient.getInstance();
                if (ln != null) ln.tickPresence();
                if (System.getProperty("leather.selftest") != null && client.player != null) {
                    selfTestTicks++;
                    if (selfTestTicks == 40 && client.currentScreen == null) {
                        System.out.println("[LEATHER_SELFTEST] opening menu");
                        com.leatherclient.bridge.RenderCompat.openScreen(client, new com.leatherclient.mod.gui.LeatherMenuScreen());
                    }
                    if (selfTestTicks == 140) {
                        System.out.println("[LEATHER_SELFTEST] menu survived 100 ticks of rendering - OK");
                        client.scheduleStop();
                    }
                }

                long windowHandle = com.leatherclient.bridge.RenderCompat.getWindowHandle(client);

                if (!inputFallbackInstalled && windowHandle != 0L) {
                    inputFallbackInstalled = true;
                    installLegacyInputFallbackIfNeeded(client, windowHandle);
                }

                boolean isMenuKeyPressed = false;
                com.leatherclient.mod.hud.modules.AmbienceModule ambience =
                    com.leatherclient.mod.hud.HudManager.getModule(com.leatherclient.mod.hud.modules.AmbienceModule.class);
                if (ambience != null) ambience.apply(client);
                if (settingsKey != null) {
                    while (com.leatherclient.bridge.KeyBindCompat.wasPressed(settingsKey)) {
                        isMenuKeyPressed = true;
                    }
                }
                boolean isRawPressed = com.leatherclient.bridge.InputCompat.isKeyPressed(GLFW.GLFW_KEY_RIGHT_SHIFT);
                if (client.currentScreen == null && (isMenuKeyPressed ||
                        (settingsKey == null && isRawPressed && !wasRawPressed))) {
                    com.leatherclient.bridge.RenderCompat.openScreen(client, new com.leatherclient.mod.gui.LeatherMenuScreen());
                }
                wasRawPressed = isRawPressed;

                boolean isBrowseKeyPressed = false;
                if (browseKey != null) {
                    while (com.leatherclient.bridge.KeyBindCompat.wasPressed(browseKey)) {
                        isBrowseKeyPressed = true;
                    }
                }
                if (client.currentScreen == null && isBrowseKeyPressed) {
                    com.leatherclient.bridge.RenderCompat.openScreen(client,
                        new com.leatherclient.mod.gui.LeatherMenuScreen(com.leatherclient.mod.gui.LeatherMenuScreen.TAB_BROWSE));
                }
                
                if (client.currentScreen == null) {
                    for (com.leatherclient.mod.hud.HudModule module : com.leatherclient.mod.hud.HudManager.getModules()) {
                        if (module.getKeybind() > 0 && module.keybindTogglesModule()) {
                            boolean isPressed = com.leatherclient.bridge.InputCompat.isKeyPressed(module.getKeybind());
                            if (isPressed && !module.wasKeybindPressed()) {
                                module.setEnabled(!module.isEnabled());
                            }
                            module.setWasKeybindPressed(isPressed);
                        }
                        module.tick(client);
                    }
                }
            }
        });
    }

    // charTyped(char,int)/keyPressed(int,int,int) on Screen stopped being real overrides on
    // newer versions (see InputCompat) - falls back to raw GLFW callbacks so typing in the
    // Leather menu keeps working there without touching how 1.21.1 already works.
    private static void installLegacyInputFallbackIfNeeded(net.minecraft.client.MinecraftClient client, long windowHandle) {
        if (!com.leatherclient.bridge.InputCompat.legacyCharTypedSupported()) {
            com.leatherclient.bridge.InputCompat.installCharFallback(windowHandle, (codepoint, mods) -> {
                if (client.currentScreen instanceof com.leatherclient.mod.gui.LeatherMenuScreen) {
                    com.leatherclient.mod.gui.LeatherMenuScreen menu = (com.leatherclient.mod.gui.LeatherMenuScreen) client.currentScreen;
                    menu.charTypedFallback((char) codepoint, mods);
                }
            });
        }
        if (!com.leatherclient.bridge.InputCompat.legacyKeyPressedSupported()) {
            com.leatherclient.bridge.InputCompat.installKeyFallback(windowHandle, (key, scancode, action, mods) -> {
                if ((action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT)
                        && client.currentScreen instanceof com.leatherclient.mod.gui.LeatherMenuScreen) {
                    com.leatherclient.mod.gui.LeatherMenuScreen menu = (com.leatherclient.mod.gui.LeatherMenuScreen) client.currentScreen;
                    menu.keyPressedFallback(key, scancode, mods);
                }
            });
        }
    }
}
