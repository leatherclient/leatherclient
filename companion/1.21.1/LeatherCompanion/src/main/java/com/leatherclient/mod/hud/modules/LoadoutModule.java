package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;

// Saves which item belongs in each hotbar slot, and puts them back on a key press. Not a HUD panel: while the module is
// on, the save key (the module's keybind) and the load key work; while it's off they do nothing. Items move with the
// same number-key swap the inventory screen uses, one per tick, so the server sees ordinary clicks.
public class LoadoutModule extends HudModule {
    private static final int HOTBAR_SIZE = 9, INVENTORY_SIZE = 36, HOTBAR_SLOT_OFFSET = 36; // screen id of hotbar slot 0

    private boolean wasSaveDown, wasLoadDown;
    private boolean loading;

    public LoadoutModule() {
        super("Loadout", 0, 0);
    }

    @Override
    public boolean isMovable() { return false; }

    @Override
    public boolean keybindTogglesModule() { return false; }

    @Override
    public void tick(MinecraftClient client) {
        boolean saveDown = getKeybind() > 0 && com.leatherclient.bridge.InputCompat.isKeyPressed(getKeybind());
        int loadKey = LeatherConfig.getLoadoutLoadKey();
        boolean loadDown = loadKey > 0 && com.leatherclient.bridge.InputCompat.isKeyPressed(loadKey);
        boolean savePressed = saveDown && !wasSaveDown, loadPressed = loadDown && !wasLoadDown;
        wasSaveDown = saveDown;
        wasLoadDown = loadDown;

        if (!isEnabled() || client.player == null || client.interactionManager == null) {
            loading = false;
            return;
        }
        if (savePressed) save(client);
        if (loadPressed) {
            if (hasLoadout()) loading = true;
            else com.leatherclient.mod.network.LeatherNetworkClient.chatFeedback("No loadout saved yet", false);
        }
        if (loading) loading = moveNextItem(client);
    }

    private static boolean hasLoadout() {
        for (String id : LeatherConfig.getHotbarLoadout()) if (id != null) return true;
        return false;
    }

    private void save(MinecraftClient client) {
        PlayerInventory inventory = client.player.getInventory();
        String[] loadout = new String[HOTBAR_SIZE];
        for (int slot = 0; slot < HOTBAR_SIZE; slot++) loadout[slot] = idOf(inventory.getStack(slot));
        LeatherConfig.setHotbarLoadout(loadout);
        com.leatherclient.mod.network.LeatherNetworkClient.chatFeedback("Loadout saved", true);
    }

    private static String idOf(ItemStack stack) {
        return stack.isEmpty() ? null : Registries.ITEM.getId(stack.getItem()).toString();
    }

    // Does one swap; false once every slot that can be filled is right.
    private boolean moveNextItem(MinecraftClient client) {
        PlayerInventory inventory = client.player.getInventory();
        String[] loadout = LeatherConfig.getHotbarLoadout();
        for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
            String wanted = loadout[slot];
            if (wanted == null || wanted.equals(idOf(inventory.getStack(slot)))) continue;
            int source = findSource(inventory, loadout, wanted);
            if (source < 0) continue; // don't have it right now; leave the slot as it is
            int screenSlot = source < HOTBAR_SIZE ? HOTBAR_SLOT_OFFSET + source : source;
            client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId, screenSlot, slot, SlotActionType.SWAP, client.player);
            return true;
        }
        return false;
    }

    // Prefers the main inventory, and never takes from a hotbar slot that already holds what belongs there.
    private static int findSource(PlayerInventory inventory, String[] loadout, String wanted) {
        for (int i = HOTBAR_SIZE; i < INVENTORY_SIZE; i++) {
            if (wanted.equals(idOf(inventory.getStack(i)))) return i;
        }
        for (int i = 0; i < HOTBAR_SIZE; i++) {
            if (wanted.equals(idOf(inventory.getStack(i))) && !wanted.equals(loadout[i])) return i;
        }
        return -1;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
    }
}
