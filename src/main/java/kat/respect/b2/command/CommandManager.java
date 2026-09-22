package kat.respect.b2.command;

import kat.respect.b2.command.impl.*;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.util.ChatUtils;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.*;

public final class CommandManager {
    public static final CommandManager INSTANCE = new CommandManager();

    private final List<Command> commands = new ArrayList<>();
    private final Map<String, Command> commandMap = new HashMap<>();
    private String prefix = ".";
    private boolean suppressCommands = false;
    private boolean initialized = false;

    private CommandManager() {
        EventBus.INSTANCE.subscribe(this);
    }

    public synchronized void init() {
        if (initialized) return;
        register(new HelpCommand());
        register(new ConfigCommand());
        register(new FriendCommand());
        register(new PanicCommand());
        register(new SayCommand());
        register(new HwidCommand());
        register(new BindCommand());
        register(new ToggleCommand());
        initialized = true;
    }

    public void register(Command command) {
        if (command == null) return;
        commands.add(command);
        commandMap.put(command.getName().toLowerCase(), command);
        for (String alias : command.getAliases()) {
            commandMap.put(alias.toLowerCase(), command);
        }
    }

    public List<Command> getCommands() {
        return Collections.unmodifiableList(commands);
    }

    public Command getCommand(String name) {
        if (name == null) return null;
        return commandMap.get(name.toLowerCase());
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public boolean isSuppressCommands() {
        return suppressCommands;
    }

    public void setSuppressCommands(boolean suppressCommands) {
        this.suppressCommands = suppressCommands;
    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (event.getDirection() != PacketEvent.Direction.SEND) return;
        if (suppressCommands) return;
        if (!(event.getPacket() instanceof ServerboundChatPacket chatPacket)) return;

        String message = chatPacket.message();
        if (prefix != null && !prefix.isEmpty() && message.startsWith(prefix)) {
            event.cancel();
            handleCommand(message.substring(prefix.length()).trim());
        }
    }

    public void handleCommand(String input) {
        if (input == null || input.isEmpty()) return;
        String[] parts = input.split("\\s+");
        String label = parts[0].toLowerCase();

        Command command = commandMap.get(label);
        if (command != null) {
            try {
                command.execute(parts);
            } catch (Throwable t) {
                ChatUtils.error("Error executing command '" + label + "': " + t.getMessage());
            }
        } else {
            ChatUtils.error("Unknown command '" + label + "'. Type " + prefix + "help for a list of commands.");
        }
    }
}
