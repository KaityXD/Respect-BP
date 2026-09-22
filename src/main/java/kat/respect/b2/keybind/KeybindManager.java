package kat.respect.b2.keybind;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.KeySetting;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class KeybindManager {
    public static final KeybindManager INSTANCE = new KeybindManager();

    private Module bindingModule = null;

    private boolean initialized = false;

    private KeybindManager() {
    }

    public synchronized void init() {
        if (initialized) return;
        EventBus.INSTANCE.subscribe(this);
        initialized = true;
    }

    public void startBinding(Module module) {
        this.bindingModule = module;
    }

    public void stopBinding() {
        this.bindingModule = null;
    }

    public Module getBindingModule() {
        return bindingModule;
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.screen != null) return;

        if (bindingModule != null) {
            if (!event.isPress()) return;
            if (event.getKey() == GLFW.GLFW_KEY_ESCAPE) {

            } else if (event.getKey() == GLFW.GLFW_KEY_BACKSPACE) {

                bindingModule.setKey(GLFW.GLFW_KEY_UNKNOWN);
            } else {
                bindingModule.setKey(event.getKey());
            }
            bindingModule = null;
            return;
        }

        for (Module module : ModuleManager.INSTANCE.getModules()) {
            for (var s : module.getSettings()) {
                if (s instanceof KeySetting ks && ks.isListening()) {
                    if (!event.isPress()) return;
                    ks.onKey(event.getKey());
                    return;
                }
            }
        }

        if (mc != null && mc.screen != null) return;

        for (Module module : ModuleManager.INSTANCE.getModules()) {
            if (module.getKey() == event.getKey() && event.getKey() != GLFW.GLFW_KEY_UNKNOWN && event.getKey() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                if (module.isHoldMode()) {
                    if (event.isPress()) {
                        module.setEnabled(true);
                    } else if (event.isRelease()) {
                        module.setEnabled(false);
                    }
                } else {
                    if (event.isPress()) {
                        module.toggle();
                    }
                }
            }
        }
    }
}
