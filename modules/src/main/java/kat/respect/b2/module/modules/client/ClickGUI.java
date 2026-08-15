package kat.respect.b2.module.modules.client;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import org.lwjgl.glfw.GLFW;

public final class ClickGUI extends Module {

    public ClickGUI() {
        super("ClickGUI", "Opens the customizable ClickGUI interface", Category.INTERFACE, GLFW.GLFW_KEY_RIGHT_SHIFT);
        ClickGuiSettings.addTo(this);
    }

    @Override
    protected void onEnable() {
        mc.setScreen(ClickGuiScreen.getInstance());
        setEnabled(false);
    }
}
