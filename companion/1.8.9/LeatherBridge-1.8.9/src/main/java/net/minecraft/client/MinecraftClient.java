package net.minecraft.client;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.util.Window;
import net.minecraft.client.util.Session;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.texture.StatusEffectSpriteManager;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.hud.InGameHud;

public class MinecraftClient {
    public TextRenderer textRenderer = new TextRenderer();
    public Keyboard keyboard = new Keyboard();
    public ClientPlayerEntity player = new ClientPlayerEntity();
    public Session session = new Session();
    public GameOptions options = new GameOptions();
    public ClientPlayerInteractionManager interactionManager = new ClientPlayerInteractionManager();
    public Screen currentScreen;
    public InGameHud inGameHud;

    public static MinecraftClient getInstance() {
        return new MinecraftClient();
    }
    public Window getWindow() {
        return new Window();
    }
    public Session getSession() {
        return session;
    }
    public ClientPlayNetworkHandler getNetworkHandler() {
        return new ClientPlayNetworkHandler();
    }
    public StatusEffectSpriteManager getStatusEffectSpriteManager() {
        return new StatusEffectSpriteManager();
    }
    public TextureManager getTextureManager() {
        return null; // Compile-time declaration; Loom maps this call to the game's real method.
    }
    public ServerInfo getCurrentServerEntry() {
        return new ServerInfo();
    }
    public static int getCurrentFps() {
        return 60;
    }
    public void execute(Runnable runnable) {
        if (runnable != null) runnable.run();
    }
    public void setScreen(Screen screen) {
        this.currentScreen = screen;
    }
    public void openScreen(Screen screen) {
        this.currentScreen = screen;
    }
}
