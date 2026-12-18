package com.leatherclient.mod.command;

import com.leatherclient.mod.gui.LeatherMenuScreen;
import com.leatherclient.mod.gui.social.SocialDashboard;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

// Backs the clickable Accept/Decline/Reply/Block words in chat notifications. These run
// entirely client-side (never touch the real server's command dispatcher or chat).
public class LeatherCommands {
    // /dogegage dcp reply <message> | message <name> <message> | send <name> <file>
    private static void registerDogegage() {
        com.mojang.brigadier.suggestion.SuggestionProvider<FabricClientCommandSource> names = (ctx, builder) -> {
            for (String n : com.leatherclient.mod.dcp.DcpClient.chatNames()) builder.suggest(n.contains(" ") ? "\"" + n + "\"" : n);
            return builder.buildFuture();
        };
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            literal("dogegage")
                .then(literal("dcp")
                    .then(literal("test").executes(ctx -> {
                        // Preview the alert style with sample messages (honours the Message alerts setting)
                        com.leatherclient.mod.util.MessageAlerts.incoming("DCP", com.leatherclient.mod.util.MessageAlerts.DCP_COLOR, "Sample friend", "This is how a DCP message looks.", () -> dcpSay("Sample DCP message (alerts set to chat)"));
                        com.leatherclient.mod.util.MessageAlerts.incoming("Leather", com.leatherclient.mod.util.MessageAlerts.LEATHER_COLOR, "Another friend", "And a Leather message, a bit longer so you can see how long text is shortened.", null);
                        return 1;
                    }))
                    .then(literal("reply")
                        .then(argument("message", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String id = com.leatherclient.mod.dcp.DcpClient.lastIncomingId();
                                if (id == null) { dcpSay("Nobody has messaged you yet."); return 0; }
                                String msg = StringArgumentType.getString(ctx, "message");
                                return dcpResult(com.leatherclient.mod.dcp.DcpClient.sendText(id, msg), id, msg);
                            })))
                    .then(literal("message")
                        .then(argument("name", StringArgumentType.string()).suggests(names)
                            .then(argument("message", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    String id = com.leatherclient.mod.dcp.DcpClient.resolve(StringArgumentType.getString(ctx, "name"));
                                    if (id == null) { dcpSay("No single friend or bundle matches that name."); return 0; }
                                    String msg = StringArgumentType.getString(ctx, "message");
                                    return dcpResult(com.leatherclient.mod.dcp.DcpClient.sendText(id, msg), id, msg);
                                }))))
                    .then(literal("send")
                        .then(argument("name", StringArgumentType.string()).suggests(names)
                            .then(argument("path", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    String id = com.leatherclient.mod.dcp.DcpClient.resolve(StringArgumentType.getString(ctx, "name"));
                                    if (id == null) { dcpSay("No single friend or bundle matches that name."); return 0; }
                                    String path = StringArgumentType.getString(ctx, "path").trim();
                                    if (path.length() > 1 && (path.startsWith("\"") && path.endsWith("\""))) path = path.substring(1, path.length() - 1);
                                    java.nio.file.Path file = java.nio.file.Paths.get(path);
                                    return dcpResult(com.leatherclient.mod.dcp.DcpClient.sendAttachment(id, file), id, "[Attachment] " + file.getFileName());
                                })))))));
    }

    private static void dcpSay(String text) {
        com.leatherclient.bridge.TextCompat.chatLine("§9[DCP] §7" + text);
    }

    // On success, echo what you sent as "[DCP] You | <chat> : <text>" (mirrors the incoming "[DCP] Name: text" lines).
    private static int dcpResult(String error, String id, String text) {
        if (error != null) { dcpSay(error); return 0; }
        com.leatherclient.mod.dcp.DcpClient.Chat c = com.leatherclient.mod.dcp.DcpClient.find(id);
        com.leatherclient.bridge.TextCompat.chatLine("§9[DCP] §aYou §7| §f" + (c != null ? c.name : "chat") + " §7: §f" + clip(text));
        return 1;
    }

    private static String clip(String text) {
        String t = text == null ? "" : text.replace('\n', ' ').trim();
        return t.length() > 220 ? t.substring(0, 219) + "…" : t;
    }

    public static void register() {
        registerDogegage();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            literal("leatherclient")
                .then(literal("partyaccept")
                    .then(argument("partyId", StringArgumentType.string())
                        .executes(ctx -> {
                            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
                            if (net != null) net.respondToPartyInvite(StringArgumentType.getString(ctx, "partyId"), true);
                            return 1;
                        })))
                .then(literal("partydecline")
                    .then(argument("partyId", StringArgumentType.string())
                        .executes(ctx -> {
                            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
                            if (net != null) net.respondToPartyInvite(StringArgumentType.getString(ctx, "partyId"), false);
                            return 1;
                        })))
                .then(literal("block")
                    .then(argument("name", StringArgumentType.string())
                        .executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name");
                            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
                            if (net != null) net.blockUser(name);
                            MinecraftClient client = MinecraftClient.getInstance();
                            if (client.player != null) {
                                com.leatherclient.bridge.TextCompat.chatLine("[Leather] Blocked " + name + ".");
                            }
                            return 1;
                        })))
                .then(literal("reply")
                    .then(argument("name", StringArgumentType.string())
                        .executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name");
                            com.leatherclient.bridge.RenderCompat.openScreen(MinecraftClient.getInstance(), new LeatherMenuScreen(1));
                            SocialDashboard.getInstance().openMessagesFor(name, false, null);
                            return 1;
                        })))
        ));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            literal("leather")
                .then(literal("help").executes(LeatherCommands::help))
                .then(literal("status").executes(LeatherCommands::status))
                .then(literal("message")
                    .then(argument("name", StringArgumentType.string())
                        .then(argument("text", StringArgumentType.greedyString())
                            .executes(LeatherCommands::sendMessage))))
                .then(literal("block")
                    .then(argument("name", StringArgumentType.string())
                        .executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name");
                            withNet(net -> net.blockUser(name));
                            chat("Blocked " + name + ".");
                            return 1;
                        })))
                .then(literal("profile")
                    .then(literal("public")
                        .then(argument("value", BoolArgumentType.bool())
                            .executes(ctx -> {
                                boolean value = BoolArgumentType.getBool(ctx, "value");
                                withNet(net -> net.setDiscordPublic(value));
                                chat("Discord profile is now " + (value ? "public" : "private") + ".");
                                return 1;
                            }))))
                .then(literal("friend")
                    .then(literal("add")
                        .then(argument("name", StringArgumentType.string())
                            .executes(ctx -> {
                                String name = StringArgumentType.getString(ctx, "name");
                                withNet(net -> net.sendFriendRequest(name));
                                chat("Friend request sent to " + name + ".");
                                return 1;
                            })))
                    .then(literal("accept")
                        .then(argument("name", StringArgumentType.string())
                            .executes(ctx -> {
                                String name = StringArgumentType.getString(ctx, "name");
                                withNet(net -> net.acceptFriendRequest(name));
                                chat("Accepted friend request from " + name + ".");
                                return 1;
                            })))
                    .then(literal("list").executes(LeatherCommands::friendList)))
                .then(literal("party")
                    .then(literal("invite")
                        .then(argument("name", StringArgumentType.string())
                            .executes(ctx -> {
                                String name = StringArgumentType.getString(ctx, "name");
                                withNet(net -> net.invitePartyMember(name));
                                chat("Party invite sent to " + name + ".");
                                return 1;
                            })))
                    .then(literal("accept")
                        .then(argument("partyId", StringArgumentType.string())
                            .executes(ctx -> {
                                withNet(net -> net.respondToPartyInvite(StringArgumentType.getString(ctx, "partyId"), true));
                                return 1;
                            })))
                    .then(literal("decline")
                        .then(argument("partyId", StringArgumentType.string())
                            .executes(ctx -> {
                                withNet(net -> net.respondToPartyInvite(StringArgumentType.getString(ctx, "partyId"), false));
                                return 1;
                            })))
                    .then(literal("leave")
                        .executes(ctx -> {
                            withNet(LeatherNetworkClient::leaveParty);
                            chat("Left your party.");
                            return 1;
                        }))
                    .then(literal("list").executes(LeatherCommands::partyList))
                    .then(literal("chat").executes(LeatherCommands::togglePartyChat)))
        ));

        // When party-chat mode is on, hijack normal chat sends into party chat instead of public chat.
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net == null || !net.isPartyChatMode()) return true;

            if (net.getParty() == null || net.getParty().members == null || net.getParty().members.isEmpty()) {
                chat("You're not in a party. Party chat mode is still on - use /leather party chat to turn it off.");
                return false;
            }

            net.sendPartyChat(message);
            chat("[Party] You: " + message);
            return false; // don't also send it to public chat
        });
    }

    private interface NetAction {
        void run(LeatherNetworkClient net);
    }

    private static void withNet(NetAction action) {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net != null) action.run(net);
    }

    private static void chat(String message) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) {
            com.leatherclient.bridge.TextCompat.chatLine("[Leather] " + message);
        }
    }

    private static int sendMessage(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        String text = StringArgumentType.getString(ctx, "text");

        MinecraftClient client = MinecraftClient.getInstance();
        String selfName = client.getSession() != null ? client.getSession().getUsername() : null;
        if (selfName != null && selfName.equalsIgnoreCase(name)) {
            chat("You can't message yourself.");
            return 0;
        }
        if (text.trim().isEmpty()) {
            chat("Message can't be empty.");
            return 0;
        }

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return 0;
        net.sendMessage(name, text);
        com.leatherclient.bridge.TextCompat.chatLine("§6[Leather] §aYou §7| §f" + name + " §7: §f" + clip(text));
        return 1;
    }

    private static int togglePartyChat(CommandContext<FabricClientCommandSource> ctx) {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return 0;
        boolean enabled = !net.isPartyChatMode();
        net.setPartyChatMode(enabled);
        chat("Party chat " + (enabled ? "ON - your chat messages now go to your party only." : "OFF - chat is back to normal."));
        return 1;
    }

    private static int friendList(CommandContext<FabricClientCommandSource> ctx) {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return 0;
        List<LeatherNetworkClient.FriendData> friends = net.getFriends();
        if (friends == null || friends.isEmpty()) {
            chat("You have no friends yet.");
            return 1;
        }
        StringBuilder sb = new StringBuilder("Friends: ");
        for (int i = 0; i < friends.size(); i++) {
            LeatherNetworkClient.FriendData f = friends.get(i);
            if (f.status != 1) continue; // only accepted friends, not pending requests
            if (i > 0) sb.append(", ");
            sb.append(f.name).append(f.online ? " (online)" : " (offline)");
        }
        chat(sb.toString());
        return 1;
    }

    private static int partyList(CommandContext<FabricClientCommandSource> ctx) {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return 0;
        LeatherNetworkClient.PartyData party = net.getParty();
        if (party == null || party.members == null || party.members.isEmpty()) {
            chat("You're not in a party.");
            return 1;
        }
        StringBuilder sb = new StringBuilder("Party (" + party.members.size() + "): ");
        for (int i = 0; i < party.members.size(); i++) {
            LeatherNetworkClient.PartyMemberData m = party.members.get(i);
            if (i > 0) sb.append(", ");
            sb.append(m.mcName).append(m.online ? " (online)" : " (offline)");
        }
        chat(sb.toString());
        return 1;
    }

    private static int status(CommandContext<FabricClientCommandSource> ctx) {
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null || !net.isConnected()) {
            chat("Not connected to the Leather Network.");
            return 1;
        }
        int friendCount = 0;
        if (net.getFriends() != null) {
            for (LeatherNetworkClient.FriendData f : net.getFriends()) if (f.status == 1) friendCount++;
        }
        int partySize = net.getParty() != null && net.getParty().members != null ? net.getParty().members.size() : 0;
        chat("Connected as " + net.getMcName() + " - " + friendCount + " friend(s), party size " + partySize
            + (net.isPartyChatMode() ? " - party chat ON" : "") + ".");
        return 1;
    }

    private static int help(CommandContext<FabricClientCommandSource> ctx) {
        chat("Commands: /leather status, /leather message <name> <text>, /leather block <name>, "
            + "/leather profile public <true|false>, /leather friend add|accept|list, "
            + "/leather party invite|accept|decline|leave|list|chat");
        return 1;
    }
}
