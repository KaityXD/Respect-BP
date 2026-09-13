package kat.respect.b2.command;

import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.util.ChatUtils;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class CommandManager {
    public static final CommandManager INSTANCE = new CommandManager();

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean suppressCommands = false;

    private CommandManager() {
        EventBus.INSTANCE.subscribe(this);
    }

    public void init() {

    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (event.getDirection() != PacketEvent.Direction.SEND) return;
        if (suppressCommands) return;
        if (!(event.getPacket() instanceof ServerboundChatPacket chatPacket)) return;

        String message = chatPacket.message();
        if (!message.startsWith(".")) return;

        event.cancel();
        handleCommand(message.substring(1).trim());
    }

    public void handleCommand(String input) {
        if (input.isEmpty()) return;
        String[] args = input.split("\\s+");
        String cmd = args[0].toLowerCase();

        if (cmd.equals("config") || cmd.equals("cfg") || cmd.equals("c")) {
            handleConfigCommand(args);
        } else if (cmd.equals("friend") || cmd.equals("friends")) {
            handleFriendCommand(args);
        } else if (cmd.equals("panic")) {
            handlePanicCommand();
        } else if (cmd.equals("say")) {
            handleSayCommand(args);
        } else if (cmd.equals("hwid")) {
            String hwid = kat.respect.b2.auth.Hwid.get();
            ChatUtils.info("Your HWID: " + hwid);
            try {
                net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(hwid);
                ChatUtils.info("Copied HWID to clipboard!");
            } catch (Exception ignored) {}
        } else if (cmd.equals("help")) {
            ChatUtils.info("Commands:");
            ChatUtils.info(" .hwid - View and copy your HWID to clipboard");
            ChatUtils.info(" .friend <add|remove|list|clear> [name] - Manage the friend list");
            ChatUtils.info(" .panic - Disable every enabled module");
            ChatUtils.info(" .say <message> - Send a chat message or /command");
            ChatUtils.info(" .config save <name> - Save config");
            ChatUtils.info(" .config load <name> - Load config");
            ChatUtils.info(" .config list - List all configs");
            ChatUtils.info(" .config delete <name> - Delete config");
            ChatUtils.info(" .config share <name> - Upload a config + get a share code");
            ChatUtils.info(" .config import <code> - Import a config by share code");
        } else {
            ChatUtils.error("Unknown command. Type .help for a list of commands.");
        }
    }

    private void handleFriendCommand(String[] args) {
        if (args.length < 2) {
            ChatUtils.warn("Usage: .friend <add|remove|list|clear> [name]");
            return;
        }

        String sub = args[1].toLowerCase();
        switch (sub) {
            case "add" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .friend add <name>");
                    return;
                }
                String name = args[2];
                FriendManager.INSTANCE.addFriend(name);
                ConfigManager.getInstance().saveGui();
                NotificationManager.push("Friends", "Added " + name, NotificationManager.Type.SUCCESS);
            }
            case "remove", "del", "delete" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .friend remove <name>");
                    return;
                }
                String name = args[2];
                FriendManager.INSTANCE.removeFriend(name);
                ConfigManager.getInstance().saveGui();
                NotificationManager.push("Friends", "Removed " + name, NotificationManager.Type.INFO);
            }
            case "list" -> {
                List<String> friends = new ArrayList<>(FriendManager.INSTANCE.getFriends());
                if (friends.isEmpty()) {
                    ChatUtils.info("Friend list is empty.");
                } else {
                    friends.sort(String.CASE_INSENSITIVE_ORDER);
                    ChatUtils.info("Friends (" + friends.size() + "): " + String.join(", ", friends));
                }
            }
            case "clear" -> {
                FriendManager.INSTANCE.clear();
                ConfigManager.getInstance().saveGui();
                NotificationManager.push("Friends", "Friend list cleared", NotificationManager.Type.WARNING);
            }
            default -> ChatUtils.warn("Usage: .friend <add|remove|list|clear> [name]");
        }
    }

    private void handlePanicCommand() {
        int disabled = 0;
        for (Module module : new ArrayList<>(ModuleManager.INSTANCE.getEnabledModules())) {
            if ("ClickGUI".equalsIgnoreCase(module.getName())) continue;
            module.setEnabled(false);
            disabled++;
        }
        NotificationManager.push("Panic", "Disabled " + disabled + " module" + (disabled == 1 ? "" : "s"),
                NotificationManager.Type.WARNING);
    }

    private void handleSayCommand(String[] args) {
        if (args.length < 2) {
            ChatUtils.warn("Usage: .say <message>");
            return;
        }
        if (mc.player == null || mc.player.connection == null) return;

        String message = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        suppressCommands = true;
        try {
            if (message.startsWith("/")) {
                mc.player.connection.sendCommand(message.substring(1));
            } else {
                mc.player.connection.sendChat(message);
            }
        } finally {
            suppressCommands = false;
        }
    }

    private void handleConfigCommand(String[] args) {
        if (args.length < 2) {
            ChatUtils.warn("Usage: .config <save|load|list|delete|share|import> [name|code]");
            return;
        }

        String sub = args[1].toLowerCase();
        switch (sub) {
            case "save" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .config save <name>");
                    return;
                }
                String name = args[2];
                ConfigManager.getInstance().saveConfig(name);
                NotificationManager.push("Config", "Config saved: " + name, NotificationManager.Type.SUCCESS);
            }
            case "load" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .config load <name>");
                    return;
                }
                String name = args[2];
                boolean ok = ConfigManager.getInstance().loadConfig(name);
                if (ok) {
                    NotificationManager.push("Config", "Config loaded: " + name, NotificationManager.Type.SUCCESS);
                } else {
                    NotificationManager.push("Config", "Config not found: " + name, NotificationManager.Type.ERROR);
                }
            }
            case "list" -> {
                List<String> configs = ConfigManager.getInstance().listConfigs();
                if (configs.isEmpty()) {
                    ChatUtils.info("No saved configs found.");
                } else {
                    ChatUtils.info("Available configs (" + configs.size() + "): " + String.join(", ", configs));
                }
            }
            case "delete", "del", "remove" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .config delete <name>");
                    return;
                }
                String name = args[2];
                boolean ok = ConfigManager.getInstance().deleteConfig(name);
                if (ok) {
                    NotificationManager.push("Config", "Deleted config: " + name, NotificationManager.Type.INFO);
                } else {
                    NotificationManager.push("Config", "Config not found: " + name, NotificationManager.Type.ERROR);
                }
            }
            case "share", "upload" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .config share <name>");
                    return;
                }
                if (kat.respect.b2.auth.AuthConfig.isSelfContained()) {
                    NotificationManager.push("Config", "Config sharing is unavailable in self-contained builds.",
                            NotificationManager.Type.ERROR);
                    return;
                }
                String name = args[2];
                String content = ConfigManager.getInstance().exportConfig(name);
                if (content == null) {
                    NotificationManager.push("Config", "Config not found: " + name, NotificationManager.Type.ERROR);
                    return;
                }
                NotificationManager.push("Config", "Uploading config \"" + name + "\" to the cloud…",
                        NotificationManager.Type.INFO);
                Thread t = new Thread(() -> {
                    String code = kat.respect.b2.auth.AuthClient.uploadConfig(name, content);
                    net.minecraft.client.Minecraft.getInstance().execute(() -> {
                        if (code == null) {
                            NotificationManager.push("Config", "Upload failed.", NotificationManager.Type.ERROR);
                        } else if (code.startsWith("ERR:")) {
                            NotificationManager.push("Config", code.substring(4), NotificationManager.Type.ERROR);
                        } else {
                            NotificationManager.push("Config", "Shared! Code: " + code
                                    + " — import it with .config import " + code, NotificationManager.Type.SUCCESS);
                        }
                    });
                }, "respect-config-share");
                t.setDaemon(true);
                t.start();
            }
            case "import", "get" -> {
                if (args.length < 3) {
                    ChatUtils.warn("Usage: .config import <code>");
                    return;
                }
                if (kat.respect.b2.auth.AuthConfig.isSelfContained()) {
                    NotificationManager.push("Config", "Config sharing is unavailable in self-contained builds.",
                            NotificationManager.Type.ERROR);
                    return;
                }
                String code = args[2];
                NotificationManager.push("Config", "Fetching shared config…", NotificationManager.Type.INFO);
                Thread t = new Thread(() -> {
                    String[] cfg = kat.respect.b2.auth.AuthClient.importConfig(code);
                    net.minecraft.client.Minecraft.getInstance().execute(() -> {
                        if (cfg == null) {
                            NotificationManager.push("Config", "Could not fetch config (bad code, expired session, or server offline).",
                                    NotificationManager.Type.ERROR);
                            return;
                        }
                        String name = cfg[0];
                        if (ConfigManager.getInstance().writeConfig(name, cfg[1])) {
                            if (ConfigManager.getInstance().loadConfig(name)) {
                                NotificationManager.push("Config", "Imported and applied config: " + name,
                                        NotificationManager.Type.SUCCESS);
                            } else {
                                NotificationManager.push("Config", "Downloaded config: " + name
                                        + " (run .config load " + name + " to apply)", NotificationManager.Type.INFO);
                            }
                        } else {
                            NotificationManager.push("Config", "Failed to save the downloaded config.",
                                    NotificationManager.Type.ERROR);
                        }
                    });
                }, "respect-config-import");
                t.setDaemon(true);
                t.start();
            }
            default -> ChatUtils.warn("Usage: .config <save|load|list|delete|share|import> [name|code]");
        }
    }
}
