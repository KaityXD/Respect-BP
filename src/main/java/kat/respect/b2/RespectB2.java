package kat.respect.b2;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.keybind.KeybindManager;

public final class RespectB2 {
    public static final String NAME = "Respect";
    public static final String VERSION = "b2.0";

    private static RespectB2 instance;

    private RespectB2() {
    }

    public static RespectB2 getInstance() {
        if (instance == null) {
            instance = new RespectB2();
        }
        return instance;
    }

    public void init() {
        // framework-only systems first (no modules required)
        KeybindManager.INSTANCE.hashCode();    // force keybind init (subscribes to bus)
        kat.respect.b2.command.CommandManager.INSTANCE.init();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
        }));
        // modules + config load happen after authentication (see AuthManager)
        kat.respect.b2.auth.AuthManager.INSTANCE.begin();
    }

    /** Posted every client tick from the entrypoint's ClientTickEvents hook. */
    public void onUpdate() {
        // Redundant gate sweep: even if a patched jar bypasses the veto in
        // Module#setEnabled, any locked state disables every module here.
        if (!kat.respect.b2.auth.AuthConfig.isDevMode()
                && kat.respect.b2.auth.AuthGate.isLocked()) {
            kat.respect.b2.loader.RemoteModuleManager.INSTANCE.lockAll();
        }

        EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.PRE));
        EventBus.INSTANCE.post(new PlayerTickEvent());
        EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.POST));

        // Periodic autosave (every 60s while in-game) so setting changes survive
        // crashes, even if the ClickGUI was never closed.
        long now = System.currentTimeMillis();
        if (now - lastAutosave > 60_000) {
            lastAutosave = now;
            if (net.minecraft.client.Minecraft.getInstance().player != null) {
                kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
            }
        }
    }

    private long lastAutosave = 0L;
}
