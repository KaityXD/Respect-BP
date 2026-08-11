package kat.respect.b2.module.modules.client;

import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import org.lwjgl.glfw.GLFW;

public final class ClickGUI extends Module {

    public static final ModeSetting theme = new ModeSetting("Theme", "Crimson", "Crimson", "Midnight", "Purple", "Cyan", "Custom");
    public static final ModeSetting background = new ModeSetting("Background", "Dim", "Dim", "Blur", "None");
    public static final ModeSetting headerHeight = new ModeSetting("Header Height", "Slim (15px)", "Slim (15px)", "Standard (18px)", "Tall (22px)");
    public static final ModeSetting moduleHeight = new ModeSetting("Module Height", "Slim (14px)", "Slim (14px)", "Standard (16px)", "Tall (18px)");
    public static final BooleanSetting showCounters = new BooleanSetting("Show Counters", true);
    public static final NumberSetting scrollSpeed = new NumberSetting("Scroll Speed", 1.0, 30.0, 10.0, 1.0);
    public static final ModeSetting descriptions = new ModeSetting("Descriptions", "Shrink", "Shrink", "Full", "Off");
    public static final ModeSetting pauseGame = new ModeSetting("Pause Game", "Continue", "Continue", "Pause");
    public static final BooleanSetting renderImages = new BooleanSetting("Side Images", true);
    public static final BooleanSetting imageBackground = new BooleanSetting("Image Background", "Show the side images with their baked-in background (JPG) or transparent (PNG)", false);
    public static final NumberSetting imageOpacity = new NumberSetting("Image Opacity", 0.0, 1.0, 0.85, 0.05);
    public static final ColorSetting clientColour = new ColorSetting("Header Colour", 0xFF14141E);
    public static final ColorSetting fontColour = new ColorSetting("Font Colour", 0xFFFFFFFF);
    public static final ColorSetting accentColour = new ColorSetting("Accent Colour", 0xFFFF3B3B);
    public static final BooleanSetting drawn = new BooleanSetting("Drawn", true);
    public static final NumberSetting scale = new NumberSetting("Scale", "GUI scale multiplier", 0.7, 1.3, 1.0, 0.05);

    public ClickGUI() {
        super("ClickGUI", "Opens the customizable ClickGUI interface", Category.INTERFACE, GLFW.GLFW_KEY_RIGHT_SHIFT);
        addSettings(theme, background, headerHeight, moduleHeight, showCounters, scrollSpeed, descriptions, pauseGame, renderImages, imageBackground, imageOpacity, clientColour, fontColour, accentColour, drawn, scale);
    }

    @Override
    protected void onEnable() {
        mc.setScreen(ClickGuiScreen.getInstance());
        setEnabled(false);
    }
}
