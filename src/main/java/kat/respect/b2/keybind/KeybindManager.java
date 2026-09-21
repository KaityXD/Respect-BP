package kat.respect.b2.keybind;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.KeySetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;

        Module clickGui = ModuleManager.INSTANCE.getModuleByName("ClickGUI");
        int clickGuiKey = clickGui != null ? clickGui.getKey() : GLFW.GLFW_KEY_UNKNOWN;

        if (mc.screen != null) {
            if (mc.screen instanceof ClickGuiScreen gui) {
                if (event.isPress() && clickGuiKey != GLFW.GLFW_KEY_UNKNOWN && event.getKey() == clickGuiKey) {
                    if (!gui.isTyping() && !isAnyKeySettingListening()) {
                        gui.onClose();
                    }
                }
                return;
            }

            if (event.isPress() && clickGuiKey != GLFW.GLFW_KEY_UNKNOWN && event.getKey() == clickGuiKey) {
                if (!isTextInputFocused(mc.screen)) {
                    ClickGuiScreen.open(mc.screen);
                }
            }
            return;
        }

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

    private boolean isAnyKeySettingListening() {
        if (bindingModule != null) return true;
        for (Module module : ModuleManager.INSTANCE.getModules()) {
            for (var s : module.getSettings()) {
                if (s instanceof KeySetting ks && ks.isListening()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isTextInputFocused(Screen screen) {
        if (screen == null) return false;
        if (screen instanceof net.minecraft.client.gui.screens.ChatScreen) return true;

        net.minecraft.client.gui.components.events.GuiEventListener focused = screen.getFocused();
        while (focused instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container) {
            net.minecraft.client.gui.components.events.GuiEventListener child = container.getFocused();
            if (child == null || child == focused) break;
            focused = child;
        }

        return focused instanceof net.minecraft.client.gui.components.EditBox
                || focused instanceof net.minecraft.client.gui.components.MultiLineEditBox;
    }
}
