package kat.respect.b2;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.keybind.KeybindManager;
import kat.respect.b2.module.ModuleManager;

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
        ModuleManager.INSTANCE.getModules();   // force module registry init
        KeybindManager.INSTANCE.hashCode();    // force keybind init (subscribes to bus)
        kat.respect.b2.command.CommandManager.INSTANCE.init(); // force command manager init
        kat.respect.b2.config.ConfigManager.getInstance().loadDefault(); // Load saved config
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
        }));
    }

    /** Posted every client tick from the entrypoint's ClientTickEvents hook. */
    public void onUpdate() {
        EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.PRE));
        EventBus.INSTANCE.post(new PlayerTickEvent());
        EventBus.INSTANCE.post(new TickEvent(TickEvent.Phase.POST));
    }
}
