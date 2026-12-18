package com.leatherclient.authbridge;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

// Real vanilla UI (the Dialog system, 1.21.6+) for login/register instead of typed chat
// commands. Chat commands (/login, /register) still work underneath as the fallback - this is
// just a nicer front door to the exact same PasswordManager checks.
public class DialogAuth implements Listener {

    private static final NamespacedKey LOGIN_SUBMIT = new NamespacedKey("leather", "login_submit");
    private static final NamespacedKey REGISTER_SUBMIT = new NamespacedKey("leather", "register_submit");

    private final LeatherAuthBridge plugin;
    private final PasswordManager passwordManager;

    public DialogAuth(LeatherAuthBridge plugin, PasswordManager passwordManager) {
        this.plugin = plugin;
        this.passwordManager = passwordManager;
    }

    public void showRegister(Player player) {
        Dialog dialog = Dialog.create(builder -> builder
            .empty()
            .base(DialogBase.builder(Component.text("Register - Leather Network", NamedTextColor.GOLD, TextDecoration.BOLD))
                .body(java.util.List.of(DialogBody.plainMessage(
                    Component.text("This password only protects your name on THIS server. It's separate from your Minecraft/Microsoft password, and from your Leather Network account - don't reuse a password you use anywhere else.", NamedTextColor.GRAY)
                )))
                .inputs(java.util.List.of(
                    DialogInput.text("password1", Component.text("Password")).build(),
                    DialogInput.text("password2", Component.text("Confirm Password")).build()
                ))
                .build())
            .type(DialogType.confirmation(
                ActionButton.builder(Component.text("Register", NamedTextColor.GREEN))
                    .action(DialogAction.customClick(REGISTER_SUBMIT, null))
                    .build(),
                ActionButton.builder(Component.text("Use /register instead", NamedTextColor.GRAY)).build()
            ))
        );
        player.showDialog(dialog);
    }

    public void showLogin(Player player) {
        Dialog dialog = Dialog.create(builder -> builder
            .empty()
            .base(DialogBase.builder(Component.text("Login - Leather Network", NamedTextColor.GOLD, TextDecoration.BOLD))
                .body(java.util.List.of(DialogBody.plainMessage(
                    Component.text("Enter your password to continue.", NamedTextColor.GRAY)
                )))
                .inputs(java.util.List.of(DialogInput.text("password", Component.text("Password")).build()))
                .build())
            .type(DialogType.confirmation(
                ActionButton.builder(Component.text("Login", NamedTextColor.GREEN))
                    .action(DialogAction.customClick(LOGIN_SUBMIT, null))
                    .build(),
                ActionButton.builder(Component.text("Use /login instead", NamedTextColor.GRAY)).build()
            ))
        );
        player.showDialog(dialog);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        // PlayerCustomClickEvent has no getPlayer() - the player comes from its connection.
        if (!(event.getCommonConnection() instanceof io.papermc.paper.connection.PlayerGameConnection gameConnection)) return;
        Player player = gameConnection.getPlayer();
        String name = player.getName().toLowerCase();

        if (event.getIdentifier().equals(REGISTER_SUBMIT)) {
            String p1 = event.getDialogResponseView() != null ? event.getDialogResponseView().getText("password1") : null;
            String p2 = event.getDialogResponseView() != null ? event.getDialogResponseView().getText("password2") : null;
            plugin.attemptRegister(player, p1, p2);
        } else if (event.getIdentifier().equals(LOGIN_SUBMIT)) {
            String p = event.getDialogResponseView() != null ? event.getDialogResponseView().getText("password") : null;
            plugin.attemptLogin(player, p);
        }
    }
}
