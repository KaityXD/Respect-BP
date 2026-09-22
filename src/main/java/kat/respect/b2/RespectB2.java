package kat.respect.b2;

import kat.respect.b2.command.CommandManager;
import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.gui.notification.NotificationRenderer;
import kat.respect.b2.keybind.KeybindManager;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.util.TargetCache;
import net.minecraft.client.Minecraft;

public final class RespectB2 {
    public static final String NAME = "Respect";
    public static final String VERSION = "b+";

    private static RespectB2 instance;

    private boolean initialized = false;
    private long lastAutosave = 0L;

    private RespectB2() {
    }

    public static synchronized RespectB2 getInstance() {
        if (instance == null) {
            instance = new RespectB2();
        }
        return instance;
    }

    public synchronized void init() {
        if (initialized) return;

        // 1. DRM & Hardware Security
        kat.respect.b2.auth.DrmProtection.init();

        // 2. Core Managers Lifecycle
        KeybindManager.INSTANCE.init();
        CommandManager.INSTANCE.init();
        NotificationRenderer.init();
        TargetCache.init();

        // 3. Shutdown Hook for state preservation
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "Respect-Shutdown-Hook"));

        // 4. Remote Module Loader & Authentication
        kat.respect.b2.auth.AuthManager.INSTANCE.begin();

        initialized = true;
    }

    public void onUpdate() {
        if (!initialized) return;

        try {
            EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.PRE));
            EventBus.INSTANCE.post(new PlayerTickEvent());
            EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.POST));
        } catch (Throwable ignored) {
            // Prevent game crash from rogue event listeners
        }

        long now = System.currentTimeMillis();
        if (now - lastAutosave > 60_000L) {
            lastAutosave = now;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                ConfigManager.getInstance().saveDefault();
            }
        }
    }

    public void shutdown() {
        try {
            ConfigManager.getInstance().saveDefault();
        } catch (Throwable ignored) {}
    }

    public boolean isInitialized() {
        return initialized;
    }

    public ModuleManager getModuleManager() {
        return ModuleManager.INSTANCE;
    }

    public CommandManager getCommandManager() {
        return CommandManager.INSTANCE;
    }

    public ConfigManager getConfigManager() {
        return ConfigManager.getInstance();
    }

    public FriendManager getFriendManager() {
        return FriendManager.INSTANCE;
    }

    public KeybindManager getKeybindManager() {
        return KeybindManager.INSTANCE;
    }

    public RotationManager getRotationManager() {
        return RotationManager.INSTANCE;
    }

    public kat.respect.b2.notification.NotificationManager getNotificationManager() {
        return kat.respect.b2.notification.NotificationManager.INSTANCE;
    }

    public EventBus getEventBus() {
        return EventBus.INSTANCE;
    }
}
