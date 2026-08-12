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

    private KeybindManager() {
        EventBus.INSTANCE.subscribe(this);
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
        if (Minecraft.getInstance().screen != null) return;

        // Layer 1: binding a module's keybind
        if (bindingModule != null) {
            if (!event.isPress()) return;
            if (event.getKey() == GLFW.GLFW_KEY_ESCAPE) {
                // ESC cancels binding - keep existing key
            } else if (event.getKey() == GLFW.GLFW_KEY_BACKSPACE) {
                // BACKSPACE unbinds / removes keybind
                bindingModule.setKey(GLFW.GLFW_KEY_UNKNOWN);
            } else {
                bindingModule.setKey(event.getKey());
            }
            bindingModule = null;
            return;
        }

        // Layer 2: KeySetting rebinding
        for (Module module : ModuleManager.INSTANCE.getModules()) {
            for (var s : module.getSettings()) {
                if (s instanceof KeySetting ks && ks.isListening()) {
                    if (!event.isPress()) return;
                    ks.onKey(event.getKey());
                    return;
                }
            }
        }

        // Layer 3: module toggles — never fire while any screen is open
        if (Minecraft.getInstance().screen != null) return;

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
