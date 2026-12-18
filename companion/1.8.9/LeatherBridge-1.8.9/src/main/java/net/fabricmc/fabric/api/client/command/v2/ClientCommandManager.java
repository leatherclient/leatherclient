package net.fabricmc.fabric.api.client.command.v2;

import com.mojang.brigadier.Command;

public class ClientCommandManager {
    public static class CommandNode {
        public CommandNode then(Object child) { return this; }
        public <S> CommandNode executes(Command<S> command) { return this; }
        public CommandNode executes(Object command) { return this; }
    }
    public static CommandNode argument(String name, Object type) { return new CommandNode(); }
    public static CommandNode literal(String name) { return new CommandNode(); }
}
