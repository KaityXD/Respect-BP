package kat.respect.b2.module.modules.client;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import org.lwjgl.glfw.GLFW;

public final class ClickGUI extends Module {

    public ClickGUI() {
        super("ClickGUI", "Opens the click gui menu", Category.INTERFACE, GLFW.GLFW_KEY_RIGHT_SHIFT);
        ClickGuiSettings.addTo(this);
    }

    @Override
    protected void onEnable() {
        if (mc != null) {
            ClickGuiScreen gui = ClickGuiScreen.getInstance();
            gui.resetOpenProgress();
            mc.setScreen(gui);
        }
        setEnabled(false);
    }
}
