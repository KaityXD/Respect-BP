package kat.respect.b2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public final class RespectB2Mod implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        RespectB2.getInstance().init();
        ClientTickEvents.START_CLIENT_TICK.register(client -> RespectB2.getInstance().onUpdate());
        // Reliable autosave on exit — the JVM shutdown hook in RespectB2.init()
        // stays as a fallback for hard-killed processes.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client ->
                kat.respect.b2.config.ConfigManager.getInstance().saveDefault());
    }
}
